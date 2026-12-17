import cats.effect.IO
import cats.syntax.all.*

object ConsoleIO {
  def readValue(prompt: String): IO[String] = {
    IO.print(prompt) *> IO.readLine
  }

  def showError(error: AppError): IO[Unit] = {
    for {
      _ <- EventLogger.log(errorLevel(error), ErrorMessages.logText(error))
      _ <- IO.println(ErrorMessages.lines(error).mkString("\n"))
    } yield ()
  }

  private def ask[A](prompt: String)(parse: String => Either[AppError, A]): IO[A] = {
    readValue(prompt).flatMap { input =>
      parse(input.trim) match {
        case Right(value) => IO.pure(value)
        case Left(error) => showError(error).flatMap(_ => ask(prompt)(parse))
      }
    }
  }

  def readMenu[A](menu: Menu[A]): IO[A] = {
    val items = menu.items.zipWithIndex.map { case (item, index) =>
      s"${index + 1}. ${item.title}"
    }
    val prompt = s"\n${menu.title}\n${items.mkString("\n")}\n0. ${menu.backTitle}\nВаш выбор: "

    ask(prompt) { input =>
      input.toIntOption match {
        case Some(0) => Right(menu.backCommand)
        case Some(number) if number >= 1 && number <= menu.items.size =>
          Right(menu.items(number - 1).command)
        case _ => Left(AppError.UnknownMenuChoice(input))
      }
    }
  }

  def askPolicyName(): IO[String] = {
    ask("Название политики (латинские буквы, цифры, _ или -): ") { name =>
      if (name.matches("[A-Za-z0-9_-]+")) Right(name)
      else Left(AppError.InvalidPolicyName(name))
    }
  }

  def askInt(
    prompt: String,
    minimum: Int,
    maximum: Int,
    default: Option[Int] = None
  ): IO[Int] = {
    ask(prompt) { input =>
      val number = if (input.isEmpty) default else input.toIntOption
      number match {
        case Some(value) if value >= minimum && value <= maximum => Right(value)
        case Some(value) => Left(AppError.IntegerOutOfRange(value, minimum, maximum))
        case None => Left(AppError.NotAnInteger(input, minimum, maximum))
      }
    }
  }

  def askBoolean(prompt: String): IO[Boolean] = {
    ask(prompt)(input => input.toBooleanOption.toRight(AppError.NotABoolean(input)))
  }

  def askBlockedStrings(): IO[List[String]] = {
    readValue("Запрещённые подстроки через запятую (или пусто): ").map { input =>
      input.split(",").toList.map(_.trim).filter(_.nonEmpty)
    }
  }

  def askAllowedGroups(maximumLength: Int): IO[List[(SymbolsGroup, Int)]] = {
    val groups = SymbolsGroup.values.toList
    val items = groups.zipWithIndex.map { case (group, index) =>
      s"${index + 1}. $group (${group.title})"
    }

    for {
      _ <- IO.println("Доступные группы символов:\n" + items.mkString("\n"))
      selected <- ask("Введите номера нужных групп через пробел: ") { input =>
        val numbers = input.split("\\s+").toList.map(_.toIntOption)
        if (input.isEmpty) {
          Left(AppError.EmptyGroupSelection)
        } else if (numbers.forall(_.exists(n => n >= 1 && n <= groups.size))) {
          Right(numbers.flatten.distinct.sorted.map(n => groups(n - 1)))
        } else {
          Left(AppError.InvalidGroupSelection(input, groups.size))
        }
      }
      result <- selected.traverse { group =>
        val prompt = s"Минимальное количество символов группы $group (0 = необязательно): "
        askInt(prompt, 0, maximumLength).map(minimum => group -> minimum)
      }
    } yield result
  }

  private def errorLevel(error: AppError): String = error match {
    case AppError.UnknownMenuChoice(_) | AppError.NotAnInteger(_, _, _) |
         AppError.IntegerOutOfRange(_, _, _) | AppError.NotABoolean(_) |
         AppError.InvalidGroupSelection(_, _) | AppError.EmptyGroupSelection |
         AppError.InvalidPolicyName(_) => "WARN"
    case _ => "ERROR"
  }
}
