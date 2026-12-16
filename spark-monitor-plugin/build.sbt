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

// Needed for SparkMonitor plugin
libraryDependencies ++= Dependencies.sparkAll.value
libraryDependencies ++= Seq(
  Dependencies.playJson,
  Dependencies.py4j.value
)

// Test dependencies
libraryDependencies += Dependencies.scalaCompiler.value % "test"

// Assembly configuration for separate jar
enablePlugins(AssemblyPlugin)

assembly / assemblyMergeStrategy := {
  case "module-info.class" => MergeStrategy.discard
  case PathList("META-INF", "versions", "9", "module-info.class") => MergeStrategy.discard
  // Keep this project's own DISCLAIMER/LICENSE/NOTICE (TOREE-569) out of the
  // blanket META-INF discard below, which exists for unrelated META-INF noise
  // (service descriptors, signature files, etc.) from bundled dependencies.
  case x @ PathList("META-INF", file)
      if file == "DISCLAIMER" || file.startsWith("LICENSE") || file.startsWith("NOTICE") =>
    val oldStrategy = (assembly / assemblyMergeStrategy).value
    oldStrategy(x)
  case PathList("META-INF", xs @ _*) => MergeStrategy.discard
  case x =>
    val oldStrategy = (assembly / assemblyMergeStrategy).value
    oldStrategy(x)
}

assembly / assemblyOption ~= {
  _.withIncludeScala(false)
}

assembly / test := {}

// Matches the root project's assemblyJarName convention (see build.sbt): embed
// the Scala binary version so the filename follows Spark/Hadoop/Flink naming.
assembly / assemblyJarName := s"toree-spark-monitor-plugin-assembly_${scalaBinaryVersion.value}-${version.value}.jar"
