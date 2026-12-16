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
package org.apache.toree.kernel.interpreter.scala

import scala.tools.nsc.{Global, Settings}
import scala.tools.nsc.reporters.StoreReporter
// Renamed because `import global._` below also brings a `Try` into scope.
import scala.util.{Try => SafeTry}

/**
 * Splits top-level class (and companion object) definitions out of a cell so
 * they can be compiled in their own REPL line.
 *
 * When a Spark executor deserializes or decodes an instance of a REPL-defined
 * class (e.g. a case class in a Dataset), it instantiates the enclosing REPL
 * wrapper, which runs every top-level statement in that line. If the same cell
 * also touches `spark` or `sc`, executor-side instantiation fails. Putting the
 * class definitions in a line by themselves avoids running the rest of the cell
 * on executors.
 *
 * The cell is left alone whenever moving the classes could change what it
 * means or stop it compiling:
 *  - the classes refer to a name the rest of the cell defines;
 *  - a class has the same name as something the rest of the cell defines;
 *  - the rest of the cell defines an implicit, or imports anything from its
 *    own values, either of which the classes could use without naming it;
 *  - an import comes after a statement that stays, since moving it would put
 *    it in scope before that statement;
 *  - a class is followed on its line by anything but a `;`, or a second `;`
 *    comes before the next statement, since only a single plain separator
 *    can be removed safely with it;
 *  - a class is sealed, since its subclasses must be compiled with it;
 *  - a class is private or protected, since other REPL lines cannot see it.
 * These checks only look at the cell's own names, so they also refuse some
 * cells that would be safe to split, for example a class field named like a
 * value in the cell.
 *
 * Two differences remain. If the rest of the cell fails to compile, the
 * classes have already been defined and stay defined. And if the rest of the
 * cell defines a name that hides an implicit from an earlier cell, the
 * classes still see the earlier implicit; spotting that would need the
 * interpreter's own scope.
 */
class CellSplitter {
  // Separate parse-only compiler with -Yrangepos so we get start/end offsets
  // for each top-level statement (the main IMain doesn't enable range positions).
  private val global: Global = {
    val settings = new Settings()
    settings.Yrangepos.value = true
    settings.usejavacp.value = true
    new Global(settings, new StoreReporter(settings))
  }

  import global._

  // Global's parser requires an initialized Run. Creating it here makes a
  // broken compiler setup fail when the splitter is built, not on every cell.
  private val run = new Run

  /**
   * Splits `code` into extracted class definitions and the remaining cell body,
   * or `None` if the cell shouldn't be split.
   */
  def split(code: String): Option[CellSplitter.Parts] = synchronized {
    SafeTry(parse(code)).toOption.flatten.flatMap(stats => plan(code, stats))
  }

  private def parse(code: String): Option[List[Tree]] = {
    reporter.reset()
    val stats = newUnitParser(newCompilationUnit(code)).parseStats()
    if (reporter.hasErrors) None else Some(stats)
  }

  private def plan(code: String, stats: List[Tree]): Option[CellSplitter.Parts] = {
    val classNames = stats.collect { case c: ClassDef => c.name.toTermName.toString }.toSet
    val (classes, others) = stats.partition {
      case _: ClassDef => true
      case m: ModuleDef => classNames(m.name.toString) // a companion stays with its class
      case _ => false
    }
    val statements = others.filterNot(_.isInstanceOf[Import])
    val moved = classes.collect { case d: MemberDef => d }

    val cellNames = others.collect { case d: MemberDef => d.name.toString }.toSet
    val imports = others.collect { case i: Import => i }
    val importsFromCell = imports.exists(i => cellNames(rootName(i.expr)))
    // Lazy because they read source offsets, which the range check below
    // must confirm first.
    lazy val importAfterStatement =
      imports.exists(i => statements.exists(s => startOf(code, s) < startOf(code, i)))

    // Where each moved class ends, including a `;` that separates it from code
    // on the same line, or None if anything else follows it on that line.
    // The REPL rejects code that starts with `;`, so any further `;` before the
    // next statement also gives None, even across lines or inside a comment.
    def removalEnd(t: Tree): Option[Int] = {
      def nextChar(from: Int) = code.indexWhere(c => c != ' ' && c != '\t', from)
      def isAt(i: Int, c: Char) = i >= 0 && code.charAt(i) == c
      val nextStatement = stats.map(startOf(code, _)).filter(_ >= t.pos.end).sorted.headOption
        .getOrElse(code.length)
      val next = nextChar(t.pos.end)
      val end =
        if (next < 0 || isAt(next, '\n') || isAt(next, '\r')) Some(t.pos.end)
        else if (isAt(next, ';')) Some(next + 1)
        else None
      end.filterNot(e => code.substring(e, nextStatement).contains(';'))
    }
    lazy val removalEnds = classes.map(t => t -> removalEnd(t)).toMap

    val referenced = classes.flatMap(_.collect { case Ident(name) => name.toString }).toSet

    if (classes.isEmpty || statements.isEmpty) None
    else if (!stats.forall(_.pos.isRange)) None
    else if ((referenced intersect cellNames).nonEmpty) None
    else if (moved.exists(d => cellNames(d.name.toString))) None
    else if (others.exists { case d: MemberDef => d.mods.isImplicit; case _ => false }) None
    else if (importsFromCell) None
    else if (importAfterStatement) None
    else if (removalEnds.values.exists(_.isEmpty)) None
    else if (moved.exists(_.mods.isSealed)) None
    else if (moved.exists(d => d.mods.isPrivate || d.mods.isProtected || d.mods.hasAccessBoundary)) None
    else {
      def start(t: Tree): Int = startOf(code, t)

      val definitions = (imports ++ classes)
        .sortBy(start)
        .map(t => code.substring(start(t), t.pos.end))
        .mkString("\n")

      // Preserve newlines where classes were stripped so compiler error line
      // numbers still line up with the original cell. A `;` that ended the
      // class goes too: the REPL rejects a line that starts with one.
      val rest = classes.sortBy(start).foldRight(code) { (t, text) =>
        val end = removalEnds(t).get
        val removed = text.substring(start(t), end)
        text.substring(0, start(t)) + removed.filter(_ == '\n') + text.substring(end)
      }

      Some(CellSplitter.Parts(definitions, rest))
    }
  }

  // scalac's range for a MemberDef excludes its annotations, and each
  // annotation's range starts after '@'.
  private def startOf(code: String, tree: Tree): Int = tree match {
    case d: MemberDef =>
      val annotationStarts = d.mods.annotations.filter(_.pos.isRange).map { a =>
        val at = code.lastIndexWhere(c => !c.isWhitespace, a.pos.start - 1)
        if (at >= 0 && code.charAt(at) == '@') at else a.pos.start
      }
      (d.pos.start :: annotationStarts).min
    case _ => tree.pos.start
  }

  private def rootName(tree: Tree): String = tree match {
    case Select(qualifier, _) => rootName(qualifier)
    case Ident(name) => name.toString
    case _ => ""
  }
}

object CellSplitter {
  /**
   * @param definitions The cell's class definitions and the imports they may need
   * @param rest The cell without those class definitions
   */
  case class Parts(definitions: String, rest: String)
}
