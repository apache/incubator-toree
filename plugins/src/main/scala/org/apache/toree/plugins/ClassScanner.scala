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

import java.io.{File, FileInputStream, InputStream}
import java.net.URI
import java.nio.file.{Files, Path}
import java.util.Locale
import java.util.jar.{Attributes, JarFile}

import org.objectweb.asm.{ClassReader, Opcodes}
import org.slf4j.LoggerFactory

import scala.collection.JavaConverters._
import scala.collection.mutable
import scala.util.Try
import scala.util.control.NonFatal

/**
 * Class metadata read from bytecode without loading the class.
 *
 * @param name The fully-qualified class name
 * @param superClassName The fully-qualified name of the superclass; empty only
 *                       for java.lang.Object itself, which has none
 * @param interfaces The fully-qualified names of directly implemented interfaces
 * @param isConcrete Whether the class is neither abstract nor an interface
 * @param location The jar or directory the class was found in
 */
case class ClassInfo(
  name: String,
  superClassName: String,
  interfaces: Seq[String],
  isConcrete: Boolean,
  location: File
) {
  def implements(interface: String): Boolean = interfaces.contains(interface)
}

/**
 * Scans jars, zips, and directories for class metadata using ASM.
 */
object ClassScanner {
  private val logger = LoggerFactory.getLogger(this.getClass)

  /**
   * Scans the given jars, zips, and directories for classes, following any
   * manifest Class-Path entries. Unreadable paths and class files are logged
   * and skipped.
   *
   * @param paths The jars, zips, and directories to scan
   * @return Metadata for each class found
   */
  def scan(paths: Seq[File]): Seq[ClassInfo] = {
    val visited = mutable.Set[File]()
    val results = Seq.newBuilder[ClassInfo]

    def visit(path: File): Unit =
      try {
        // Normalized, so manifest entries such as ../lib/a.jar that lead back
        // to a jar already scanned are recognized and cannot recurse forever.
        val file = path.toPath.toAbsolutePath.normalize.toFile
        if (visited.add(file)) {
          val lowerName = file.getName.toLowerCase(Locale.ROOT)
          if (file.isDirectory) {
            results ++= scanDirectory(file)
          } else if (file.isFile && (lowerName.endsWith(".jar") || lowerName.endsWith(".zip"))) {
            val (classes, classPath) = scanJar(file)
            results ++= classes
            classPath.foreach(visit)
          }
        }
      } catch {
        case NonFatal(ex) => logger.error(s"Failed to read classes from $path", ex)
      }

    paths.foreach(visit)
    results.result()
  }

  private def scanJar(file: File): (Seq[ClassInfo], Seq[File]) = {
    val jar = new JarFile(file)
    try {
      // Entries under META-INF/ include multi-release copies of classes
      // (META-INF/versions/N/...), which would shadow the base class the JVM
      // actually loads on older runtimes.
      val classes = jar.entries().asScala
        .filter(e => !e.isDirectory && !e.getName.startsWith("META-INF/") && isClassFile(e.getName))
        .flatMap(e => readSafely(s"$file!${e.getName}") {
          val in = jar.getInputStream(e)
          try read(in, file) finally in.close()
        })
        .toList

      // Class-Path entries are URLs relative to the jar, so my%20dep.jar
      // names "my dep.jar". Entries that are not local files are skipped.
      val classPath = Option(jar.getManifest)
        .flatMap(m => Option(m.getMainAttributes.getValue(Attributes.Name.CLASS_PATH)))
        .toSeq
        .flatMap(_.trim.split("""\s+""").filter(_.nonEmpty))
        .flatMap(entry => Try(file.toURI.resolve(new URI(entry)))
          .filter(_.getScheme == "file")
          .map(new File(_))
          .toOption)

      (classes, classPath)
    } finally {
      jar.close()
    }
  }

  private def scanDirectory(dir: File): Seq[ClassInfo] = {
    val paths = Files.walk(dir.toPath)
    try {
      paths.iterator().asScala
        .filter(p => Files.isRegularFile(p) && isClassFile(p.getFileName.toString))
        .flatMap((p: Path) => readSafely(p.toString) {
          val in = new FileInputStream(p.toFile)
          try read(in, dir) finally in.close()
        })
        .toList
    } finally {
      paths.close()
    }
  }

  // Skip JPMS module descriptors (not loadable classes)
  private def isClassFile(name: String): Boolean =
    name.endsWith(".class") && name != "module-info.class" && !name.endsWith("/module-info.class")

  // One unreadable class file should not cost every other class in its jar.
  private def readSafely(description: String)(body: => ClassInfo): Option[ClassInfo] =
    try Some(body) catch {
      case NonFatal(ex) =>
        logger.warn(s"Skipping unreadable class file $description", ex)
        None
    }

  private def read(in: InputStream, location: File): ClassInfo = {
    val reader = new ClassReader(in)
    val access = reader.getAccess
    ClassInfo(
      name = toClassName(reader.getClassName),
      superClassName = Option(reader.getSuperName).map(toClassName).getOrElse(""),
      interfaces = reader.getInterfaces.toSeq.map(toClassName),
      isConcrete = (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0,
      location = location
    )
  }

  private def toClassName(internalName: String): String = internalName.replace('/', '.')
}
