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
import sbt._
import sbt.Keys._
import scala.util.Properties

object Dependencies {

  // Declared first: the Def.setting values below read them during object initialization.
  val sparkVersion = settingKey[String]("Version of Apache Spark to use in Toree") // defined in root build
  val sparkLine = settingKey[SparkSupport.SparkLine]("Spark release line of sparkVersion, with the versions it ships") // defined in root build

  // Libraries
  val pekkoVersion = "1.1.5" // Apache v2
  val pekkoActor = "org.apache.pekko" %% "pekko-actor" % pekkoVersion // Apache v2
  val pekkoSlf4j = "org.apache.pekko" %% "pekko-slf4j" % pekkoVersion // Apache v2
  val pekkoTestkit = "org.apache.pekko" %% "pekko-testkit" % pekkoVersion // Apache v2

  val asmVersion = "9.9"
  val asm = "org.ow2.asm" % "asm" % asmVersion // BSD 3-clause, used for detecting plugins

  val commonsExec = "org.apache.commons" % "commons-exec" % "1.3" // Apache v2

  val config = "com.typesafe" % "config" % "1.4.3" // Apache v2

  val coursierVersion = "2.0.0"
  val coursier = "io.get-coursier" %% "coursier" % coursierVersion // Apache v2
  val coursierCache = "io.get-coursier" %% "coursier-cache" % coursierVersion // Apache v2

  // NOTE: Apache Ivy is deliberately not declared here. IvyDependencyDownloader
  // imports org.apache.ivy, but those classes come transitively from spark-core,
  // which is a "provided" dependency, so Ivy is not bundled in the assembly and
  // must not be listed in etc/legal. See etc/legal/README.md.

  // use the Jackson version of the Spark line built against (see SparkSupport)
  val jacksonDatabind = Def.setting{ "com.fasterxml.jackson.core" % "jackson-databind" % sparkLine.value.jacksonVersion } // Apache v2

  val jeroMq = "org.zeromq" % "jeromq" % "0.5.3" // MPL v2

  val joptSimple = "net.sf.jopt-simple" % "jopt-simple" % "4.9" // MIT

  val jvmRepr = "com.github.jupyter" % "jvm-repr" % "0.1.0" // BSD 3-clause

  val playJson = "com.typesafe.play" %% "play-json" % "2.9.4" // Apache v2

  val scalaCompiler = Def.setting{ "org.scala-lang" % "scala-compiler" % scalaVersion.value } // BSD 3-clause
  val scalaLibrary = Def.setting{ "org.scala-lang" % "scala-library" % scalaVersion.value } // BSD 3-clause
  val scalaReflect = Def.setting{ "org.scala-lang" % "scala-reflect" % scalaVersion.value } // BSD 3-clause

  val scalaTest = "org.scalatest" %% "scalatest" % "3.2.16" // Apache v2
  val scalaTestMockito = "org.scalatestplus" %% "mockito-4-11" % "3.2.16.0" // Apache v2
  val mockitoInline = "org.mockito" % "mockito-inline" % "4.11.0" // MIT
  // Mockito 4.11 brings Byte Buddy 1.12.19, whose inline mock maker cannot
  // instrument classes on Java 21 ("Could not modify all classes"). Test only.
  val byteBuddyVersion = "1.18.17"
  val byteBuddy = "net.bytebuddy" % "byte-buddy" % byteBuddyVersion // Apache v2
  val byteBuddyAgent = "net.bytebuddy" % "byte-buddy-agent" % byteBuddyVersion // Apache v2

  // pekko-slf4j 1.1.5 requires 2.0.16 and evicts anything lower; keep this in
  // sync with what actually resolves, since etc/legal/LICENSE_extras must
  // record the resolved version
  val slf4jApi = "org.slf4j" % "slf4j-api" % "2.0.16" // MIT

  val sparkCore = Def.setting{ "org.apache.spark" %% "spark-core" % sparkVersion.value } // Apache v2
  val sparkGraphX = Def.setting{ "org.apache.spark" %% "spark-graphx" % sparkVersion.value } // Apache v2
  val sparkMllib = Def.setting{ "org.apache.spark" %% "spark-mllib" % sparkVersion.value } // Apache v2
  val sparkRepl = Def.setting{ "org.apache.spark" %% "spark-repl" % sparkVersion.value } // Apache v2
  val sparkSql = Def.setting{ "org.apache.spark" %% "spark-sql" % sparkVersion.value } // Apache v2
  val sparkStreaming = Def.setting{ "org.apache.spark" %% "spark-streaming" % sparkVersion.value } // Apache v2

  val springCore = "org.springframework" % "spring-core" % "5.2.2.RELEASE"// Apache v2

  // TOREE-552 Align Guava with Spark
  val guava = Def.setting{
    val module = "com.google.guava" % "guava" % sparkLine.value.guavaVersion
    if (sparkLine.value.bundleGuava) module else module % "provided"
  } // Apache v2

  // Projects
  val sparkAll = Def.setting{
    Seq(
      sparkCore.value % "provided",
      sparkGraphX.value % "provided",
      sparkMllib.value % "provided",
      sparkRepl.value % "provided",
      sparkSql.value % "provided",
      sparkStreaming.value % "provided"
    )
  }

  val py4j = Def.setting{ "net.sf.py4j" % "py4j" % sparkLine.value.py4jVersion % "provided" }

}
