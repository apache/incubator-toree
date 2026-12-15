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

import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers

class CellSplitterSpec extends AnyFunSpec with Matchers {
  private val splitter = new CellSplitter

  describe("CellSplitter") {
    describe("#split") {
      it("should move a case class out of a cell that also uses spark") {
        val code =
          """case class Sale(region: String, qty: Int)
            |val sales = spark.createDataset(Seq(Sale("north", 1)))
            |sales.count()""".stripMargin

        val parts = splitter.split(code).get

        parts.definitions should be ("case class Sale(region: String, qty: Int)")
        parts.rest should be (
          """
            |val sales = spark.createDataset(Seq(Sale("north", 1)))
            |sales.count()""".stripMargin)
      }

      it("should keep the line numbers of the remaining code") {
        val code =
          """val n = 1
            |case class Pair(
            |  a: Int,
            |  b: Int)
            |val bad: String = n""".stripMargin

        val parts = splitter.split(code).get

        parts.rest.split("\n", -1).length should be (code.split("\n", -1).length)
        parts.rest.split("\n", -1)(4) should be ("val bad: String = n")
      }

      it("should move a companion object together with its class") {
        val code =
          """case class Sale(qty: Int)
            |object Sale { def zero = Sale(0) }
            |val total = 1""".stripMargin

        splitter.split(code).get.definitions should be (
          "case class Sale(qty: Int)\nobject Sale { def zero = Sale(0) }")
      }

      it("should leave an object without a class in the rest of the cell") {
        val code =
          """case class Sale(qty: Int)
            |object Helpers { def one = 1 }
            |val total = 1""".stripMargin

        val parts = splitter.split(code).get

        parts.definitions should be ("case class Sale(qty: Int)")
        parts.rest should include ("object Helpers")
      }

      it("should include a class's annotations and modifiers") {
        val code =
          """@SerialVersionUID(1L) final case class Sale(qty: Int)
            |val total = 1""".stripMargin

        splitter.split(code).get.definitions should be (
          "@SerialVersionUID(1L) final case class Sale(qty: Int)")
      }

      it("should give the classes the cell's imports") {
        val code =
          """import java.time.LocalDate
            |case class Event(day: LocalDate)
            |val events = Seq(Event(LocalDate.now))""".stripMargin

        val parts = splitter.split(code).get

        parts.definitions should be (
          "import java.time.LocalDate\ncase class Event(day: LocalDate)")
        parts.rest should include ("import java.time.LocalDate")
      }

      it("should not split when the cell imports anything from its own values") {
        // Rev.ord is an implicit the class would use without naming it
        val namedImplicit =
          """object Rev { implicit val ord: Ordering[Int] = Ordering.Int.reverse }
            |import Rev.ord
            |case class Box(xs: List[Int]) { def ordered = xs.sorted }
            |Box(List(1, 3, 2)).ordered""".stripMargin
        val renamed =
          """object Rev { implicit val ord: Ordering[Int] = Ordering.Int.reverse }
            |import Rev.{ord => o}
            |case class Box(xs: List[Int]) { def ordered = xs.sorted }
            |Box(List(1, 3, 2)).ordered""".stripMargin
        val plain =
          """val ses = spark
            |import ses.sparkContext
            |case class Event(n: Int)
            |val events = sparkContext.parallelize(Seq(Event(1)))""".stripMargin

        splitter.split(namedImplicit) should be (None)
        splitter.split(renamed) should be (None)
        splitter.split(plain) should be (None)
      }

      it("should not split when a class shares a name with the rest of the cell") {
        // As one line this is a duplicate definition; split, it would compile
        splitter.split("class Row(n: Int)\ntype Row = Int\nval r: Row = 1") should be (None)
      }

      it("should see names bound by a pattern in the rest of the cell") {
        val code =
          """val (limit, other) = (5, 6)
            |case class Capped(n: Int = limit)
            |val c = Capped()""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when an import comes after a statement that stays") {
        // Moving the import ahead would make List mean ListBuffer for xs
        val code =
          """val xs: scala.collection.immutable.List[Int] = List(1)
            |import scala.collection.mutable.{ListBuffer => List}
            |case class Row(n: Int)
            |xs""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when something other than a semicolon follows a class on its line") {
        splitter.split("case class C(x: Int) /* row */; C(1).x") should be (None)
        splitter.split("case class C(x: Int) // row\nC(1).x") should be (None)
        splitter.split("case class C(x: Int);; C(1).x") should be (None)
      }

      it("should not split when another semicolon comes before the next statement") {
        splitter.split("case class C(x: Int); /* row */; C(1).x") should be (None)
        splitter.split("case class C(x: Int);\n;\nC(1).x") should be (None)
        splitter.split("case class C(x: Int)\n;\nC(1).x") should be (None)
      }

      it("should split a cell written on one line") {
        val parts = splitter.split("case class C(x: Int); C(1).x").get

        parts.definitions should be ("case class C(x: Int)")
        parts.rest should be (" C(1).x")
      }

      it("should not split when a class uses a value the cell defines") {
        val code =
          """val defaultQty = 5
            |case class Sale(qty: Int = defaultQty)""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when a class uses a type the cell defines") {
        val code =
          """type Qty = Int
            |case class Sale(qty: Qty)
            |val one = Sale(1)""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when a class uses a name imported from a cell value") {
        val code =
          """val limits = new { val Max = 3 }
            |import limits.Max
            |case class Sale(qty: Int) { def capped = math.min(qty, Max) }""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when the rest of the cell defines an implicit") {
        // Box.ordered would pick up the reverse ordering without naming it
        val code =
          """implicit val order: Ordering[Int] = Ordering.Int.reverse
            |case class Box(xs: List[Int]) { def ordered = xs.sorted }
            |Box(List(1, 3, 2)).ordered""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split when the cell has a wildcard import from its own value") {
        val code =
          """object Config { val x = 2 }
            |import Config._
            |case class Item(v: Int = x)
            |val item = Item()""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should follow imports of names imported from a cell value") {
        val code =
          """object A { object B { val k = 1 } }
            |import A.B
            |import B.k
            |case class C(n: Int = k)
            |val c = C()""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split a sealed hierarchy") {
        val code =
          """sealed trait Color
            |case object Red extends Color
            |val c: Color = Red""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split private or protected classes") {
        splitter.split("private class Helper(val x: Int)\nval h = new Helper(1)") should be (None)
        splitter.split("protected case class Hidden(n: Int)\nval h = Hidden(1)") should be (None)
        splitter.split("private[this] class Scoped(n: Int)\nval s = new Scoped(1)") should be (None)
      }

      it("should not split a cell that only defines classes") {
        val code =
          """import java.time.LocalDate
            |case class Event(day: LocalDate)
            |object Event""".stripMargin

        splitter.split(code) should be (None)
      }

      it("should not split a cell without classes") {
        splitter.split("val x = 1\nx + 1") should be (None)
      }

      it("should not split code that does not parse") {
        splitter.split("case class Sale(qty: Int)\nval x = (") should be (None)
      }
    }
  }
}
