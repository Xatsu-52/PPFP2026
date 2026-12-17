import cats.effect.IO
import java.io.EOFException
import java.nio.file.Path

final class ConsoleUI(service: PolicyService) {
  import ConsoleIO.*

  private val mainMenu = Menu(
    "Главное меню",
    List(
      MenuItem("Показать политики", MainCommand.ShowPolicies),
      MenuItem("Создать новую политику", MainCommand.CreatePolicy),
      MenuItem("Сгенерировать пароль по политике по умолчанию", MainCommand.GenerateDefaultPassword),
      MenuItem("Перезагрузить конфигурацию", MainCommand.ReloadConfiguration)
    ),
    "Выход",
    MainCommand.Exit
  )

  private val policyMenu = Menu(
    "Действия с политикой",
    List(
      MenuItem("Использовать политику", PolicyCommand.GeneratePassword),
      MenuItem("Показать информацию", PolicyCommand.ShowInformation),
      MenuItem("Редактировать политику", PolicyCommand.EditPolicy),
      MenuItem("Проверить пароль по этой политике", PolicyCommand.CheckPassword)
    ),
    "Назад",
    PolicyCommand.Back
  )

  private val editMenu = Menu(
    "Какое свойство изменить?",
    List(
      MenuItem("Описание", PolicyEditCommand.EditDescription),
      MenuItem("Минимальная длина", PolicyEditCommand.EditMinimumLength),
      MenuItem("Максимальная длина", PolicyEditCommand.EditMaximumLength),
      MenuItem("Длина по умолчанию", PolicyEditCommand.EditDefaultLength),
      MenuItem("Разрешённые группы и их минимумы", PolicyEditCommand.EditGroups),
      MenuItem("Запрещённые символы", PolicyEditCommand.EditBlockedSymbols),
      MenuItem("AllowRepeat", PolicyEditCommand.EditAllowRepeat),
      MenuItem("Максимум одинаковых символов подряд", PolicyEditCommand.EditMaximumRepeat),
      MenuItem("AllowSpace", PolicyEditCommand.EditAllowSpace),
      MenuItem("Запрещённые подстроки", PolicyEditCommand.EditBlockedStrings)
    ),
    "Назад",
    PolicyEditCommand.Back
  )

  def run(): IO[Unit] = {
    val program = for {
      _ <- EventLogger.log("INFO", "Приложение запущено")
      _ <- reloadConfiguration()
      _ <- runMainLoop()
    } yield ()

    program.handleErrorWith {
      case _: EOFException => IO.unit
      case error =>
        val reason = Option(error.getMessage).getOrElse(error.getClass.getSimpleName)
        showError(AppError.Unexpected(reason))
    }.guarantee(EventLogger.log("INFO", "Приложение завершено"))
  }

  private def runMainLoop(): IO[Unit] = {
    readMenu(mainMenu).flatMap {
      case MainCommand.ShowPolicies => showPolicies() >> runMainLoop()
      case MainCommand.CreatePolicy => createPolicy() >> runMainLoop()
      case MainCommand.GenerateDefaultPassword => generateDefaultPassword() >> runMainLoop()
      case MainCommand.ReloadConfiguration => reloadConfiguration() >> runMainLoop()
      case MainCommand.Exit => IO.unit
    }
  }

  private def reloadConfiguration(): IO[Unit] = {
    service.reload().flatMap {
      case Left(error) => showError(error)
      case Right(count) =>
        EventLogger.log("INFO", s"Конфигурация успешно перезагружена: policies=$count") *>
          IO.println(s"Конфигурация перезагружена. Загружено политик: $count.")
    }
  }

  private def showPolicies(): IO[Unit] = {
    service.listPolicies().flatMap {
      case Left(error) => showError(error)
      case Right(policies) =>
        val items = policies.zipWithIndex.map { case ((_, name), index) =>
          MenuItem[PolicyListCommand](name, PolicyListCommand.OpenPolicy(index))
        }
        val menu = Menu("Сохранённые политики", items, "Назад", PolicyListCommand.Back)

        def browse(): IO[Unit] = {
          readMenu(menu).flatMap {
            case PolicyListCommand.Back => IO.unit
            case PolicyListCommand.OpenPolicy(index) =>
              val (path, _) = policies(index)
              openPolicy(path) >> browse()
          }
        }

        browse()
    }
  }

