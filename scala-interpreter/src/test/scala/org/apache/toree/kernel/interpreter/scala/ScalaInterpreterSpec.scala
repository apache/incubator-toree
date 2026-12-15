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

import org.apache.toree.interpreter.{ExecuteAborted, ExecuteError, Results}
import org.apache.toree.kernel.api.{DisplayMethodsLike, KernelLike}
import org.mockito.Mockito.doReturn
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import org.scalatestplus.mockito.MockitoSugar

class ScalaInterpreterSpec
  extends AnyFunSpec with Matchers with MockitoSugar with BeforeAndAfterAll {

  private var interpreter: ScalaInterpreter = _

  override def beforeAll(): Unit = {
    // A mocked kernel cannot be bound under the Kernel type the interpreter
    // declares for it; the implicits under test do not use the kernel.
    interpreter = new ScalaInterpreter {
      override protected def bindKernelVariable(kernel: KernelLike): Unit = {}
    }
    // Successful interpretations publish their output through kernel.display.
    val kernel = mock[KernelLike]
    doReturn(mock[DisplayMethodsLike], Nil: _*).when(kernel).display
    interpreter.init(kernel)
  }

  override def afterAll(): Unit = {
    if (interpreter != null) interpreter.stop()
  }

  describe("ScalaInterpreter") {
    describe("#init") {
      it("should define the Spark SQL implicits for the Spark version in use") {
        // Compiling, not running, this needs an Encoder and the Seq-to-Dataset
        // conversion, which only the interpreter's implicits object provides.
        // No SparkSession is created.
        val (result, output) = interpreter.interpret(
          "def toreeImplicitsCheck = Seq(1, 2, 3).toDS()"
        )

        withClue(output) { result should be (Results.Success) }
      }
    }

    describe("#isComplete") {
      it("should report a finished statement as complete") {
        interpreter.isComplete("6 * 7") should be (("complete", ""))
      }

      it("should report an unclosed statement as incomplete") {
        interpreter.isComplete("case class Foo(bar: ")._1 should be ("incomplete")
      }

      it("should wait for a blank line after a multi-line block") {
        interpreter.isComplete("def f(x: Int) = {\n  x + 8\n}")._1 should be ("incomplete")
        interpreter.isComplete("def f(x: Int) = {\n  x + 8\n}\n") should be (("complete", ""))
      }

      it("should report a syntax error as invalid") {
        interpreter.isComplete("case class Foo(bar)") should be (("invalid", ""))
      }
    }

    describe(".failureDetail") {
      it("should show an error's name and message") {
        ScalaInterpreter.failureDetail(Right(ExecuteError("error", "not found: value x", Nil))) should be (
          "error: not found: value x")
      }

      it("should not fail on an aborted interpretation, which carries no failure") {
        ScalaInterpreter.failureDetail(Right(null)) should be ("The interpretation was aborted.")
      }

      it("should say an interpretation was aborted when it carries ExecuteAborted") {
        ScalaInterpreter.failureDetail(Right(new ExecuteAborted)) should be (
          "The interpretation was aborted.")
      }

      it("should show plain output") {
        ScalaInterpreter.failureDetail(Left(Map("text/plain" -> "something"))) should be ("something")
      }
    }

    describe("#completion") {
      it("should list an overloaded method once") {
        val code = "\"abc\".indexO"
        val (_, candidates) = interpreter.completion(code, code.length)

        candidates.count(_ == "indexOf") should be (1)
        candidates should be (candidates.distinct)
      }
    }
  }
}
