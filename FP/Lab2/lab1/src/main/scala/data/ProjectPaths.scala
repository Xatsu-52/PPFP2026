import cats.effect.IO
import java.nio.file.{Files, Path}

object ProjectPaths {
  def findDirectory(name: String): IO[Path] = IO.blocking {
    val current = Path.of("").toAbsolutePath
    val roots = List(current, current.resolve("lab1"), current.resolve("Lab2/lab1"))
    val project = roots.find(root => Files.isRegularFile(root.resolve("build.sbt")))
    project.getOrElse(current).resolve(name)
  }
}
