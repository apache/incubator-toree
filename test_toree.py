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

import os
import sys
import textwrap
import unittest

import jupyter_kernel_test


class ToreeScalaKernelTests(jupyter_kernel_test.KernelTests):
    # Required --------------------------------------

    # The name identifying an installed kernel to run the tests against
    kernel_name = "apache_toree_scala"

    # language_info.name in a kernel_info_reply should match this
    language_name = "scala"

    # Optional --------------------------------------

    # Code in the kernel's language to write "hello, world" to stdout
    code_hello_world = "println(\"hello, world\")"

    code_stderr = "System.err.println(\"oops\")"

    code_generate_error = "throw new RuntimeException(\"boom\")"

    code_execute_result = [
        {'code': '6*7', 'result': '42'},
    ]

    code_display_data = [
        {'code': 'kernel.display.html("<b>hi</b>")', 'mime': 'text/html'},
    ]

    code_clear_output = "kernel.display.clear()"

    # Toree does not implement inspect_request, history_request, or pager payloads.
    # Disable these inherited tests instead of letting jupyter_kernel_test skip them.
    test_inspect = None
    test_history = None
    test_pager = None

    test_statements_execute_result = [
        # Uses the SQL implicits Toree defines at startup. Every sample and test
        # runs on one kernel, so keep this ahead of any sample, and any test that
        # sorts before test_execute_result, that imports spark.implicits._, which
        # would supply toDS itself.
        {'code': 'Seq(1, 2, 3).toDS().count()', 'result': '3'},
        {'code': '6*7', 'result': '42'},
        {'code': 'sc.parallelize(List(1, 2, 3, 4)).map(_*2).reduce(_+_)', 'result': '20'},
        {
            'code': textwrap.dedent("""\
                case class Foo(bar: Int)
                val ses = spark
                import ses.implicits._
                import org.apache.spark.sql.functions._
                val ds = spark.createDataset(Seq(Foo(1), Foo(2)))
                ds.agg(sum($"bar")).collect.head(0)"""), 
            'result': '3'
        },
        # showtypes controls info displayed to stdout, return values are
        # handled by Jupyter displayers.
        {'code': '%showtypes on\n1', 'result': 'Int = 1\n'},
        {'code': '%showtypes off\n1', 'result': '1'}
    ]

    # Multi-line blocks need a trailing blank line to be considered complete (matching IPython).
    complete_code_samples = [
        "6 * 7",
        "case class Foo(bar: Int)",
        "def f(x: Int) = {\n    x + 8\n}\n",
    ]

    incomplete_code_samples = [
         "case class Foo(bar: ",
         "List(1, 2",
         "def f(x: Int) = {\n    x + 8\n}",
    ]

    invalid_code_samples = [
         "case class Foo(bar)",
         "* 6",
    ]

    test_statements_stdout = [
        # make system-test builds this jar and serves it on port 8000
        {'code': '%AddJar http://localhost:8000/TestJar.jar'},
        {'code': 'import org.apache.toree.systemtest.TestClass\nprintln(new TestClass().sayHello("Person"))', 'result': 'Hello, Person\n'}
    ]

    completion_samples = [
        # completion for some scala code
        {
            'text': 'object O { def x_y_z = 1 }; import O._; x_y',
            'matches': {'x_y_z'},
        },
        # completion for bound variable
        {
            'text': 'spar',
            'matches': {'spark'}
        },
    ]

    def test_scala_stdout(self):
        '''Asserts test_statements execute correctly meaning the last message is the expected result'''
        for sample in self.test_statements_stdout:
            with self.subTest(code=sample['code']):
                self.flush_channels()
                reply, output_msgs = self.execute_helper(sample['code'])

                self.assertEqual(reply['content']['status'], 'ok')

                if 'result' in sample:
                    self.assertGreaterEqual(len(output_msgs), 1)
                    self.assertEqual(output_msgs[-1]['msg_type'], 'stream')
                    self.assertEqual(output_msgs[-1]['content']['name'], 'stdout')
                    self.assertIn(sample['result'], output_msgs[-1]['content']['text'])

    def test_scala_execute_result(self):
        '''Asserts test_statements execute correctly meaning the last message is the expected result'''
        for sample in self.test_statements_execute_result:
            with self.subTest(code=sample['code']):
                self.flush_channels()

                reply, output_msgs = self.execute_helper(sample['code'])
                self.assertEqual(reply['content']['status'], 'ok')
                #Use last message as code may be multiple lines/stream
                self.assertIn('text/plain', output_msgs[-1]['content']['data'])
                self.assertEqual(output_msgs[-1]['content']['data']['text/plain'], sample['result'])

    def test_cell_after_error_reports_only_its_own_output(self):
        '''Asserts a failed cell does not leak output into the next cell'''
        self.flush_channels()
        reply, _ = self.execute_helper('throw new RuntimeException("boom")')
        self.assertEqual(reply['content']['status'], 'error')

        reply, output_msgs = self.execute_helper('6*7')
        self.assertEqual(reply['content']['status'], 'ok')
        self.assertEqual([m['msg_type'] for m in output_msgs], ['execute_result'])
        self.assertEqual(output_msgs[0]['content']['data']['text/plain'], '42')

    def test_runs_on_a_standalone_cluster(self):
        '''Asserts the kernel connects to the standalone cluster so Spark jobs run on separate executor JVMs'''
        self.flush_channels()
        reply, output_msgs = self.execute_helper('sc.master')
        self.assertEqual(reply['content']['status'], 'ok')
        results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
        self.assertEqual(results[-1]['content']['data']['text/plain'], 'spark://localhost:7077')

    def test_runs_on_the_expected_java(self):
        '''Asserts the kernel JVM is the Java version make system-test built the image for'''
        self.assertIn('EXPECTED_JAVA_VERSION', os.environ,
                      'run through make system-test, which sets EXPECTED_JAVA_VERSION')
        expected = os.environ['EXPECTED_JAVA_VERSION']
        # Java 8 reports its specification version as 1.8
        expected = '1.8' if expected == '8' else expected
        self.flush_channels()
        reply, output_msgs = self.execute_helper('System.getProperty("java.specification.version")')
        self.assertEqual(reply['content']['status'], 'ok')
        results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
        self.assertEqual(results[-1]['content']['data']['text/plain'], expected)

    def test_runs_the_requested_spark_and_scala(self):
        '''Asserts the image runs the Spark and Scala versions make system-test was
        asked for, and that the installed Toree was built for them'''
        expected = {name: os.environ.get(f'EXPECTED_{name}')
                    for name in ('SPARK_VERSION', 'SCALA_VERSION')}
        missing = [name for name, value in expected.items() if not value]
        self.assertEqual(missing, [], 'make system-test sets EXPECTED_SPARK_VERSION and EXPECTED_SCALA_VERSION')

        self.flush_channels()
        # The first two come from the Spark distribution in the image, the last
        # two from the Toree build that is installed.
        reply, output_msgs = self.execute_helper(
            's"${spark.version} ${scala.util.Properties.versionNumberString} '
            '${org.apache.toree.kernel.BuildInfo.sparkVersion} '
            '${org.apache.toree.kernel.BuildInfo.scalaVersion}"')
        self.assertEqual(reply['content']['status'], 'ok', output_msgs)
        results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
        spark, scala, built_spark, built_scala = \
            results[-1]['content']['data']['text/plain'].split()
        self.assertEqual(spark, expected['SPARK_VERSION'])
        self.assertTrue(scala.startswith(expected['SCALA_VERSION'] + '.'), scala)
        self.assertEqual(built_spark, expected['SPARK_VERSION'])
        # The interpreter runs on the distribution's Scala compiler, so the
        # Toree build must use exactly the same Scala release.
        self.assertEqual(built_scala, scala)

    def test_case_class_dataset_in_one_cell(self):
        '''Asserts a case class can be defined and used in a Dataset in the same cell
        without executors re-running the cell's Spark code when loading the class'''
        self.flush_channels()
        code = textwrap.dedent("""\
            case class Point(x: Int, y: Int)
            val points = spark.createDataset((1 to 100).map(i => Point(i, i * 2)))
            points.map(p => p.x + p.y).reduce(_ + _)""")
        reply, output_msgs = self.execute_helper(code)
        self.assertEqual(reply['content']['status'], 'ok', output_msgs)
        results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
        self.assertEqual(results[-1]['content']['data']['text/plain'], '15150')

    # Cells whose classes the kernel must not move into a REPL line of their own,
    # because that would change the result or stop the cell compiling.
    test_statements_unsplit_classes = [
        {
            'code': textwrap.dedent("""\
                implicit val order: Ordering[Int] = Ordering.Int.reverse
                case class Box(xs: List[Int]) { def ordered = xs.sorted }
                Box(List(1, 3, 2)).ordered"""),
            'result': 'List(3, 2, 1)'
        },
        {
            'code': textwrap.dedent("""\
                object Rev { implicit val ord: Ordering[String] = Ordering.String.reverse }
                import Rev.ord
                case class Sorted(xs: List[String]) { def ordered = xs.sorted }
                Sorted(List("a", "c", "b")).ordered"""),
            'result': 'List(c, b, a)'
        },
        {
            'code': 'case class Commented(x: Int) /* note */; Commented(5).x',
            'result': '5'
        },
        {
            'code': textwrap.dedent("""\
                private class Helper(val x: Int)
                new Helper(1).x"""),
            'result': '1'
        },
        {
            'code': textwrap.dedent("""\
                sealed trait Color
                case object Red extends Color
                case object Blue extends Color
                val c: Color = Blue
                c"""),
            'result': 'Blue'
        },
    ]

    def test_one_line_cell_with_a_class(self):
        '''Asserts a cell split on one line still runs the code after the class'''
        self.flush_channels()
        reply, output_msgs = self.execute_helper('case class OneLine(x: Int); OneLine(7).x')
        self.assertEqual(reply['content']['status'], 'ok', output_msgs)
        results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
        self.assertEqual(results[-1]['content']['data']['text/plain'], '7')

    def test_cells_with_classes_keep_their_meaning(self):
        '''Asserts cells the kernel must not split still behave as one REPL line'''
        for sample in self.test_statements_unsplit_classes:
            with self.subTest(code=sample['code']):
                self.flush_channels()
                reply, output_msgs = self.execute_helper(sample['code'])
                self.assertEqual(reply['content']['status'], 'ok', output_msgs)
                results = [m for m in output_msgs if m['msg_type'] == 'execute_result']
                self.assertEqual(results[-1]['content']['data']['text/plain'], sample['result'])

    def execute_helper(self, code, timeout=60, silent=False, store_history=True):
        '''Overrides the jupyter kernel test execute_helper'''
        self.kc.execute(code=code, silent=silent, store_history=store_history)

        reply = self.kc.get_shell_msg(timeout=timeout)

        output_msgs = []
        while True:
            # Wait as long as for the reply: on a busy machine the kernel can
            # take more than a moment between the reply and the next message.
            msg = self.kc.iopub_channel.get_msg(timeout=timeout)
            if msg['msg_type'] == 'status':
                if msg['content']['execution_state'] == 'busy':
                    continue
                elif msg['content']['execution_state'] == 'idle':
                    break
            elif msg['msg_type'] == 'execute_input':
                self.assertEqual(msg['content']['code'], code)
                continue
            output_msgs.append(msg)

        return reply, output_msgs

if __name__ == '__main__':
    result = unittest.main(exit=False, verbosity=2).result
    if result.skipped:
        print(f"{len(result.skipped)} test(s) skipped; fix or remove them", file=sys.stderr)
        sys.exit(1)
    sys.exit(0 if result.wasSuccessful() else 1)
