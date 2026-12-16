#!/usr/bin/env bash

#
# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License
#
PROG_HOME="$(cd "`dirname "$0"`"/..; pwd)"

if [ -z "$SPARK_HOME" ]; then
  echo "SPARK_HOME must be set to the location of a Spark distribution!"
  exit 1
fi

echo "Starting Spark Kernel with SPARK_HOME=$SPARK_HOME"

KERNEL_ASSEMBLY=`(cd ${PROG_HOME}/lib; ls -1 toree-assembly_*.jar;)`

# The kernel runs on the Spark distribution's Scala library, so the assembly's
# Scala binary version (its _2.12 or _2.13 suffix) must match it. With a
# mismatch the kernel fails inside Scala before it can log anything useful.
ASSEMBLY_SCALA=`echo "${KERNEL_ASSEMBLY}" | sed -n 's/^toree-assembly_\([0-9]*\.[0-9]*\)-.*/\1/p'`
SPARK_SCALA=`(cd "${SPARK_HOME}/jars" 2>/dev/null && ls -1 scala-library-*.jar 2>/dev/null) | sed -n 's/^scala-library-\([0-9]*\.[0-9]*\)\..*/\1/p' | head -1`
if [ -n "${ASSEMBLY_SCALA}" ] && [ -n "${SPARK_SCALA}" ] && [ "${ASSEMBLY_SCALA}" != "${SPARK_SCALA}" ]; then
  echo "This Toree build is for Scala ${ASSEMBLY_SCALA}, but the Spark distribution at ${SPARK_HOME} uses Scala ${SPARK_SCALA}." >&2
  SPARK_RELEASE=`(cd "${SPARK_HOME}/jars" 2>/dev/null && ls -1 spark-core_*.jar 2>/dev/null) | sed -n 's/^spark-core_[0-9.]*-\(.*\)\.jar$/\1/p' | head -1`
  echo "Use a Toree build for this Spark release (build it with APACHE_SPARK_VERSION=${SPARK_RELEASE:-<your Spark version>} SCALA_VERSION=${SPARK_SCALA})." >&2
  exit 1
fi

# disable randomized hash for string in Python 3.3+
export PYTHONHASHSEED=0
TOREE_ASSEMBLY=${PROG_HOME}/lib/${KERNEL_ASSEMBLY}
# The SPARK_OPTS values during installation are stored in __TOREE_SPARK_OPTS__. This allows values to be specified during
# install, but also during runtime. The runtime options take precedence over the install options.
if [ "${SPARK_OPTS}" = "" ]
then
   SPARK_OPTS=${__TOREE_SPARK_OPTS__}
fi

if [ "${TOREE_OPTS}" = "" ]
then
   TOREE_OPTS=${__TOREE_OPTS__}
fi

eval exec \
     "${SPARK_HOME}/bin/spark-submit" \
     --name "'Apache Toree'" \
     "${SPARK_OPTS}" \
     --class org.apache.toree.Main \
     "${TOREE_ASSEMBLY}" \
     "${TOREE_OPTS}" \
     "$@"
