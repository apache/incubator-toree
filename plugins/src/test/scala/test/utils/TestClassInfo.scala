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
package test.utils

import java.io.File

import org.apache.toree.plugins.ClassInfo

/** Builds class information for tests, defaulting every unspecified field. */
object TestClassInfo {
  def apply(
    name: String = "",
    superClassName: String = "",
    interfaces: Seq[String] = Nil,
    isConcrete: Boolean = true,
    location: File = null
  ): ClassInfo = ClassInfo(name, superClassName, interfaces, isConcrete, location)
}
