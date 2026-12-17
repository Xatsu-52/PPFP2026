import cats.effect.IO
import cats.effect.std.Console
import java.nio.file.Files
import java.nio.file.StandardOpenOption.{APPEND, CREATE}
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object EventLogger {
  private val timestampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

  def log(level: String, message: String): IO[Unit] = {
    val write = for {
      directory <- ProjectPaths.findDirectory("Logs")
      now <- IO.delay(LocalDateTime.now())
      file = directory.resolve(s"password-generator-${now.toLocalDate}.log")
      entry = s"${now.format(timestampFormat)} $level $message\n"
      _ <- IO.blocking {
        Files.createDirectories(directory)
        Files.writeString(file, entry, CREATE, APPEND)
      }
    } yield ()

    write.handleErrorWith { error =>
      Console[IO].errorln(s"Не удалось записать журнал: ${error.getMessage}")
    }
  }
}
