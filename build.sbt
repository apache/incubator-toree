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

import scala.util.Properties
import sbtassembly.AssemblyOption

// The Spark version picks everything else: the Scala release (which must be the
// exact one that Spark distribution ships, because scala-compiler and
// scala-library come from Spark at runtime and are not bundled in the
// assembly), the JVM target and the versions of libraries aligned with Spark.
// See project/SparkSupport.scala.
// SCALA_VERSION selects the Scala binary version (2.12 or 2.13) where the Spark
// line ships more than one.

// Version settings
ThisBuild / version := Properties.envOrElse("VERSION", "0.0.0-dev") +
  (if ((ThisBuild / isSnapshot ).value) "-SNAPSHOT" else "")
ThisBuild / isSnapshot := Properties.envOrElse("IS_SNAPSHOT","true").toBoolean
ThisBuild / organization := "org.apache.toree.kernel"
ThisBuild / Dependencies.sparkVersion := {
  val envVar = "APACHE_SPARK_VERSION"
  val defaultVersion = "3.5.10"

  Properties.envOrNone(envVar).map(_.trim).filter(_.nonEmpty) match {
    case None =>
      sLog.value.info(s"Using default Apache Spark version $defaultVersion!")
      defaultVersion
    case Some(version) =>
      sLog.value.info(s"Using Apache Spark version $version, provided from $envVar")
      version
  }
}
ThisBuild / Dependencies.sparkLine := SparkSupport.lineFor((ThisBuild / Dependencies.sparkVersion).value)
ThisBuild / crossScalaVersions := (ThisBuild / Dependencies.sparkLine).value.scalaVersions.map(_._2)
ThisBuild / scalaVersion :=
  (ThisBuild / Dependencies.sparkLine).value.scalaVersionFor(sys.env.get("SCALA_VERSION").map(_.trim).filter(_.nonEmpty))
// Spark 3.5 and 4.0 bring scala-collection-compat 2.7.0 onto the compile
// classpath as a provided dependency; compile against the version they ship.
// No build bundles it, and later Spark lines do not bring it at all.
ThisBuild / dependencyOverrides += "org.scala-lang.modules" %% "scala-collection-compat" % "2.7.0"

