import os
import subprocess
import tempfile
import textwrap
import unittest
from pathlib import Path
from unittest.mock import patch

import candidate_layout as candidate


class CandidateLayoutTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.source = Path(self.directory.name)
        self.git("init", "-q")
        self.git("config", "user.name", "CI fixture")
        self.git("config", "user.email", "ci@example.test")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.hooksPath", "/dev/null")
        self.write("pom.xml")
        self.commit()

    def git(self, *arguments):
        return subprocess.check_output(["git", "-C", str(self.source), *arguments],
                                       text=True, stderr=subprocess.DEVNULL).strip()

    def write(self, name):
        path = self.source / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("fixture\n")

    def commit(self):
        self.git("add", "-A")
        self.git("commit", "-qm", "fixture")
        return self.git("rev-parse", "HEAD")

    def select(self):
        return candidate.layout(self.source, self.git("rev-parse", "HEAD"))

    def prepare(self, layout):
        for name in candidate.REQUIRED[layout]:
            self.write(name)
        self.commit()

    def test_full_regime_for_each_historical_structure(self):
        self.assertEqual("legacy", self.select())
        for value in ("split", "web", "integrations", "current"):
            with self.subTest(value=value):
                self.prepare(value)
                self.assertEqual(value, self.select())

    def test_deleted_module_does_not_downgrade_regime(self):
        for value, marker in (("web", "padel-web/pom.xml"),
                              ("integrations", "padel-integrations/pom.xml"),
                              ("current", candidate.MAIN_CLASS)):
            with self.subTest(value=value):
                self.prepare(value)
                (self.source / marker).unlink()
                self.commit()
                with self.assertRaisesRegex(ValueError, "требуется файл"):
                    self.select()

    def test_missing_checker_or_build_script_is_an_error(self):
        for value in ("split", "web", "integrations", "current"):
            for name in candidate.REQUIRED[value]:
                if name.endswith("pom.xml"):
                    continue
                with self.subTest(value=value, missing=name):
                    self.prepare(value)
                    (self.source / name).unlink()
                    self.commit()
                    with self.assertRaisesRegex(ValueError, "требуется файл"):
                        self.select()

    def test_exact_revision_and_full_history_are_required(self):
        with self.assertRaisesRegex(ValueError, "не совпадает"):
            candidate.layout(self.source, "0" * 40)
        with self.assertRaisesRegex(ValueError, "не совпадает"):
            candidate.layout(self.source, "HEAD")
        original = candidate.git
        def shallow(source, *arguments):
            return "true" if arguments == ("rev-parse", "--is-shallow-repository") else original(source, *arguments)
        with patch.object(candidate, "git", side_effect=shallow):
            with self.assertRaisesRegex(ValueError, "полная история"):
                self.select()

    def test_aggregate_accepts_only_one_successful_full_regime(self):
        workflow = (Path(__file__).resolve().parents[1] / "workflows/verify-candidate.yml").read_text()
        script = textwrap.dedent(workflow.rsplit("        run: |\n", 1)[1])
        jobs = ("CURRENT", "INTEGRATIONS", "WEB", "SPLIT", "PREVIOUS")
        for value, chosen in zip(("current", "integrations", "web", "split", "legacy"), jobs):
            state = {name: "success" if name == chosen else "skipped" for name in jobs}
            def result(changes):
                return subprocess.run(["bash", "-c", script], capture_output=True,
                                      env={**os.environ, **state, "VERSION": "success", "LAYOUT": value,
                                           **changes}).returncode
            with self.subTest(layout=value):
                self.assertEqual(0, result({}))
                for failure in ("failure", "cancelled", "skipped", ""):
                    self.assertNotEqual(0, result({chosen: failure}))
                self.assertNotEqual(0, result({"VERSION": "failure"}))
                other = next(name for name in jobs if name != chosen)
                self.assertNotEqual(0, result({other: "success"}))

    def test_workflow_uses_trusted_selector_and_preserves_all_full_outputs(self):
        workflow = (Path(__file__).resolve().parents[1] / "workflows/verify-candidate.yml").read_text()
        self.assertIn("ref: ${{ github.workflow_sha }}", workflow)
        self.assertIn("python3 ci-control/.github/bin/candidate_layout.py --source candidate", workflow)
        for field in ("package_id", "bundle_sha256", "runner_sha256"):
            for job in ("current", "integrations", "web", "split", "previous"):
                self.assertIn(f"jobs.{job}.outputs.{field}", workflow)
        for revision in ("22ccdd78fc5aa48d7886220255243690f31fa584",
                         "2c8a50231e0b928e00cc9da41e6b407e3de9017e",
                         "edfd44095400f801fb08b448aceb675fb0b434d3",
                         "19595037c82359cea0fc41999234736709c1293b"):
            self.assertIn("pr-check.yml@" + revision, workflow)
        for layout, position in (("current", 0), ("integrations", 1), ("web", 2), ("split", 3), ("legacy", 4)):
            statuses = ["skipped"] * 5
            statuses[position] = "success"
            self.assertIn("/".join([layout, *statuses]), workflow)


if __name__ == "__main__":
    unittest.main()
