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

import java.io.File

import org.scalatest.OneInstancePerTest
import org.scalatest.funspec.AnyFunSpec
import org.scalatest.matchers.should.Matchers
import test.utils.TestClassInfo


class PluginSearcherSpec extends AnyFunSpec with Matchers
  with OneInstancePerTest
{
  private val pluginSearcher = new PluginSearcher {
    override protected def loadClasses(paths: Seq[File]): Seq[ClassInfo] =
      classInfos
  }

  private val pluginClassInfo = TestClassInfo(
    name = classOf[Plugin].getName,
    isConcrete = false
  )
  private val directPluginClassInfo = TestClassInfo(
    name = "direct.plugin",
    superClassName = pluginClassInfo.name
  )
  private val directAsInterfacePluginClassInfo = TestClassInfo(
    name = "direct.interface.plugin",
    interfaces = List(pluginClassInfo.name)
  )
  private val indirectPluginClassInfo = TestClassInfo(
    name = "indirect.plugin",
    superClassName = directPluginClassInfo.name
  )
  private val indirectAsInterfacePluginClassInfo = TestClassInfo(
    name = "indirect.interface.plugin",
    interfaces = List(directAsInterfacePluginClassInfo.name)
  )
  private val traitPluginClassInfo = TestClassInfo(
    name = "trait.plugin",
    isConcrete = false
  )
  private val abstractClassPluginClassInfo = TestClassInfo(
    name = "abstract.plugin",
    isConcrete = false
  )
  private val classInfos = Seq(
    pluginClassInfo,
    directPluginClassInfo, directAsInterfacePluginClassInfo,
    indirectPluginClassInfo, indirectAsInterfacePluginClassInfo,
    traitPluginClassInfo, abstractClassPluginClassInfo
  )

  describe("PluginSearcher") {
    describe("#internal") {
      it("should find any plugins directly extending the Plugin class") {
        val expected = directPluginClassInfo.name

        val actual = pluginSearcher.internal.map(_.name)

        actual should contain (expected)
      }

      it("should find any plugins directly extending the Plugin trait") {
        val expected = directAsInterfacePluginClassInfo.name

        val actual = pluginSearcher.internal.map(_.name)

        actual should contain (expected)
      }

      it("should find any plugins indirectly extending the Plugin class") {
        val expected = indirectPluginClassInfo.name

        val actual = pluginSearcher.internal.map(_.name)

        actual should contain (expected)
      }

      it("should find any plugins indirectly extending the Plugin trait") {
        val expected = indirectAsInterfacePluginClassInfo.name

        val actual = pluginSearcher.internal.map(_.name)

        actual should contain (expected)
      }

      it("should not include any traits or abstract classes") {
        val expected = Seq(
          abstractClassPluginClassInfo.name,
          traitPluginClassInfo.name
        )

        val actual = pluginSearcher.internal.map(_.name)

        actual should not contain atLeastOneOf (expected.head, expected.tail)
      }
    }

    describe("#search") {
      it("should find any plugins directly extending the Plugin class") {
        val expected = directPluginClassInfo.name

        val actual = pluginSearcher.search().map(_.name).toSeq

        actual should contain (expected)
      }

      it("should find any plugins directly extending the Plugin trait") {
        val expected = directAsInterfacePluginClassInfo.name

        val actual = pluginSearcher.search().map(_.name).toSeq

        actual should contain (expected)
      }

      it("should find any plugins indirectly extending the Plugin class") {
        val expected = indirectPluginClassInfo.name

        val actual = pluginSearcher.search().map(_.name).toSeq

        actual should contain (expected)
      }

      it("should find any plugins indirectly extending the Plugin trait") {
        val expected = indirectAsInterfacePluginClassInfo.name

        val actual = pluginSearcher.search().map(_.name).toSeq

        actual should contain (expected)
      }

      it("should not include any traits or abstract classes") {
        val expected = Seq(
          abstractClassPluginClassInfo.name,
          traitPluginClassInfo.name
        )

        val actual = pluginSearcher.search().map(_.name).toSeq

        actual should not contain atLeastOneOf (expected.head, expected.tail)
      }
    }
  }
}
