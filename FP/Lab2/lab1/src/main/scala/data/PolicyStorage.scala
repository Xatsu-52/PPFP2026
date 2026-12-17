import cats.effect.IO
import cats.syntax.all.*
import java.nio.file.{FileAlreadyExistsException, Files, Path, StandardOpenOption}
import java.util.Properties
import scala.jdk.CollectionConverters.*
import scala.util.Using

object PolicyStorage {
  private def configDirectory: IO[Path] = ProjectPaths.findDirectory("PswConfigs")

  def listPolicyFiles(): IO[Either[AppError, List[Path]]] = {
    configDirectory.flatMap { directory =>
      fileOperation("чтение списка политик") {
        if (!Files.isDirectory(directory)) {
          Left(AppError.ConfigurationDirectoryMissing(directory))
        } else {
          val files = Using.resource(Files.list(directory)) { stream =>
            stream.iterator().asScala.filter { path =>
              val name = path.getFileName.toString
              name.endsWith(".properties") && name != "application.properties" && Files.isRegularFile(path)
            }.toList.sortBy(_.getFileName.toString)
          }
          if (files.isEmpty) Left(AppError.NoPoliciesFound(directory))
          else Right(files)
        }
      }
    }
  }

  def loadPolicy(path: Path): IO[Either[AppError, PasswordPolicy]] = {
    val fileName = path.getFileName.toString
    fileOperation(s"чтение файла $fileName") {
      if (!Files.isRegularFile(path)) {
        Left(AppError.ConfigurationFileMissing(path))
      } else {
        val properties = new Properties()
        Using.resource(Files.newInputStream(path)) { input =>
          properties.load(input)
        }
        PolicyProperties.parse(properties, fileName)
      }
    }.flatTap {
      case Right(policy) =>
        EventLogger.log("INFO", s"Конфигурация загружена и проверена: policy=${policy.name}")
      case Left(_) => IO.unit
    }
  }

  def loadAllPolicies(): IO[Either[AppError, List[(Path, PasswordPolicy)]]] = {
    listPolicyFiles().flatMap {
      case Left(error) => IO.pure(Left(error))
      case Right(files) =>
        files.traverse(loadPolicy).map { results =>
          results.sequence.map(policies => files.zip(policies))
        }
    }
  }

  def createPolicy(policy: PasswordPolicy): IO[Either[AppError, Path]] = {
    configDirectory.flatMap { directory =>
      val path = directory.resolve(s"${policy.name}.properties")
      writePolicy(policy, path, StandardOpenOption.CREATE_NEW)
    }
  }

  def savePolicy(policy: PasswordPolicy, path: Path): IO[Either[AppError, Path]] = {
    writePolicy(policy, path, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
  }

  private def writePolicy(
    policy: PasswordPolicy,
    path: Path,
    options: StandardOpenOption*
  ): IO[Either[AppError, Path]] = {
    fileOperation("сохранение политики") {
      Files.createDirectories(path.getParent)
      try {
        Using.resource(Files.newOutputStream(path, options*)) { output =>
          PolicyProperties.fromPolicy(policy).store(output, s"Password policy: ${policy.name}")
        }
        Right(path)
      } catch {
        case _: FileAlreadyExistsException => Left(AppError.PolicyAlreadyExists(policy.name, path))
      }
    }.flatTap {
      case Right(_) => EventLogger.log("INFO", s"Политика сохранена: policy=${policy.name}")
      case Left(_) => IO.unit
    }
  }

  private def fileOperation[A](operation: String)(action: => Either[AppError, A]): IO[Either[AppError, A]] = {
    IO.blocking(action).handleError { error =>
      val reason = Option(error.getMessage).getOrElse(error.getClass.getSimpleName)
      Left(AppError.IoFailure(operation, reason))
    }
  }
}
