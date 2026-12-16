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

/** Spark 4 parts of the code Toree runs inside the interpreter. */
private[scala] object SparkSpecific {

  /**
   * Defines the `implicits` object that the interpreter imports at startup to
   * provide Spark SQL encoders and the Seq/RDD-to-Dataset conversions. Spark 4
   * split SQLImplicits: org.apache.spark.sql.SQLImplicits only declares the
   * Dataset conversions, and org.apache.spark.sql.classic.SQLImplicits
   * implements them on a classic SparkSession. Spark 3's SQLContext member no
   * longer exists.
   */
  val sqlImplicitsDefinition: String =
    """object implicits extends org.apache.spark.sql.classic.SQLImplicits with Serializable {
      |  protected override def session: org.apache.spark.sql.classic.SparkSession =
      |    org.apache.spark.sql.classic.SparkSession.builder().getOrCreate()
      |}""".stripMargin
}