// Compiler settings
ThisBuild / scalacOptions ++= Seq(
  "-deprecation",
  "-unchecked",
  "-feature",
  "-language:reflectiveCalls"
) ++ ((ThisBuild / Dependencies.sparkLine).value.javaRelease match {
  case 8 => Seq("-target:jvm-1.8")
  case release => Seq("-release", release.toString)
})
// Java-based options for compilation (all tasks)
// NOTE: Providing a blank flag causes failures, only uncomment with options
// Compile / javacOptions ++= Seq(""),
// Java-based options for just the compile task
ThisBuild / javacOptions ++= Seq(
  "-Xlint:all",   // Enable all Java-based warnings
  "-Xlint:-path", // Suppress path warnings since we get tons of them
  "-Xlint:-options", // Suppress "options" warnings
  "-Xlint:-processing", // Suppress annotation processing warnings
  "-Werror"        // Treat warnings as errors
) ++ ((ThisBuild / Dependencies.sparkLine).value.javaRelease match {
  case 8 => Seq("-source", "1.8", "-target", "1.8")
  case release => Seq("--release", release.toString)
})
// Options provided to forked JVMs through sbt, based on our .jvmopts file
ThisBuild / javaOptions ++= Seq(
  "-Xms1024M", "-Xmx4096M", "-Xss2m", "-XX:MetaspaceSize=1024M",
  "-XX:ReservedCodeCacheSize=256M", "-XX:+HeapDumpOnOutOfMemoryError"
)
// Forked sbt tests start local SparkContexts directly rather than via spark-submit,
// so pass the options of JavaModuleOptions.DEFAULT_MODULE_OPTIONS here: the union
// of Spark 3.5's and Spark 4's lists. A test JVM may get an option its Spark
// line does not set, such as the netty ones on Spark 3.5; none of them changes
// what the tests check. -XX:+IgnoreUnrecognizedVMOptions keeps the same list
// working on Java 8 and on JVMs that lack the newer flags.
ThisBuild / javaOptions ++= Seq(
  "-XX:+IgnoreUnrecognizedVMOptions",
  "--add-opens=java.base/java.lang=ALL-UNNAMED",
  "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
  "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
  "--add-opens=java.base/java.io=ALL-UNNAMED",
  "--add-opens=java.base/java.net=ALL-UNNAMED",
  "--add-opens=java.base/java.nio=ALL-UNNAMED",
  "--add-opens=java.base/java.util=ALL-UNNAMED",
  "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED",
  "--add-opens=java.base/java.util.concurrent.atomic=ALL-UNNAMED",
  "--add-opens=java.base/jdk.internal.ref=ALL-UNNAMED",
  "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
  "--add-opens=java.base/sun.nio.cs=ALL-UNNAMED",
  "--add-opens=java.base/sun.security.action=ALL-UNNAMED",
  "--add-opens=java.base/sun.util.calendar=ALL-UNNAMED",
  "--add-opens=java.security.jgss/sun.security.krb5=ALL-UNNAMED",
  "-Djdk.reflect.useDirectMethodHandle=false",
  "-Dio.netty.tryReflectionSetAccessible=true",
  "-Dio.netty.allocator.type=pooled",
  "-Dio.netty.handler.ssl.defaultEndpointVerificationAlgorithm=NONE",
  "--sun-misc-unsafe-memory-access=allow",
  "--enable-native-access=ALL-UNNAMED"
) ++ (
  // Java 11 has no vector module and does not start with it; Spark 4 needs Java 17.
  if ((ThisBuild / Dependencies.sparkLine).value.major >= 4) Seq("--add-modules=jdk.incubator.vector")
  else Nil
)
// Mockito's inline mock maker self-attaches through the attach API, whose native
// library loads once per JVM; fork tests so each module mocks in its own JVM.
ThisBuild / Test / fork := true
// Add additional test option to show time taken per test
ThisBuild / Test / testOptions += Tests.Argument("-oDF")
// Build-wide dependencies
ThisBuild / resolvers ++= Seq(
  "Apache Snapshots" at "https://repository.apache.org/snapshots/",
  "Jitpack" at "https://jitpack.io"
)
ThisBuild / updateOptions := updateOptions.value.withCachedResolution(true)
ThisBuild / libraryDependencies ++= Seq(
  Dependencies.scalaTest % "test",
  Dependencies.scalaTestMockito % "test",
  Dependencies.mockitoInline % "test",
  Dependencies.byteBuddy % "test",
  Dependencies.byteBuddyAgent % "test",
  Dependencies.jacksonDatabind.value % "test"
)

// Publish settings
ThisBuild / pgpPassphrase := Some(Properties.envOrElse("MAVEN_GPG_PASSPHRASE","").toArray)
ThisBuild / publishTo := {
  if (isSnapshot.value)
    Some("Apache Staging Repo" at "https://repository.apache.org/content/repositories/snapshots/")
  else
    Some("Apache Staging Repo" at "https://repository.apache.org/content/repositories/staging/")
}
// The incubation disclaimer is read from DISCLAIMER rather than repeated here, so
// the published POMs cannot drift from the file the ASF requires us to ship. The
// layout matches the assembly POM that the Makefile renders from
// etc/templates/toree-assembly-pom.xml: the summary, a blank line, then DISCLAIMER
// verbatim. CommonPlugin indents it and keeps the line breaks in the written POM.
def pomDescription(baseDir: File, summary: String*): String =
  (summary ++ Seq("") ++ IO.readLines(baseDir / "DISCLAIMER")).mkString("\n")
ThisBuild / description := pomDescription((ThisBuild / baseDirectory).value,
  "Apache Toree is a Jupyter Notebook kernel that provides interactive",
  "applications to connect to and use Apache Spark using Scala language.")
