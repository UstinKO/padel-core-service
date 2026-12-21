import unittest
from unittest.mock import patch

import ci_scoped_evidence as evidence


REPO = "owner/repo"
BASE = "a" * 40
HEAD = "b" * 40
CANDIDATE = "c" * 40
CONTROL = "d" * 40
PR = 42


def direct_run():
    repo = {"full_name": REPO}
    workflow = {"path": f"{REPO}/{evidence.REUSABLE}@{CANDIDATE}",
                "ref": f"refs/pull/{PR}/merge", "sha": CANDIDATE}
    return {"id": 1, "head_sha": HEAD, "run_attempt": 2, "event": "pull_request",
            "repository": repo, "head_repository": repo, "path": evidence.PATH,
            "referenced_workflows": [workflow], "status": "completed", "conclusion": "success"}


def successful_jobs():
    marker = {"name": f"{evidence.PROFILE} {CANDIDATE} {BASE}", "conclusion": "success"}
    return {
        "total_count": 2,
        "jobs": [
            {"name": "build", "run_attempt": 2, "conclusion": "success", "steps": [marker]},
            {"name": "scoped / backend", "run_attempt": 2, "conclusion": "skipped"},
        ],
    }


class EvidenceTest(unittest.TestCase):
    def test_select_latest_direct_run_on_exact_candidate(self):
        run = direct_run()
        newer = run | {"id": 2, "conclusion": "failure"}
        wrong_head = run | {"id": 3, "head_sha": BASE}
        full = run | {"id": 4, "path": ".github/workflows/release-full.yml"}
        source = evidence.latest(lambda _: {"workflow_runs": [run, newer, wrong_head, full]},
                                 REPO, PR, HEAD, CANDIDATE)
        self.assertEqual(source, newer)
        self.assertFalse(evidence.verified(None, source, CANDIDATE, BASE))

    def test_nested_call_must_prove_revision_from_same_repo(self):
        run = direct_run()
        self.assertEqual(evidence.source(run, REPO), (PR, CANDIDATE))
        fork = run | {"head_repository": {"full_name": "fork/repo"}}
        self.assertIsNone(evidence.source(fork, REPO))
        for key, value in (("ref", "refs/heads/topic"), ("sha", BASE), ("path", "foreign/workflow")):
            with self.subTest(key=key):
                refs = [run["referenced_workflows"][0] | {key: value}]
                self.assertIsNone(evidence.source(run | {"referenced_workflows": refs}, REPO))

    def test_successful_gate_must_prove_revision_and_base_for_current_attempt(self):
        run = direct_run()
        self.assertTrue(evidence.verified(lambda _: successful_jobs(), run, CANDIDATE, BASE))
        self.assertFalse(evidence.verified(lambda _: successful_jobs(), run, CANDIDATE, HEAD))
        for key, value in (("run_attempt", 1), ("conclusion", "cancelled")):
            jobs = successful_jobs()
            jobs["jobs"][1][key] = value
            self.assertFalse(evidence.verified(lambda _: jobs, run, CANDIDATE, BASE))
        self.assertFalse(evidence.verified(lambda _: successful_jobs() | {"total_count": 3},
                                           run, CANDIDATE, BASE))

    def test_merge_reuses_only_unchanged_control_policy(self):
        with patch.object(evidence, "check_policy", return_value="policy"), \
                patch.object(evidence, "latest", return_value=direct_run()):
            self.assertTrue(evidence.reusable(lambda _: successful_jobs(), REPO, PR, BASE, HEAD,
                                              CANDIDATE, CONTROL))
        with patch.object(evidence, "check_policy", side_effect=lambda sha: sha == HEAD), \
                patch.object(evidence, "latest") as latest:
            self.assertFalse(evidence.reusable(None, REPO, PR, BASE, HEAD, CANDIDATE, CONTROL))
            latest.assert_not_called()


if __name__ == "__main__":
    unittest.main()
