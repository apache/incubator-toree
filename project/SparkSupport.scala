/*
 *  Licensed to the Apache Software Foundation (ASF) under one or more
 *  contributor license agreements.  See the NOTICE file distributed with
 *  this work for additional information regarding copyright ownership.
 *  The ASF licenses this file to You under the Apache License, Version 2.0
 *  (the "License"); you may not use this file except in compliance with
 *  the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License
 */

/**
 * The Spark release lines Toree builds against, and everything the build
 * derives from the chosen line.
 *
 * Every version here is read from the Spark release itself, from the
 * spark-parent and spark-core POMs on Maven Central. Scala in particular must be
 * the exact patch release Spark ships: the assembly does not bundle
 * scala-compiler or scala-library, so the interpreter runs on Spark's copy, and
 * a different patch release fails at runtime with NoSuchMethodError inside the
 * compiler.
 *
 * The Scala version is constant within each minor line (checked for every
 * 3.5.x and 4.x release through 4.3.0). Recheck it for each new patch release:
 * a release of a known line is accepted without a lookup here. Jackson is not
 * constant: Spark 4.0.0-4.0.2 ship 2.18.2 and 4.0.3+ ship 2.18.6; Spark
 * 4.1.0-4.1.1 ship 2.20.0 and 4.1.2+ ship 2.21.2. The Jackson version below is
 * the one the newest patch release of the line ships. On an older patch release of the line, Spark's own Jackson is the
 * copy loaded at runtime, because the Spark jars come first on the classpath.
 */
object SparkSupport {

  /**
   * @param line            Spark major.minor version, e.g. "4.3"
   * @param scalaVersions   Scala binary version to the exact Scala release this
   *                        Spark line ships for it; the first entry is the
   *                        default when SCALA_VERSION is not set
   */
  final case class SparkLine(
    line: String,
    scalaVersions: Seq[(String, String)],
    jacksonVersion: String,
    guavaVersion: String,
    py4jVersion: String
  ) {
    val major: Int = line.takeWhile(_ != '.').toInt

    /** JVM release the line requires at minimum; Toree's bytecode and JDK API use are held to it. */
    def javaRelease: Int = if (major >= 4) 17 else 8

    /**
     * Whether the assembly bundles its own Guava. Spark 3.5 builds keep
     * bundling Guava 14.0.1, as Toree always has. Spark 4 builds take Guava
     * from the Spark distribution, which ships this exact version and loads it
     * first anyway, so the assembly does not carry Guava 33 and the artifacts
     * it depends on. Jackson stays bundled on every line: play-json's
     * jackson-datatype modules pull in Jackson 2.11.4, and only the bundled
     * dependency raises it to Spark's version.
     */
    def bundleGuava: Boolean = major < 4

    /** Directory suffix for sources that differ between Spark major versions. */
    def sourceDirectoryName: String = s"scala-spark-$major"

    def scalaVersionFor(binaryVersion: Option[String]): String =
      binaryVersion match {
        case None => scalaVersions.head._2
        case Some(binary) =>
          scalaVersions.collectFirst { case (`binary`, full) => full }.getOrElse(
            sys.error(
              s"Spark $line does not ship Scala $binary. " +
                s"Set SCALA_VERSION to one of: ${scalaVersions.map(_._1).mkString(", ")}"
            )
          )
      }
  }

  val lines: Seq[SparkLine] = Seq(
    SparkLine(
      line = "3.5",
      scalaVersions = Seq("2.12" -> "2.12.18", "2.13" -> "2.13.8"),
      jacksonVersion = "2.15.2",
      guavaVersion = "14.0.1",
      py4jVersion = "0.10.9.7"
    ),
    SparkLine(
      line = "4.0",
      scalaVersions = Seq("2.13" -> "2.13.16"),
      jacksonVersion = "2.18.6",
      guavaVersion = "33.4.0-jre",
      py4jVersion = "0.10.9.9"
    ),
    SparkLine(
      line = "4.1",
      scalaVersions = Seq("2.13" -> "2.13.17"),
      jacksonVersion = "2.21.2",
      guavaVersion = "33.4.8-jre",
      py4jVersion = "0.10.9.9"
    )
  ) ++ Seq("4.2", "4.3").map { line =>
    SparkLine(
      line = line,
      scalaVersions = Seq("2.13" -> "2.13.18"),
      jacksonVersion = "2.21.2",
      guavaVersion = "33.6.0-jre",
      py4jVersion = "0.10.9.9"
    )
  }

  def lineFor(sparkVersion: String): SparkLine = {
    val line = sparkVersion.split("[.-]").take(2).mkString(".")
    lines.find(_.line == line).getOrElse(
      sys.error(
        s"Apache Spark $sparkVersion is not supported. " +
          s"Supported release lines: ${lines.map(_.line).mkString(", ")}"
      )
    )
  }
}