// Without this, sbt fills <organization><name> with the groupId, and that element
// would also override the ASF organization inherited from the apache parent POM.
ThisBuild / organizationName := "The Apache Software Foundation"
ThisBuild / organizationHomepage := Some(url("https://www.apache.org/"))
ThisBuild / licenses := Seq("Apache License, Version 2.0" -> url("https://www.apache.org/licenses/LICENSE-2.0.txt"))
ThisBuild / pomExtra := {
  <parent>
    <groupId>org.apache</groupId>
    <artifactId>apache</artifactId>
    <version>39</version>
  </parent>
  <url>https://toree.apache.org/</url>
  <scm>
    <url>https://github.com/apache/incubator-toree</url>
    <connection>scm:git:https://gitbox.apache.org/repos/asf/incubator-toree.git</connection>
    <developerConnection>scm:git:git@github.com:apache/incubator-toree.git</developerConnection>
    <tag>HEAD</tag>
  </scm>
}
ThisBuild / credentials ++= (if ((Path.userHome / ".ivy2" / ".credentials").exists) Seq(Credentials(Path.userHome / ".ivy2" / ".credentials")) else Nil)

// Project structure

/**
  * Settings applied to every module's own (non-assembly) jar so that, unlike the
  * assembly jars (which bundle the dist/toree-legal set separately), each plain
  * published jar carries the project's own top-level LICENSE, NOTICE and DISCLAIMER.
  * Must be scoped to Compile/packageBin directly (not ThisBuild) and appended with
  * ++=, since packageBin's mappings are defined per-project by the JVM plugin and a
  * ThisBuild-scoped assignment is never consulted once that per-project default
  * exists; := would also replace the class/resource mappings instead of adding to them.
  */
lazy val legalFileMappings = Seq(
  Compile / packageBin / mappings ++= Seq(
    file("LICENSE") -> "LICENSE",
    file("NOTICE") -> "NOTICE",
    file("DISCLAIMER") -> "DISCLAIMER"
  )
)

/**
  * Settings applied to the projects that produce an assembly (fat) jar, so that
  * DISCLAIMER, LICENSE and NOTICE from dist/toree-legal land under META-INF instead
  * of the jar root (TOREE-569), matching standard jar conventions. The third-party
  * licenses/ directory from the same source is untouched by this and stays at the
  * jar root, since the ticket only asks to relocate those three files.
  *
  * dist/toree-legal's own on-disk layout is deliberately left alone: `make dist`
  * also copies it directly into the release distribution root, where ASF policy
  * requires LICENSE/NOTICE/DISCLAIMER to stay top-level - a separate concern from
  * how they're laid out inside this jar. So rather than restructure that shared
  * directory, unmanagedResources/excludeFilter drops the three files from the
  * regular (root-level) resource scan, and a resourceGenerator copies them
  * straight into META-INF instead.
  */
lazy val assemblyLegalFiles = Seq(
  Compile / unmanagedResourceDirectories += {
    (ThisBuild / baseDirectory).value / "dist/toree-legal"
  },
  Compile / unmanagedResources / excludeFilter :=
    (Compile / unmanagedResources / excludeFilter).value || "LICENSE" || "NOTICE" || "DISCLAIMER",
  Compile / resourceGenerators += Def.task {
    val legalDir = (ThisBuild / baseDirectory).value / "dist/toree-legal"
    val outDir = (Compile / resourceManaged).value / "META-INF"
    Seq("LICENSE", "NOTICE", "DISCLAIMER").map { name =>
      val target = outDir / name
      IO.copyFile(legalDir / name, target)
      target
    }
  }.taskValue
)

/** Root Toree project. */
lazy val root = (project in file("."))
  .settings(name := "toree")
  .settings(legalFileMappings)
  .settings(assemblyLegalFiles)
  .aggregate(
    macros,protocol,plugins,sparkMonitorPlugin,communication,kernelApi,client,scalaInterpreter,sqlInterpreter,kernel
  )
  .dependsOn(
    macros,protocol,communication,kernelApi,client,scalaInterpreter,sqlInterpreter,kernel
  )

/**
  * Project representing macros in Scala that must be compiled separately from
  * any other project using them.
  */
lazy val macros = (project in file("macros"))
  .settings(name := "toree-macros")
  .settings(legalFileMappings)

/**
  * Project representing the IPython kernel message protocol in Scala. Used
  * by the client and kernel implementations.
  */
lazy val protocol = (project in file("protocol"))
  .settings(name := "toree-protocol")
  .settings(legalFileMappings)
  .dependsOn(macros)

/**
  * Project representing base plugin system for the Toree infrastructure.
  */
lazy val plugins = (project in file("plugins"))
  .settings(name := "toree-plugins")
  .settings(legalFileMappings)
  .dependsOn(macros)

