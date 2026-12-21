import os
from pathlib import Path
import runpy
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("check-openapi-compatibility.py").resolve()
CHECK = runpy.run_path(str(SCRIPT))


class OpenApiCompatibilityTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        original = Path.cwd()
        self.addCleanup(os.chdir, original)
        os.chdir(directory.name)
        self.git("init", "--quiet")
        self.git("config", "user.name", "CI Tests")
        self.git("config", "user.email", "ci@example.test")

    def git(self, *args):
        return subprocess.check_output(["git", *args], text=True).strip()

    def commit(self):
        self.git("add", "--all")
        self.git("commit", "--quiet", "-m", "Проверка")
        return self.git("rev-parse", "HEAD")

    def write(self, name, data):
        file = Path(name)
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(data)

    def test_definitions_and_markdown(self):
        definition = CHECK["is_definition"]
        self.assertTrue(definition("docs/frontend-react/contract/account.openapi.json"))
        self.assertTrue(definition("padel-api-contract/src/main/openapi/club.openapi.yaml"))
        self.assertFalse(definition("docs/frontend-react/contract/README.md"))
        self.assertFalse(definition("other/club.openapi.json"))

    def test_renamed_and_deleted_contracts_preserve_original_path(self):
        previous = "docs/frontend-react/contract/before.openapi.json"
        current = "docs/frontend-react/contract/after.openapi.json"
        removed = "docs/frontend-react/contract/removed.openapi.json"
        self.write(previous, "first")
        self.write(removed, "second")
        base = self.commit()
        Path(previous).rename(current)
        Path(removed).unlink()
        revision = self.commit()

        changes = set(CHECK["changed_paths"](base, revision))
        self.assertEqual(changes, {(previous, current), (removed, None)})
        with self.assertRaisesRegex(ValueError, "Удалён контракт"):
            CHECK["check_compatibility"](Path("oasdiff"), base, revision, [(removed, None)])

    def test_added_contract_has_no_baseline(self):
        self.write("README.md", "Документация")
        base = self.commit()
        added = "docs/frontend-react/contract/added.openapi.json"
        self.write(added, "contract")
        revision = self.commit()
        self.assertEqual(list(CHECK["changed_paths"](base, revision)), [(None, added)])


if __name__ == "__main__":
    unittest.main()
