<!--
    Licensed to the Apache Software Foundation (ASF) under one
    or more contributor license agreements.  See the NOTICE file
    distributed with this work for additional information
    regarding copyright ownership.  The ASF licenses this file
    to you under the Apache License, Version 2.0 (the
    "License"); you may not use this file except in compliance
    with the License.  You may obtain a copy of the License at

      http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing,
    software distributed under the License is distributed on an
    "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
    KIND, either express or implied.  See the License for the
    specific language governing permissions and limitations
    under the License.
-->

# RELEASE_NOTES

## Unreleased

* Upgrade to Apache Spark 3.5.10
* Support running on Java 17
* Replace classutil with ASM for plugin scanning (fixes magic loading on Java 17)
* Route System.err output to the stderr stream instead of stdout
* Fix failed cells leaking `lastException = null` into the next cell's output
* Allow defining and using case classes with Spark in the same cell on a cluster.
  Toree compiles such a cell's classes before the rest of it. One case can
  change a result: if the cell defines a value with the same name as an
  implicit from an earlier cell, the classes still use the earlier implicit.
  Define the classes in their own cell to avoid it.
* Fix is_complete returning invalid for valid Scala 2.13 code
* Run each magic once per call (bridge methods made line and cell magics run twice)
* Add support for Apache Spark 4.0, 4.1, 4.2 and 4.3 (Scala 2.13, Java 17 and 21),
  selected with APACHE_SPARK_VERSION; the build picks the Scala release that Spark
  line ships and the Guava and Jackson versions of its newest patch release
* Start the kernel on Java 18 and later, where the JVM refuses the security manager by
  default; there, notebook code that calls System.exit stops the kernel. On Java 18 to 23,
  `--driver-java-options=-Djava.security.manager=allow` in SPARK_OPTS keeps the guard
* List each tab completion once on Scala 2.13 instead of once per overload

### Breaking Changes

* `PluginSearcher.internal` and `PluginSearcher.search` return
  `org.apache.toree.plugins.ClassInfo` instead of classutil's
  `org.clapper.classutil.ClassInfo`, and the protected `newClassFinder`
  methods are replaced by `loadClasses`. Code that consumed classutil types from
  the plugin API must switch to the new type, which carries only the class name,
  superclass, interfaces, whether it is concrete, and its location.
* The execute request handled by `ExecuteRequestRelay`, `InterpreterActor` and
  `ExecuteRequestTaskActor` carries a separate stderr stream:
  `(ExecuteRequest, KernelMessage, OutputStream, OutputStream)`. Code that sends
  the old three-element tuple to these actors directly must add the stream.
  Jupyter clients are unaffected.

## 0.6.0-incubating (xx)

* Add support to Scala 2.13
* Remove support to Scala 2.11
* Upgrade to Apache Spark 3.4.4
* Added support to Jupyter Spark monitor
* Downgrade Guava to 14.0.1 to align with Spark
* Migrated to use Apache Pekko instead of Akka
* Update ScalaInterpreter to use context classloader
* Add support to ARM platform on docker images
* Reply message should implement status field
* Fix deadlock on closing ZMQ by upgrading jeromq to 0.5.3
* Update AddJar command to support AWS S3a cloud storage
* Update AddJar command to support Google cloud storage
* Fire postRunCell event after cell execution
* Deploy the `toree-assembly` jar with a complete POM carrying the license,
  description, incubation disclaimer, project URL and SCM metadata, replacing
  the minimal POM Maven generated when no POM was supplied

### Breaking Changes

* Release artifact naming has been updated for Apache compliance:
  - Binary packages: `toree-<VERSION>-bin.tar.gz` → `apache-toree-<VERSION>-bin.tar.gz`
  - Source packages: `toree-<VERSION>-src.tar.gz` → `apache-toree-<VERSION>-src.tar.gz`
  - Binary archive top-level directory: `toree-<VERSION>/` → `apache-toree-<VERSION>/`
  - Source archive top-level directory: `toree-<VERSION>-src/` → `apache-toree-<VERSION>-src/`
  - Distribution directories: `dist/toree-bin` and `dist/toree-src` →
    `dist/apache-toree-bin` and `dist/apache-toree-src`
  - pip packages remain as `toree` and `apache-toree` (no change)
  - Staging layout on dist.apache.org: the `toree` directory holding the binary
    and source artifacts is now `apache-toree`
* The GPG passphrase is read from `MAVEN_GPG_PASSPHRASE` throughout the release
  tooling; the `GPG_PASSWORD` variable previously understood by the Makefile,
  `sign-file` and the sbt build is no longer consulted.
* Release artifacts no longer ship `.md5` checksums, which the ASF has
  deprecated for release distribution. `.asc` signatures and `.sha512`
  checksums are unchanged.
* The assembly jar and its Maven artifactId now carry the Scala binary
  version, matching the Spark/Hadoop/Flink convention, as Toree is now
  built for both Scala 2.12 and 2.13:
  - Assembly jar: `toree-assembly-<VERSION>.jar` → `toree-assembly_<SCALA_VERSION>-<VERSION>.jar`
  - Maven artifactId: `toree-assembly` → `toree-assembly_<SCALA_VERSION>`

## 0.5.0-incubating (2022.04)

* Update to Apache Spark 3.0.3
* Support Toree with Java SDK 11
* Support for Scala 2.12
* Fix exception propagation when using Scala 2.12
* Spark init configurations (jars to driver and executors)
* Fixed error handling on recent versions of Jupyter Notebook
* Remove obsolete Vagrant support


## 0.4.0-incubating (2020.07)

* Properly reply errors to iopub.error
* Update dependency versions to match Spark 2.3.x
* Various small bugfixes
* Various small build updates/cleanup

## 0.3.0-incubating (2018.11)

* Fix JupyterLab support after the introduction of new cell metadata information
* Support for high-order functions
* Fix %Showtypes and %Truncate magics
* Added %ShowOutput magic to disable console output
* Added support for custom resolvers for %AddDeps magic
* Added support for predefined variables in SQL Statements
* Removed support for PySpark and Spark R in Toree (use specific kernels)

## 0.2.0-incubating (2018.08)

* Support Apache Spark 2.x codebase including Spark 2.2.2
* Enable Toree to run in Yarn cluster mode
* Create spark context lazily to avoid long startup times for the kernel
* Properly cleanup of temporary files/directories upon kernel shutdown
* %AddJAR now supports HDFS file format
* %AddDEP now defaults to default configuration
* Cell Interrupt now cancel running Spark jobs and works in background processes
* Interpreters now have the ability to send results other than text/plain


## 0.1.0-incubating (2017.03)

This is the first release of Toree since it joined Apache as an incubator project on December 2nd, 2015.

As part of moving to Apache, the original codebase from [SparkKernel](https://github.com/ibm-et/spark-kernel) has
been renamed, repackaged and improved in a variety of areas. It is also important to note that the version has been
reset back to `0.1.0` in favor or the version scheme used in the old project.

* Support for installation as a Jupyter kernel using pip
* New plugin framework for extending Toree. Currently only used for Magics.
* Support for sharing Spark context across different language interpreters.
* Improved AddDeps magic by using Coursier
* Kernel api to send HTML and Javascript content to the client
* Binder support for easy trial on Jupyter Notebook
* Demonstration of building an interactive streaming dashboard