/**
  * Project representing the SparkMonitor plugin for Toree.
  */
lazy val sparkMonitorPlugin = (project in file("spark-monitor-plugin"))
  .settings(name := "toree-spark-monitor-plugin")
  .settings(description := pomDescription((ThisBuild / baseDirectory).value,
    "Apache Toree plugin that reports Apache Spark application, job, stage, task",
    "and executor events to Jupyter clients through a SparkMonitor comm channel."))
  .settings(legalFileMappings)
  // Mirrors the root project's own dist/toree-legal wiring so this project's
  // assembly jar carries the same LICENSE/NOTICE/DISCLAIMER/third-party licenses
  // bundle as toree-assembly (TOREE-570), under META-INF (TOREE-569).
  .settings(assemblyLegalFiles)
  .dependsOn(macros, protocol, plugins, kernel, kernelApi)

/**
  * Project representing forms of communication used as input/output for the
  * client/kernel.
  */
lazy val communication = (project in file("communication"))
  .settings(name := "toree-communication")
  .settings(legalFileMappings)
  .dependsOn(macros, protocol)

/**
* Project representing the kernel-api code used by the Spark Kernel. Others can
* import this to implement their own magics and plugins.
*/
lazy val kernelApi = (project in file("kernel-api"))
  .settings(name := "toree-kernel-api")
  .settings(legalFileMappings)
  .dependsOn(macros, plugins)

/**
* Project representing the client code for connecting to the kernel backend.
*/
lazy val client = (project in file("client"))
  .settings(name := "toree-client")
  .settings(legalFileMappings)
  .dependsOn(macros, protocol, communication)

/**
* Project represents the scala interpreter used by the Spark Kernel.
*/
lazy val scalaInterpreter = (project in file("scala-interpreter"))
  .settings(name := "toree-scala-interpreter")
  .settings(legalFileMappings)
  .dependsOn(plugins, protocol, kernelApi)

/**
* Project represents the SQL interpreter used by the Spark Kernel.
*/
lazy val sqlInterpreter = (project in file("sql-interpreter"))
  .settings(name := "toree-sql-interpreter")
  .settings(legalFileMappings)
  .dependsOn(plugins, protocol, kernelApi, scalaInterpreter)

/**
* Project representing the kernel code for the Spark Kernel backend.
*/
lazy val kernel = (project in file("kernel"))
  .settings(name := "toree-kernel")
  .settings(legalFileMappings)
  .dependsOn(
    macros % "test->test;compile->compile",
    protocol % "test->test;compile->compile",
    communication % "test->test;compile->compile",
    kernelApi % "test->test;compile->compile",
    scalaInterpreter % "test->test;compile->compile",
    sqlInterpreter % "test->test;compile->compile"
  )

// Root project settings
enablePlugins(ScalaUnidocPlugin)
(ScalaUnidoc / unidoc / scalacOptions) ++= Seq(
  "-Ymacro-expand:none",
  "-skip-packages", "org.apache.pekko:scala",
  "-no-link-warnings" // Suppresses problems with Scaladoc @throws links
)

libraryDependencies ++= Dependencies.sparkAll.value

assembly / assemblyShadeRules := Seq(
  ShadeRule.rename("org.objectweb.asm.**" -> "shadeasm.@0").inAll
)

assembly / assemblyMergeStrategy := {
  case "module-info.class" => MergeStrategy.discard
  case PathList("META-INF", "versions", "9", "module-info.class") => MergeStrategy.discard
  case x =>
    val oldStrategy = (assembly / assemblyMergeStrategy).value
    oldStrategy(x)
}

assembly / test := {}
assembly / assemblyOption ~= {
  _.withIncludeScala(false)
}
assembly / aggregate := false
// sbt-assembly's default jar name omits the Scala binary version; add it so
// the artifact name matches the Maven convention used by Spark/Hadoop/Flink
// (e.g. toree-assembly_2.12-0.6.0-incubating.jar) instead of colliding across
// cross-builds.
assembly / assemblyJarName := s"toree-assembly_${scalaBinaryVersion.value}-${version.value}.jar"

Global / excludeLintKeys ++= Set(pgpPassphrase, mappings)
