import cats.effect.{IO, IOApp}

object Main extends IOApp.Simple {
  def run: IO[Unit] = {
    for {
      service <- PolicyService.create()
      ui = new ConsoleUI(service)
      _ <- ui.run()
    } yield ()
  }
}
