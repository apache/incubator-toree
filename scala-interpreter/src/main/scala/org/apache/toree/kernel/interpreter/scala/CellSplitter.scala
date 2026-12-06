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
import scala.util.{Try => SafeTry}

/**
 * Splits a cell's top-level class definitions from the rest of the cell, so
 * the interpreter can compile them as a REPL line of their own.
 *
 * Spark rebuilds an instance of a notebook-defined case class on an executor
 * (for example when it decodes a Dataset) by creating the REPL line object
 * that encloses the class. Creating that object runs every statement of the
 * line. If the same line also used `spark`, that statement fails on the
 * executor, so the job fails. A line holding only class definitions is safe
 * to run anywhere.
 *
 * The split is only offered when it cannot change what the cell means: the
 * classes must not refer to any name the rest of the cell defines.
 */
class CellSplitter {
  // A parse-only compiler. Range positions give each top-level statement's
  // exact extent in the source, which the interpreter's own parser does not.
  private val global: Global = {
    val settings = new Settings()
    settings.Yrangepos.value = true
    settings.usejavacp.value = true
    new Global(settings, new StoreReporter(settings))
  }

  import global._

  // The parser needs a current run.
  private lazy val run = new Run

  /**
   * Returns the cell split into class definitions and the remaining code, or
   * None when the cell should be interpreted as written.
   */
  def split(code: String): Option[CellSplitter.Parts] = synchronized {
    SafeTry(parse(code)).toOption.flatten.flatMap(stats => plan(code, stats))
  }

  private def parse(code: String): Option[List[Tree]] = {
    run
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

    // Names the rest of the cell defines or imports explicitly.
    val cellNames = others.collect { case d: MemberDef => d.name.toString }.toSet
    val (cellImports, safeImports) = others.collect { case i: Import => i }
      .partition(i => cellNames(rootName(i.expr)))
    val namesFromCellImports = cellImports.flatMap(_.selectors.flatMap(s =>
      Seq(s.name, s.rename).filter(n => n != null && n != nme.WILDCARD).map(_.toString)))
    val unavailable = cellNames ++ namesFromCellImports

    val referenced = classes.flatMap(_.collect { case Ident(name) => name.toString }).toSet

    if (classes.isEmpty || statements.isEmpty) None
    else if (!stats.forall(_.pos.isRange)) None
    else if ((referenced intersect unavailable).nonEmpty) None
    else {
      def start(t: Tree): Int = startOf(code, t)

      val definitions = (safeImports ++ classes)
        .sortBy(start)
        .map(t => code.substring(start(t), t.pos.end))
        .mkString("\n")

      // Keep the newlines of each removed class so that line numbers in
      // compiler messages for the rest of the cell still match the cell.
      val rest = classes.sortBy(start).foldRight(code) { (t, text) =>
        val removed = text.substring(start(t), t.pos.end)
        text.substring(0, start(t)) + removed.filter(_ == '\n') + text.substring(t.pos.end)
      }

      Some(CellSplitter.Parts(definitions, rest))
    }
  }

  // A definition's range starts after its annotations, and an annotation's
  // range starts after its '@', so include both.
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