  private def openPolicy(path: Path): IO[Unit] = {
    service.openPolicy(path).flatMap {
      case Left(error) => showError(error)
      case Right(policy) => showPolicyMenu(path, policy)
    }
  }

  private def showPolicyMenu(path: Path, policy: PasswordPolicy): IO[Unit] = {
    readMenu(policyMenu).flatMap {
      case PolicyCommand.Back => IO.unit
      case PolicyCommand.GeneratePassword => generatePassword(policy) >> showPolicyMenu(path, policy)
      case PolicyCommand.ShowInformation => showPolicyInfo(policy) >> showPolicyMenu(path, policy)
      case PolicyCommand.CheckPassword => checkPassword(policy) >> showPolicyMenu(path, policy)
      case PolicyCommand.EditPolicy =>
        editPolicy(policy, path).flatMap(updated => showPolicyMenu(path, updated))
    }
  }

  private def generateDefaultPassword(): IO[Unit] = {
    service.defaultPolicy.flatMap {
      case Left(error) => showError(error)
      case Right(policy) => generatePassword(policy)
    }
  }

  private def generatePassword(policy: PasswordPolicy): IO[Unit] = {
    for {
      _ <- EventLogger.log("INFO", s"Запрошена генерация: policy=${policy.name}")
      length <- askInt(
        s"Длина пароля (по умолчанию ${policy.defaultLength}): ",
        policy.minimumLength,
        policy.maximumLength,
        Some(policy.defaultLength)
      )
      result <- PasswordService.generate(policy, length)
      _ <- result match {
        case Left(error) => showError(error)
        case Right(password) =>
          EventLogger.log("INFO", s"Выполнена генерация: policy=${policy.name}, length=$length") *>
            IO.println(s"Сгенерированный пароль: $password")
      }
    } yield ()
  }

  private def checkPassword(policy: PasswordPolicy): IO[Unit] = {
    for {
      _ <- EventLogger.log("INFO", s"Запрошена проверка пароля: policy=${policy.name}")
      password <- readValue("Введите пароль для проверки: ")
      _ <- PasswordService.check(policy, password) match {
        case Left(error) => showError(error)
        case Right(result) =>
          val status = if (result.passed) "passed" else "failed"
          showCheckResult(result) *>
            EventLogger.log("INFO", s"Выполнена проверка: policy=${policy.name}, result=$status")
      }
    } yield ()
  }

  private def showCheckResult(result: PasswordCheckResult): IO[Unit] = {
    val lines = result.checks.map { check =>
      val mark = if (check.passed) "[+]" else "[-]"
      s"$mark ${check.description}"
    }
    val status = if (result.passed) "соответствует" else "не соответствует"

    IO.println(
      s"\nРезультат проверки по политике ${result.policyName}:\n" +
        lines.mkString("\n") +
        s"\n\nПароль $status политике ${result.policyName}."
    )
  }

  private def createPolicy(): IO[Unit] = {
    for {
      _ <- IO.println("\nСоздание новой политики")
      name <- askPolicyName()
      description <- readValue("Описание политики: ").map(_.trim)
      minimumLength <- askInt("Минимальная длина: ", 1, Int.MaxValue)
      maximumLength <- askInt("Максимальная длина: ", minimumLength, Int.MaxValue)
      defaultLength <- askInt("Длина по умолчанию: ", minimumLength, maximumLength)
      groups <- askAllowedGroups(maximumLength)
      blockedSymbols <- readValue("Запрещённые символы (оставьте пустым, если их нет): ")
      allowRepeat <- askBoolean("AllowRepeat (true/false): ")
      maximumRepeat <- askInt("Максимум одинаковых символов подряд: ", 1, Int.MaxValue)
      allowSpace <- askBoolean("AllowSpace (true/false): ")
      blockedStrings <- askBlockedStrings()
      policy = PasswordPolicy(
        name, description, minimumLength, maximumLength, defaultLength,
        groups, blockedSymbols.toList, allowRepeat, maximumRepeat, allowSpace, blockedStrings
      )
      result <- service.createPolicy(policy)
      _ <- result match {
        case Left(error) => showError(error)
        case Right(path) => IO.println(s"Политика '$name' сохранена: $path") *> reloadConfiguration()
      }
    } yield ()
  }

