import cats.syntax.all.*
import java.util.Properties

object PolicyProperties {
  def parse(properties: Properties, fileName: String): Either[AppError, PasswordPolicy] = {
    def invalid(key: String, reason: String): AppError = {
      AppError.InvalidConfiguration(fileName, key, reason)
    }

    def required(key: String): Either[AppError, String] = {
      Option(properties.getProperty(key)).toRight(invalid(key, "значение отсутствует в файле."))
    }

    def integer(key: String): Either[AppError, Int] = {
      required(key).flatMap { value =>
        value.toIntOption.toRight(invalid(key, "значение должно быть целым числом."))
      }
    }

    def nonNegative(key: String): Either[AppError, Int] = {
      integer(key).filterOrElse(_ >= 0, invalid(key, "значение не может быть отрицательным."))
    }

    def boolean(key: String): Either[AppError, Boolean] = {
      required(key).flatMap { value =>
        value.toBooleanOption.toRight(invalid(key, "значение должно быть true или false."))
      }
    }

    def readGroup(index: Int): Either[AppError, Option[(SymbolsGroup, Int)]] = {
      val key = s"allowedGroup.$index"
      for {
        name <- required(s"$key.name")
        group <- SymbolsGroup.fromName(name).toRight(invalid(s"$key.name", s"неизвестная группа '$name'."))
        minimum <- nonNegative(s"$key.minimum")
        enabled <- if (properties.containsKey(s"$key.enabled")) boolean(s"$key.enabled") else Right(true)
        _ <- Either.cond(
          enabled || minimum == 0,
          (),
          invalid(s"$key.minimum", "минимум задан для выключенной группы.")
        )
      } yield Option.when(enabled)(group -> minimum)
    }

    for {
      name <- required("name")
      description <- required("description")
      minimumLength <- integer("minimumLength")
      maximumLength <- integer("maximumLength")
      defaultLength <- integer("defaultLength")
      groupCount <- nonNegative("allowedGroupCount")
      groups <- (0 until groupCount).toList.traverse(readGroup)
      blockedSymbols <- required("blockedSymbols")
      allowRepeat <- boolean("allowRepeat")
      maximumRepeat <- integer("maxRepeatSymVal")
      allowSpace <- boolean("allowSpace")
      blockedCount <- nonNegative("blockedStringCount")
      blockedStrings <- (0 until blockedCount).toList.traverse(i => required(s"blockedString.$i"))
      policy = PasswordPolicy(
        name, description, minimumLength, maximumLength, defaultLength,
        groups.flatten, blockedSymbols.toList, allowRepeat, maximumRepeat, allowSpace, blockedStrings
      )
      valid <- PolicyValidator.validate(policy).left.map(AppError.InvalidPolicy.apply)
    } yield valid
  }

  def fromPolicy(policy: PasswordPolicy): Properties = {
    val properties = new Properties()
    properties.setProperty("name", policy.name)
    properties.setProperty("description", policy.description)
    properties.setProperty("minimumLength", policy.minimumLength.toString)
    properties.setProperty("maximumLength", policy.maximumLength.toString)
    properties.setProperty("defaultLength", policy.defaultLength.toString)
    properties.setProperty("allowedGroupCount", policy.allowedGroups.length.toString)

    policy.allowedGroups.zipWithIndex.foreach { case ((group, minimum), index) =>
      properties.setProperty(s"allowedGroup.$index.name", group.toString)
      properties.setProperty(s"allowedGroup.$index.minimum", minimum.toString)
      properties.setProperty(s"allowedGroup.$index.enabled", "true")
    }

    properties.setProperty("blockedSymbols", policy.blockedSymbols.mkString)
    properties.setProperty("allowRepeat", policy.allowRepeat.toString)
    properties.setProperty("maxRepeatSymVal", policy.maximumRepeat.toString)
    properties.setProperty("allowSpace", policy.allowSpace.toString)
    properties.setProperty("blockedStringCount", policy.blockedStrings.length.toString)

    policy.blockedStrings.zipWithIndex.foreach { case (value, index) =>
      properties.setProperty(s"blockedString.$index", value)
    }

    properties
  }
}
