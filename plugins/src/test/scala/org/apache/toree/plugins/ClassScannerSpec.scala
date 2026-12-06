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
package org.apache.toree.plugins

import java.io.{File, FileOutputStream}
import java.nio.file.{Files, Path}
import java.util.jar.{Attributes, JarEntry, JarOutputStream, Manifest}

import org.scalatest.BeforeAndAfterEach
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import test.utils.{NotAPlugin, TestPlugin}

class ClassScannerSpec extends AnyFunSpec with Matchers with BeforeAndAfterEach {
  private var tempDir: Path = _

  override def beforeEach(): Unit = tempDir = Files.createTempDirectory("class-scanner")

  override def afterEach(): Unit = {
    val paths = Files.walk(tempDir)
    try paths.sorted(java.util.Comparator.reverseOrder()).forEach(p => Files.delete(p))
    finally paths.close()
  }

  private def classBytes(klass: Class[_]): (String, Array[Byte]) = {
    val entryName = klass.getName.replace('.', '/') + ".class"
    val in = klass.getClassLoader.getResourceAsStream(entryName)
    val out = new java.io.ByteArrayOutputStream()
    try {
      val buffer = new Array[Byte](8192)
      Iterator.continually(in.read(buffer)).takeWhile(_ != -1).foreach(out.write(buffer, 0, _))
      entryName -> out.toByteArray
    } finally in.close()
  }

  private def writeJar(
    name: String,
    classes: Seq[Class[_]],
    classPath: Option[String] = None
  ): File = {
    val manifest = new Manifest()
    manifest.getMainAttributes.put(Attributes.Name.MANIFEST_VERSION, "1.0")
    classPath.foreach(manifest.getMainAttributes.put(Attributes.Name.CLASS_PATH, _))
    val file = tempDir.resolve(name).toFile
    val out = new JarOutputStream(new FileOutputStream(file), manifest)
    try classes.map(classBytes).foreach { case (entryName, bytes) =>
      out.putNextEntry(new JarEntry(entryName))
      out.write(bytes)
      out.closeEntry()
    } finally out.close()
    file
  }

  private def writeDirectory(name: String, classes: Seq[Class[_]]): File = {
    val dir = tempDir.resolve(name)
    classes.map(classBytes).foreach { case (entryName, bytes) =>
      val target = dir.resolve(entryName)
      Files.createDirectories(target.getParent)
      Files.write(target, bytes)
    }
    dir.toFile
  }

  describe("ClassScanner") {
    describe("#scan") {
      // Java 9+ blocks reflective access to JarFile's entry class; scanning a
      // jar is the path that failed on Java 17 with the old scanner.
      it("should read class structure from a jar") {
        val jar = writeJar("plugins.jar", Seq(classOf[TestPlugin], classOf[Plugin]))

        val classes = ClassScanner.scan(Seq(jar)).map(c => c.name -> c).toMap

        classes.keySet should be (Set(classOf[TestPlugin].getName, classOf[Plugin].getName))
        val testPlugin = classes(classOf[TestPlugin].getName)
        testPlugin.superClassName should be ("java.lang.Object")
        testPlugin.interfaces should contain (classOf[Plugin].getName)
        testPlugin.isConcrete should be (true)
        testPlugin.location should be (jar)
        classes(classOf[Plugin].getName).isConcrete should be (false)
      }

      it("should read class structure from a directory") {
        val dir = writeDirectory("classes", Seq(classOf[TestPlugin], classOf[NotAPlugin]))

        val classes = ClassScanner.scan(Seq(dir)).map(c => c.name -> c).toMap

        classes.keySet should be (Set(classOf[TestPlugin].getName, classOf[NotAPlugin].getName))
        classes(classOf[TestPlugin].getName).interfaces should contain (classOf[Plugin].getName)
        classes(classOf[NotAPlugin].getName).interfaces should be (empty)
        classes(classOf[NotAPlugin].getName).location should be (dir)
      }

      it("should mark abstract classes as not concrete") {
        val dir = writeDirectory("classes", Seq(classOf[AbstractScannedClass]))

        val classes = ClassScanner.scan(Seq(dir))

        classes.map(_.isConcrete) should be (Seq(false))
      }

      it("should follow a jar manifest Class-Path relative to the jar") {
        writeJar("dependency.jar", Seq(classOf[NotAPlugin]))
        val jar = writeJar("main.jar", Seq(classOf[TestPlugin]), Some("dependency.jar"))

        val names = ClassScanner.scan(Seq(jar)).map(_.name)

        names should contain theSameElementsAs Seq(
          classOf[TestPlugin].getName, classOf[NotAPlugin].getName
        )
      }

      it("should scan a jar only once when manifests reference each other") {
        writeJar("a.jar", Seq(classOf[TestPlugin]), Some("b.jar"))
        val b = writeJar("b.jar", Seq(classOf[NotAPlugin]), Some("a.jar"))

        val names = ClassScanner.scan(Seq(b)).map(_.name)

        names should contain theSameElementsAs Seq(
          classOf[NotAPlugin].getName, classOf[TestPlugin].getName
        )
      }

      it("should skip paths that do not exist") {
        val jar = writeJar("plugins.jar", Seq(classOf[TestPlugin]))
        val missing = tempDir.resolve("missing.jar").toFile

        val names = ClassScanner.scan(Seq(missing, jar)).map(_.name)

        names should be (Seq(classOf[TestPlugin].getName))
      }
    }
  }
}

abstract class AbstractScannedClass
