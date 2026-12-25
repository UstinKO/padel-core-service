import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import ci_pr_scope as scope


class RoutingTest(unittest.TestCase):
    def test_scopes_by_path(self):
        examples = {
            "padel-persistence/src/main/resources/db/changelog/db.yaml": {"backend"},
            "padel-web/src/main/java/Controller.java": {"backend"},
            "src/main/resources/templates/email/letter.html": set(scope.ALL),
            "padel-web/src/main/resources/i18n/messages_ru.properties": {"backend", "frontend", "web"},
            "padel-web/src/test/js/contact-fields.test.cjs": {"frontend", "web"},
            "padel-bootstrap/src/main/resources/application.yml": {"backend"},
            "padel-integrations/src/main/resources/templates/email/letter.html": {"backend"},
            "padel-web/src/main/resources/templates/clubs/view.html": {"frontend", "web"},
            "frontend/e2e/mobile.spec.ts": {"frontend", "web"},
            "mobile-app/package.json": {"frontend", "mobile"},
            "padel-bootstrap/src/main/resources/static/app/assets/site.js": {"frontend", "mobile"},
            "docs/weekly-releases.md": {"docs"},
            "specs/features/feature.md": {"docs"},
            "docs/frontend-react/contract/openapi.json": {"contract"},
            "docs/frontend-react/contract/README.md": {"docs"},
            "padel-api-contract/src/main/openapi/public.openapi.json": {"contract"},
            "padel-api-contract/src/main/resources/api.yml": {"backend", "contract"},
            "automation/openapi-probe/verify.py": {"automation", "contract"},
            "automation/telegram-relay/test_worker.py": {"automation"},
            "pom.xml": {"backend", "contract"},
            ".github/workflows/pr-scoped.yml": set(scope.ALL),
            "unknown.file": set(scope.ALL),
        }
        for path, expected in examples.items():
            with self.subTest(path=path):
                self.assertEqual(expected, scope.select([path]))

    def test_documentation_with_contract_and_empty_diff(self):
        self.assertEqual({"docs", "contract"}, scope.select(
            ["docs/Home.md", "docs/frontend-react/contract/openapi.yaml"]))
        self.assertEqual({"docs"}, scope.select([]))

    def test_gate_requires_exact_success(self):
        plan = {key: key in {"backend", "docs"} for key in scope.FLAGS}
        results = {key: "success" if plan[key] else "skipped" for key in scope.PROFILES}
        self.assertTrue(scope.matches_plan(plan, results))
        for result in ("failure", "cancelled", "skipped", ""):
            self.assertFalse(scope.matches_plan(plan, results | {"backend": result}))
        self.assertFalse(scope.matches_plan(plan, results | {"frontend": "success"}))
        self.assertFalse(scope.matches_plan(plan | {"web": True}, results))
        self.assertFalse(scope.matches_plan(plan | {"backend": "true"}, results))


class CandidateTest(unittest.TestCase):
    def git(self, *args):
        return subprocess.check_output(
            ["git", "-C", self.repo.name, *args], stderr=subprocess.DEVNULL
        )

    def setUp(self):
        self.repo = tempfile.TemporaryDirectory()
        self.addCleanup(self.repo.cleanup)
        patcher = patch.object(scope, "git", self.git)
        patcher.start()
        self.addCleanup(patcher.stop)
        self.git("init", "-b", "base")
        self.git("config", "user.email", "ci@example.test")
        self.git("config", "user.name", "CI test")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.hooksPath", "/dev/null")
        self.doc = self.write("docs/old.md", "same")
        self.write("padel-bootstrap/src/main/java/Gone.java", "remove")
        self.initial = self.commit("initial")
        self.git("switch", "-c", "candidate")
        target = self.write("frontend/new\nname.ts", "same")
        self.doc.unlink()
        (Path(self.repo.name) / "padel-bootstrap/src/main/java/Gone.java").unlink()
        self.head = self.commit("move and delete")
        self.git("switch", "base")
        self.write("base.txt", "base change")
        self.base = self.commit("advance the base")
        self.git("merge", "--no-ff", "--no-edit", "candidate")
        self.merge = self.git("rev-parse", "HEAD").decode().strip()
        self.moved = str(target.relative_to(self.repo.name))

    def write(self, name, content):
        path = Path(self.repo.name) / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def commit(self, message):
        self.git("add", "-A")
        self.git("commit", "-m", message)
        return self.git("rev-parse", "HEAD").decode().strip()

    def test_diff_includes_both_sides_of_rename_and_deletion(self):
        paths = scope.changed_paths(self.base, self.head, self.merge)
        self.assertEqual({"docs/old.md", self.moved, "padel-bootstrap/src/main/java/Gone.java"}, set(paths))
        self.assertEqual({"backend", "frontend", "web", "docs"}, scope.select(paths))

    def test_changed_base_and_wrong_head_rejected(self):
        with self.assertRaises(ValueError):
            scope.changed_paths(self.initial, self.head, self.merge)
        with self.assertRaises(ValueError):
            scope.changed_paths(self.base, self.initial, self.merge)

    def test_restacked_requires_base_in_history(self):
        with self.assertRaises(subprocess.CalledProcessError):
            scope.changed_paths(self.base, self.head, self.head, restacked=True)
        paths = scope.changed_paths(self.initial, self.head, self.head, restacked=True)
        self.assertIn(self.moved, paths)
        with self.assertRaises(ValueError):
            scope.changed_paths(self.base, self.head, self.merge, restacked=True)


if __name__ == "__main__":
    unittest.main()
