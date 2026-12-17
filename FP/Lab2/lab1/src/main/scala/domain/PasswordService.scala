import cats.effect.IO
import java.security.SecureRandom
import scala.util.Random

final case class PasswordCheck(description: String, passed: Boolean)

final case class PasswordCheckResult(policyName: String, checks: List[PasswordCheck]) {
  def passed: Boolean = checks.forall(_.passed)

  def failedChecks: List[PasswordCheck] = checks.filterNot(_.passed)
}

object PasswordService {
  private val MaximumAttempts = 1000

  def generate(policy: PasswordPolicy, length: Int): IO[Either[AppError, String]] = {
    validateLength(policy, length) match {
      case Left(error) => IO.pure(Left(error))
      case Right(valid) => makePassword(valid, length)
    }
  }

  private def validateLength(policy: PasswordPolicy, length: Int): Either[AppError, PasswordPolicy] = {
    val required = policy.allowedGroups.map(_._2).sum
    val available = policy.availableCharacters.size

    if (length < policy.minimumLength || length > policy.maximumLength) {
      Left(AppError.LengthNotAllowed(policy.name, length, policy.minimumLength, policy.maximumLength))
    } else if (required > length) {
      Left(AppError.RequiredCharactersAboveLength(policy.name, required, length))
    } else if (!policy.allowRepeat && available < length) {
      Left(AppError.NotEnoughCharactersForLength(policy.name, available, length))
    } else {
      PolicyValidator.validate(policy).left.map(AppError.InvalidPolicy.apply)
    }
  }

  private def makePassword(policy: PasswordPolicy, length: Int): IO[Either[AppError, String]] = {
    IO.blocking {
      val random = new Random(new SecureRandom())
      val pool = policy.availableCharacters

      def choose(characters: List[Char], count: Int): List[Char] = {
        if (policy.allowRepeat) {
          List.fill(count)(characters(random.nextInt(characters.size)))
        } else {
          random.shuffle(characters).take(count)
        }
      }

      def candidate(): String = {
        val required = policy.allowedGroups.flatMap { case (group, minimum) =>
          choose(policy.allowedCharactersFor(group), minimum)
        }
        val remaining = if (policy.allowRepeat) pool else pool.diff(required)
        val extra = choose(remaining, length - required.size)
        random.shuffle(required ++ extra).mkString
      }

      Iterator.fill(MaximumAttempts)(candidate())
        .find(password => checkRules(policy, password).passed)
        .toRight(AppError.PasswordGenerationFailed(
          policy.name,
          "не удалось подобрать пароль, удовлетворяющий всем ограничениям"
        ))
    }
  }

  def check(policy: PasswordPolicy, password: String): Either[AppError, PasswordCheckResult] = {
    PolicyValidator.validate(policy)
      .left.map(AppError.InvalidPolicy.apply)
      .map(valid => checkRules(valid, password))
  }

  private def checkRules(policy: PasswordPolicy, password: String): PasswordCheckResult = {
    val allowedCharacters = policy.availableCharacters.toSet

    val lengthCheck = PasswordCheck(
      s"Длина от ${policy.minimumLength} до ${policy.maximumLength}",
      password.length >= policy.minimumLength && password.length <= policy.maximumLength
    )

    val allowedCharactersCheck = PasswordCheck(
      "Используются только разрешённые символы",
      password.forall(character => allowedCharacters.contains(character))
    )

    val groupChecks = policy.allowedGroups.map { case (group, minimum) =>
      val groupCharacters = policy.allowedCharactersFor(group).toSet
      val actual = password.count(character => groupCharacters.contains(character))
      PasswordCheck(
        s"Группа $group: найдено $actual, требуется минимум $minimum",
        actual >= minimum
      )
    }

    val blockedStringsCheck = PasswordCheck(
      "Запрещённые подстроки",
      !policy.blockedStrings.exists(part => part.nonEmpty && password.contains(part))
    )

    val repeatCheck = PasswordCheck(
      "Повторение символов соответствует политике",
      policy.allowRepeat || password.distinct.length == password.length
    )

    val runCheck = PasswordCheck(
      s"Не более ${policy.maximumRepeat} одинаковых символов подряд",
      withinRepeatLimit(password, policy.maximumRepeat)
    )

    PasswordCheckResult(
      policy.name,
      List(lengthCheck, allowedCharactersCheck) ++ groupChecks ++
        List(blockedStringsCheck, repeatCheck, runCheck)
    )
  }

  private def withinRepeatLimit(password: String, maximum: Int): Boolean = {
    def loop(index: Int, count: Int): Boolean = {
      if (index >= password.length) true
      else if (password(index) != password(index - 1)) loop(index + 1, 1)
      else if (count >= maximum) false
      else loop(index + 1, count + 1)
    }

    loop(1, 1)
  }
}
