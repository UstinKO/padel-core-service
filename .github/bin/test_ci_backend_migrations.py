from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import ci_backend_migrations as migrations


class ProductionBaselineTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.git("init", "--quiet")
        self.git("config", "user.name", "CI")
        self.git("config", "user.email", "ci@example.test")
        self.git("commit", "--quiet", "--allow-empty", "-m", "Начальное состояние")
        self.base = self.git("rev-parse", "HEAD")
        git_patch = patch.object(migrations, "git", self.git)
        git_patch.start()
        self.addCleanup(git_patch.stop)

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.root, text=True).strip()

    def commit_file(self, path):
        file = self.root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text("test\n")
        self.git("add", path)
        self.git("commit", "--quiet", "-m", "Добавление файла")
        return self.git("rev-parse", "HEAD")

    def test_docs_changes_do_not_require_production_tag(self):
        candidate = self.commit_file("docs/migrations.md")
        self.assertIsNone(migrations.production_baseline(self.base, candidate))

    def test_migration_requires_a_production_tag(self):
        candidate = self.commit_file("padel-persistence/src/main/resources/db/changelog/change.yaml")
        with self.assertRaisesRegex(ValueError, "production-тег"):
            migrations.production_baseline(self.base, candidate)

    def test_deleted_changelog_uses_latest_production_hotfix(self):
        self.git("tag", "prod-2026.12.7.11")
        self.git("tag", "prod-2026.12.14")
        path = "padel-persistence/src/main/resources/db/changelog/change.yaml"
        released = self.commit_file(path)
        self.git("tag", "-a", "prod-2026.12.14.2", "-m", "Успешный выпуск")
        self.git("rm", "--quiet", path)
        self.git("commit", "--quiet", "-m", "Удаление файла")
        candidate = self.git("rev-parse", "HEAD")
        self.assertEqual(
            migrations.production_baseline(released, candidate),
            ("prod-2026.12.14.2", released),
        )
