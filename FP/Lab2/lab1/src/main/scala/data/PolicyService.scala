import cats.effect.{IO, Ref}
import java.nio.file.Path

object PolicyService {
  private val DefaultPolicyName = "default_politic"

  def create(): IO[PolicyService] = {
    Ref.of[IO, List[(Path, PasswordPolicy)]](Nil).map(new PolicyService(_))
  }
}

final class PolicyService private (loaded: Ref[IO, List[(Path, PasswordPolicy)]]) {
  import PolicyService.DefaultPolicyName

  def reload(): IO[Either[AppError, Int]] = {
    PolicyStorage.loadAllPolicies().flatMap {
      case Left(error) => IO.pure(Left(error))
      case Right(policies) =>
        if (policies.exists(_._2.name == DefaultPolicyName)) {
          loaded.set(policies).as(Right(policies.size))
        } else {
          IO.pure(Left(AppError.DefaultPolicyNotLoaded(DefaultPolicyName)))
        }
    }
  }

  def defaultPolicy: IO[Either[AppError, PasswordPolicy]] = {
    loaded.get.map { policies =>
      val policy = policies.find(_._2.name == DefaultPolicyName).map(_._2)
      policy.toRight(AppError.DefaultPolicyNotLoaded(DefaultPolicyName))
    }
  }

  def listPolicies(): IO[Either[AppError, List[(Path, String)]]] = {
    loaded.get.flatMap {
      case Nil =>
        PolicyStorage.listPolicyFiles().map { result =>
          result.map(_.map(path => path -> path.getFileName.toString.stripSuffix(".properties")))
        }
      case policies =>
        IO.pure(Right(policies.map { case (path, policy) => path -> policy.name }))
    }
  }

  def openPolicy(path: Path): IO[Either[AppError, PasswordPolicy]] = {
    loaded.get.flatMap { policies =>
      policies.find(_._1 == path) match {
        case Some((_, policy)) => IO.pure(Right(policy))
        case None => PolicyStorage.loadPolicy(path)
      }
    }
  }

  def createPolicy(policy: PasswordPolicy): IO[Either[AppError, Path]] = {
    PolicyValidator.validate(policy) match {
      case Left(error) => IO.pure(Left(AppError.InvalidPolicy(error)))
      case Right(valid) => PolicyStorage.createPolicy(valid)
    }
  }

  def update(policy: PasswordPolicy, path: Path): IO[Either[AppError, PasswordPolicy]] = {
    PolicyValidator.validate(policy) match {
      case Left(error) => IO.pure(Left(AppError.InvalidPolicy(error)))
      case Right(valid) =>
        PolicyStorage.savePolicy(valid, path).flatMap {
          case Left(error) => IO.pure(Left(error))
          case Right(_) =>
            loaded.update { policies =>
              policies.map {
                case (savedPath, _) if savedPath == path => path -> valid
                case other => other
              }
            }.as(Right(valid))
        }
    }
  }
}