  private def editPolicy(policy: PasswordPolicy, path: Path): IO[PasswordPolicy] = {
    readMenu(editMenu).flatMap {
      case PolicyEditCommand.Back => IO.pure(policy)
      case command =>
        for {
          updated <- applyEditCommand(policy, command)
          result <- service.update(updated, path)
          saved <- result match {
            case Left(error) => showError(error).as(policy)
            case Right(valid) =>
              IO.println(s"Политика '${valid.name}' обновлена и сохранена.").as(valid)
          }
        } yield saved
    }
  }

  private def applyEditCommand(
    policy: PasswordPolicy,
    command: PolicyEditCommand
  ): IO[PasswordPolicy] = {
    command match {
      case PolicyEditCommand.EditDescription =>
        readValue("Новое описание: ").map(text => policy.copy(description = text.trim))

      case PolicyEditCommand.EditMinimumLength =>
        askInt("Новая минимальная длина: ", 1, policy.maximumLength)
          .map(value => policy.copy(minimumLength = value))

      case PolicyEditCommand.EditMaximumLength =>
        askInt("Новая максимальная длина: ", policy.minimumLength, Int.MaxValue)
          .map(value => policy.copy(maximumLength = value))

      case PolicyEditCommand.EditDefaultLength =>
        askInt("Новая длина по умолчанию: ", policy.minimumLength, policy.maximumLength)
          .map(value => policy.copy(defaultLength = value))

      case PolicyEditCommand.EditGroups =>
        askAllowedGroups(policy.maximumLength).map(groups => policy.copy(allowedGroups = groups))

      case PolicyEditCommand.EditBlockedSymbols =>
        readValue("Новый список запрещённых символов: ")
          .map(text => policy.copy(blockedSymbols = text.toList))

      case PolicyEditCommand.EditAllowRepeat =>
        askBoolean("AllowRepeat (true/false): ").map(value => policy.copy(allowRepeat = value))

      case PolicyEditCommand.EditMaximumRepeat =>
        askInt("Новый максимум повторов подряд: ", 1, policy.maximumLength)
          .map(value => policy.copy(maximumRepeat = value))

      case PolicyEditCommand.EditAllowSpace =>
        askBoolean("AllowSpace (true/false): ").map(value => policy.copy(allowSpace = value))

      case PolicyEditCommand.EditBlockedStrings =>
        askBlockedStrings().map(values => policy.copy(blockedStrings = values))

      case PolicyEditCommand.Back => IO.pure(policy)
    }
  }

  private def showPolicyInfo(policy: PasswordPolicy): IO[Unit] = {
    val groups = policy.allowedGroups.map { case (group, minimum) =>
      val requirement = if (minimum == 0) "необязательные" else s"минимум $minimum"
      s"- ${group.title} ($group): $requirement"
    }
    val symbols = if (policy.blockedSymbols.isEmpty) "нет" else policy.blockedSymbols.mkString(" ")
    val strings = if (policy.blockedStrings.isEmpty) "нет" else policy.blockedStrings.mkString(", ")

    IO.println(
      s"""
         |Политика: ${policy.name}
         |Описание: ${policy.description}
         |Длина: ${policy.minimumLength} - ${policy.maximumLength} (по умолчанию ${policy.defaultLength})
         |Группы символов:
         |${groups.mkString("\n")}
         |Запрещённые символы: $symbols
         |Повторение символов разрешено: ${policy.allowRepeat}
         |Максимум одинаковых подряд: ${policy.maximumRepeat}
         |Пробелы разрешены: ${policy.allowSpace}
         |Запрещённые подстроки: $strings""".stripMargin
    )
  }
}
