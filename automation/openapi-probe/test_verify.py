from pathlib import Path
from subprocess import CompletedProcess
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import verify


RATE_LIMIT = ("[ERROR] Could not transfer artifact from/to central "
              "(https://repo.maven.apache.org/maven2): HTTP Status: 429\n")
PREFIXES_WARNING = ("[WARNING] Could not transfer metadata /.meta/prefixes.txt from/to central "
                    "(https://repo.maven.apache.org/maven2): HTTP Status: 429\n")
EXPECTED_FAILURE = "[ERROR] interface expected here\n"


class OpenApiProbeRetryTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.evidence = Path(temporary.name)
        self.start(patch.object(verify, "EVIDENCE", self.evidence))
        self.sleep = self.start(patch.object(verify.time, "sleep"))

    def start(self, patcher):
        self.addCleanup(patcher.stop)
        return patcher.start()

    def maven(self, *outputs):
        responses = iter(outputs)

        def execute(command, *, stdout, **kwargs):
            status, content = next(responses)
            stdout.write(content)
            return CompletedProcess(command, status)

        return self.start(patch.object(verify.subprocess, "run", side_effect=execute))

    def test_rate_limit_retries_same_goal_and_checks_expected_failure(self):
        maven = self.maven((1, PREFIXES_WARNING + RATE_LIMIT), (1, EXPECTED_FAILURE))
        verify.run("native-upstream", ["clean", "compile"], expected_failure="interface expected here")
        self.sleep.assert_called_once_with(15)
        self.assertEqual(maven.call_args_list[0].args[0], verify.MAVEN + ["clean", "compile"])
        self.assertEqual(maven.call_args_list[1].args[0], verify.MAVEN + ["-U", "clean", "compile"])
        self.assertEqual((self.evidence / "native-upstream-attempt-1.log").read_text(),
                         PREFIXES_WARNING + RATE_LIMIT)
        self.assertEqual((self.evidence / "native-upstream.log").read_text(), EXPECTED_FAILURE)

    def test_central_prefix_warning_does_not_override_expected_failure(self):
        maven = self.maven((1, PREFIXES_WARNING + EXPECTED_FAILURE))
        verify.run("native-upstream", ["compile"], expected_failure="interface expected here")
        maven.assert_called_once()
        self.sleep.assert_not_called()
        self.assertEqual((self.evidence / "native-upstream.log").read_text(),
                         PREFIXES_WARNING + EXPECTED_FAILURE)

    def test_repeated_rate_limit_remains_a_failure(self):
        maven = self.maven(*[(1, RATE_LIMIT)] * 3)
        with self.assertRaisesRegex(RuntimeError, "Maven Central вернул HTTP 429"):
            verify.run("native-upstream", ["compile"], expected_failure="interface expected here")
        self.assertEqual(maven.call_count, 3)
        self.assertEqual(self.sleep.call_count, 2)

    def test_other_errors_remain_failures_without_retry(self):
        maven = self.maven((1, "[ERROR] compilation failed\n"))
        with self.assertRaisesRegex(RuntimeError, "Отказ native-upstream изменился"):
            verify.run("native-upstream", ["compile"], expected_failure="interface expected here")
        maven.assert_called_once()
        self.sleep.assert_not_called()
