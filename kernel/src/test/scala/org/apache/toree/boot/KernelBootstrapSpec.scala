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

package org.apache.toree.boot

import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers

class KernelBootstrapSpec extends AnyFunSpec with Matchers {
  describe("KernelBootstrap") {
    describe("#sparkLineMismatch") {
      it("should accept another patch release of the same Spark line") {
        KernelBootstrap.sparkLineMismatch("4.3.0", "4.3.1") should be (None)
        KernelBootstrap.sparkLineMismatch("3.5.10", "3.5.2") should be (None)
      }

      it("should accept a vendor build of the same Spark line") {
        KernelBootstrap.sparkLineMismatch("3.5.10", "3.5.2-amzn-0") should be (None)
      }

      it("should warn about a different Spark release line") {
        val warning = KernelBootstrap.sparkLineMismatch("4.3.0", "4.0.5")
        warning.get should include ("built for Apache Spark 4.3")
        warning.get should include ("runs on Spark 4.0.5")
        KernelBootstrap.sparkLineMismatch("3.5.10", "4.0.0") should not be (None)
      }
    }

    describe("#scalaMismatch") {
      it("should accept the Scala release the kernel was built with") {
        KernelBootstrap.scalaMismatch("2.13.18", "2.13.18") should be (None)
      }

      it("should warn about another Scala release, even a patch release") {
        KernelBootstrap.scalaMismatch("2.13.16", "2.13.18").get should include (
          "built with Scala 2.13.16 but the Spark distribution provides Scala 2.13.18")
        KernelBootstrap.scalaMismatch("2.12.18", "2.13.8") should not be (None)
      }
    }
  }
}
