scalaVersion := "3.3.6"

name := "password-policy-lab3"
organization := "ch.epfl.scala"
version := "1.0"

libraryDependencies += "org.typelevel" %% "cats-effect" % "3.5.7"

Compile / run / fork := true
Compile / run / connectInput := true
Compile / run / javaOptions += "-Dfile.encoding=UTF-8"
