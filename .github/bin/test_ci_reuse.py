import os
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import ci_reuse as ci


class CiReuseTests(unittest.TestCase):
    def test_hashes_include_paths_modes_unknown_files_and_runner(self):
        with tempfile.TemporaryDirectory() as work:
            original = os.getcwd()
            self.addCleanup(os.chdir, original)
            os.chdir(work)
            subprocess.run(["git", "init", "-q"], check=True)
            def snapshot(path, data):
                dest = Path(path)
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_text(data)
                subprocess.run(["git", "add", "-A"], check=True)
                return ci.fingerprints(ci.git("write-tree"), "ubuntu-1")
            initial = snapshot("unknown", "a")
            docs = snapshot("specs/features/example.md", "spec")
            self.assertEqual({s for s in ci.SCOPES if initial[s] != docs[s]}, {"automation"})
            e2e = snapshot("frontend/e2e/example.ts", "test")
            self.assertEqual({s for s in ci.SCOPES if docs[s] != e2e[s]}, {"frontend", "automation"})
            self.assertTrue(all(k != e2e[s] for s, k in snapshot("unknown", "b").items()))
            moved = Path("unknown").rename("renamed")
            changed = snapshot("renamed", "b")
            moved.chmod(0o755)
            subprocess.run(["git", "add", "-A"], check=True)
            tree = ci.git("write-tree")
            self.assertTrue(all(changed[s] != k for s, k in ci.fingerprints(tree, "ubuntu-1").items()))
            self.assertTrue(all(changed[s] != k for s, k in ci.fingerprints(tree, "ubuntu-2").items()))

    def test_source_is_bound_to_native_workflow_and_merge_ref(self):
        repo, sha = "owner/test", "1"*40
        entry = dict(sha=sha, ref="refs/pull/42/merge", path=f"{repo}/{ci.BROWSER_WORKFLOW}@{sha}")
        run = dict(repository={"full_name": repo}, head_repository={"full_name": repo},
                   event="pull_request", path=".github/workflows/pr-check.yml", referenced_workflows=[entry])
        self.assertEqual((42, sha), ci.merge_source(run, repo))
        for change in (dict(event="workflow_dispatch"), dict(head_repository={"full_name":"fork/test"}),
                       dict(referenced_workflows=[]), dict(referenced_workflows=[dict(entry, ref="refs/heads/main")])):
            self.assertIsNone(ci.merge_source(dict(run, **change), repo))

    def test_only_executed_successes_from_same_attempt_are_eligible(self):
        keys = {"frontend": "a", "backend": "b"}
        steps = [dict(name="ci-v1 frontend a", conclusion="success"),
                 dict(name="ci-v1 backend b", conclusion="skipped")]
        build = dict(name="build", steps=steps, conclusion="success", run_attempt=1)
        workers = [dict(build, name=name, steps=[dict(name="runtime x", conclusion="success")])
                   for name in ("assemble", "frontend-tests")]
        gates = [dict(build, name=name) for name in ("frontend","backend","browser-marketing","ui-v2")]
        self.assertEqual({"frontend"}, ci.executed([build, *gates, *workers], keys, 1, "x"))
        self.assertFalse(ci.executed([build, *workers], keys, 1, "other"))
        for result in ("cancelled","failure","skipped"):
            self.assertFalse(ci.executed([dict(build, conclusion=result)], keys, 1, "x"))
        self.assertFalse(ci.executed([build], keys, 2, "x"))
        self.assertFalse(ci.executed([build, build], keys, 1, "x"))

    def test_merge_requires_exact_commit_and_every_scope(self):
        sha, head, base = "1"*40, "2"*40, "3"*40
        source = dict(repository={"full_name":"r/s"}, head_repository={"full_name":"r/s"},
                      event="pull_request", path=".github/workflows/pr-check.yml", id=2, run_attempt=1,
                      created_at=ci.datetime.now(ci.timezone.utc).isoformat(), status="completed", conclusion="success",
                      head_sha=head, pull_requests=[dict(number=5, head=dict(sha=head))], referenced_workflows=[dict(sha=sha, ref="refs/pull/5/merge",
                      path=f"r/s/{ci.BROWSER_WORKFLOW}@{sha}")])
        keys = {scope: scope for scope in ci.SCOPES}
        steps = [dict(name=f"ci-v1 {s} {s}", conclusion="success") for s in keys]
        job = dict(name="build", steps=steps, conclusion="success", run_attempt=1)
        workers = [dict(job, name=name, steps=[dict(name="runtime x", conclusion="success")])
                   for name in set().union(*ci.WORKERS.values())]
        workers.extend(dict(job, name=name) for name in ("frontend","backend","browser-marketing","ui-v2"))
        def api(path):
            return {"workflow_runs":[source]} if "/runs?" in path else {"total_count":1+len(workers),"jobs":[job, *workers]}
        def git(command, *args):
            return f"{base} {head}" if command == "show" else "policy"
        with patch.dict(os.environ, GITHUB_REPOSITORY="r/s", GITHUB_RUN_ID="9", GITHUB_RUN_ATTEMPT="1", CI_RUNTIME="x"), \
             patch.object(ci, "api", api), patch.object(ci, "git", git), patch.object(ci, "present"):
            self.assertEqual(set(keys), set(ci.lookup(sha, keys, 5, "merge", base)))
            self.assertFalse(ci.lookup("4"*40, keys, 5, "merge", base))
            self.assertFalse(ci.lookup(sha, keys, 6, "merge", base))
            steps[0]["conclusion"] = "skipped"
            self.assertFalse(ci.lookup(sha, keys, 5, "merge", base))
            steps[0]["conclusion"] = "success"
            source["pull_requests"][0]["head"]["sha"] = "updated-head"
            self.assertEqual(set(keys), set(ci.lookup(sha, keys, 5, "pr", base)))
            source["head_sha"] = "foreign"
            self.assertFalse(ci.lookup(sha, keys, 5, "pr", base))
            source["conclusion"] = "failure"
            self.assertFalse(ci.lookup(sha, keys, 5, "pr", base))
