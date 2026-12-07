import os
import unittest
from datetime import date, datetime
from unittest.mock import patch

import phase_six_release as release
import release_flow as flow


class RoutingTest(unittest.TestCase):
    def test_calendar_and_target_are_independent(self):
        day = date(2026, 12, 4)
        with patch.object(flow, "active_branch", return_value="realese-2026.12.14"), patch.object(flow, "api") as api:
            self.assertEqual(flow.task_branch(day), "realese-2026.12.14")
            self.assertEqual(flow.task_branch(day, phase_six=True), release.SOURCE)
            api.return_value = {"body": "Closes #1623"}
            self.assertEqual(flow.task_branch(day, pr=1), release.SOURCE)
            api.return_value = {"body": "Closes #1740"}
            self.assertEqual(flow.task_branch(day, pr=2), "realese-2026.12.14")


class ReleaseTest(unittest.TestCase):
    def test_requires_included_backport_and_all_accepted_changes(self):
        old = {"merged_at": "merged", "merge_commit_sha": "old", "body": "Closes #1616"}
        final = dict(old, body="Closes #1447", merge_commit_sha="final")
        backport = dict(old, base={"ref": release.SOURCE}, merge_commit_sha="backport")
        def get(path):
            if path == "milestones/6":
                return {"open_issues": 0}
            if path.startswith("issues/"):
                return {"state": "closed", "state_reason": "completed", "milestone": {"number": 6}}
            if path == "pulls/1743":
                return backport
            if path.startswith("pulls?"):
                return [old, final]
            raise AssertionError(path)
        with patch.object(release, "ISSUES", (1616, 1621, 1622, 1447)), patch.object(flow, "api", side_effect=get):
            for missing in ("old", "backport", "final", None):
                with self.subTest(missing=missing), patch.object(flow, "contains", side_effect=lambda sha, tip: sha != missing):
                    self.assertEqual(release.accepted("release-tip"), missing is None)

    def test_milestone_close_is_idempotent_and_handles_an_issue_added_during_close(self):
        path = "milestones/6"
        with patch.object(flow, "api", return_value={"state": "closed", "open_issues": 0}) as api:
            self.assertTrue(release.close_accepted_milestone())
            api.assert_called_once_with(path)
        with patch.object(flow, "api", side_effect=[{"state": "open", "open_issues": 0},
                                                    {"state": "closed", "open_issues": 1}, {}]) as api:
            self.assertFalse(release.close_accepted_milestone())
            api.assert_called_with(path, "--method", "PATCH", "-f", "state=open")

    def test_only_monday_moscow_after_acceptance_and_once_per_revision(self):
        monday = date(2026, 12, 7)
        with patch.object(release, "datetime") as clock, patch.object(flow, "tags", return_value={(date(2026,12,2),3): "old"}), \
                patch.object(flow, "tip", side_effect=lambda name: "master" if name == "master" else "tip"), \
                patch.object(release, "accepted") as accepted, patch.object(release, "close_accepted_milestone", return_value=True) as close, patch.object(flow, "check_halt"), \
                patch.object(flow, "validate_candidate"), patch.object(flow, "promotion_pr", return_value=15), \
                patch.object(flow, "api") as api, patch.object(flow, "gh") as dispatch, \
                patch.dict(os.environ, {"GITHUB_REF_NAME": release.SOURCE}):
            clock.now.return_value = datetime(2026, 12, 3, 23, 59, tzinfo=flow.MOSCOW)
            release.main()
            accepted.assert_not_called()
            clock.now.return_value = datetime(2026, 12, 6, 23, 59, tzinfo=flow.MOSCOW)
            accepted.return_value = True
            release.main()
            close.assert_called_once()
            dispatch.assert_not_called()
            clock.now.return_value = datetime.combine(monday, datetime.min.time(), flow.MOSCOW)
            accepted.return_value = False
            release.main()
            dispatch.assert_not_called()
            accepted.return_value = True
            api.return_value = {"workflow_runs": [{"display_title": f"Выпуск {release.SOURCE} (tip)"}]}
            release.main()
            dispatch.assert_not_called()
            api.return_value = {"workflow_runs": []}
            release.main()
            dispatch.assert_called_once_with("workflow", "run", "production-release.yml", "--ref", release.SOURCE,
                                             "-f", f"source={release.SOURCE}", "-f", "revision=tip", "-f", "pr=15")
