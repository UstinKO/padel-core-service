import os
from datetime import date, datetime
import unittest
from unittest.mock import patch

import release_flow as flow


class CalendarTest(unittest.TestCase):
    def test_friday_cutover_and_monday_freeze(self):
        names = ["master", "realese-2026.12.7", "realese-2026.12.14", "realese-2026.12.21"]
        for day, expected in [(2, 7), (3, 7), (4, 14), (7, 14), (11, 21), (14, 21)]:
            with self.subTest(day=day):
                self.assertEqual(flow.active(names, date(2026, 12, day)), f"realese-2026.12.{expected}")
        self.assertEqual(flow.active(names[:2], date(2026, 12, 4)), names[1])
        self.assertEqual(flow.active(["realese-2027.01.4", "realese-2026.12.28"], date(2026, 12, 25)),
                         "realese-2027.01.4")

    def test_friday_forks_previous_train_once(self):
        friday = date(2026, 12, 4)
        with patch.object(flow, "active_branch", side_effect=["realese-2026.12.7", "realese-2026.12.14"]), \
                patch.object(flow, "tip", return_value="previous") as tip, patch.object(flow, "api") as api:
            self.assertEqual(flow.cut(friday), flow.cut(friday))
            tip.assert_called_once_with("realese-2026.12.7")
            api.assert_called_once_with("git/refs", "-f", "ref=refs/heads/realese-2026.12.14", "-f", "sha=previous")

    def test_january_release_replaces_intermediate_cutoffs(self):
        previous = "realese-2026.12.21"
        january = "realese-2027.01.18"
        following = "realese-2027.01.25"
        names = [previous, january, following]
        for day in (date(2026, 12, 21), date(2026, 12, 25), date(2027, 1, 1), date(2027, 1, 8)):
            with self.subTest(day=day):
                self.assertEqual(flow.active(names, day), january)
                self.assertEqual(flow.weekly_pair(day), (previous, january))
                self.assertEqual(flow.weekly_pair(day, previous), (previous, january))
                if day.weekday() == 4:
                    with patch.object(flow, "active_branch", return_value=january), patch.object(flow, "api") as api:
                        self.assertEqual(flow.cut(day), january)
                        api.assert_not_called()
        self.assertEqual(flow.active(names, date(2027, 1, 15)), following)
        self.assertEqual(flow.weekly_pair(date(2027, 1, 15)), (january, following))

    def test_manual_release_version_and_hotfix_number(self):
        day = date(2026, 12, 7)
        self.assertEqual(flow.source_version("realese-2026.12.7"), (day, 0))
        for source in ["master", "feature/X", "realese-2026.12.8", "realese-2026.12.07", "hotfix-2026.12.7"]:
            with self.subTest(source=source), self.assertRaises(ValueError):
                flow.source_version(source)
        self.assertEqual(flow.source_version("hotfix-2026.12.7.2"), (day, 2))
        released = {(day, 1): "a"}
        flow.validate_version((day, 2), released)
        for candidate in [(day, 0), (day, 1), (day, 3), (date(2026, 11, 30), 2)]:
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                flow.validate_version(candidate, released)


class PromotionTest(unittest.TestCase):
    def setUp(self):
        self.now = datetime(2026, 12, 7, 10, tzinfo=flow.MOSCOW)
        self.source = "realese-2026.12.7"
        self.pull = {"number": 99, "draft": False, "state": "open", "base": {"ref": "master"},
                     "head": {"ref": self.source, "sha": "candidate", "repo": {"full_name": "owner/repo"}}}
        env = dict(GITHUB_REPOSITORY="owner/repo", GITHUB_REF_NAME="control", CONTROL_BRANCH="control", RELEASE_SOURCE=self.source,
                   RELEASE_REVISION="candidate", RELEASE_PR="99", GITHUB_SERVER_URL="https://github.com",
                   GITHUB_RUN_ID="123", RECORD_INCIDENT="")
        self.enter(patch.dict(os.environ, env))

    def enter(self, patcher):
        self.addCleanup(patcher.stop)
        return patcher.start()

    def test_wrong_base_draft_fork_or_moved_ref_never_deploy(self):
        self.enter(patch.object(flow, "api", return_value=self.pull))
        for obj, key, value in [(self.pull, "draft", True), (self.pull["head"], "sha", "moved"),
                                (self.pull["base"], "ref", "other"), (self.pull["head"], "ref", "feature/X"),
                                (self.pull["head"]["repo"], "full_name", "fork/repo")]:
            with self.subTest(key=key), patch.dict(obj, {key: value}), self.assertRaises(ValueError):
                flow.release_inputs()

    def test_retry_after_deployment_only_records_the_same_sha(self):
        self.enter(patch.object(flow, "api", return_value=self.pull))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        self.enter(patch.object(flow, "tip", return_value="master"))
        self.enter(patch.object(flow, "contains", return_value=True))
        self.assertEqual(flow.check_release(), (True, "candidate"))
        with patch.dict(self.pull["head"], {"sha": "other"}), self.assertRaises(ValueError):
            flow.check_release()

    def test_prepare_reports_revision_without_merging_or_deploying(self):
        self.enter(patch.object(flow, "tags", return_value={(date(2026, 11, 30), 0): "production"}))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tip", side_effect=["candidate", "master"]))
        self.enter(patch.object(flow, "contains", return_value=True))
        gh = self.enter(patch.object(flow, "gh", return_value='[{"number":99,"isCrossRepository":false}]'))
        with patch("builtins.print") as output:
            flow.prepare(self.source)
        summary = output.call_args.args[0]
        self.assertIn("production...candidate", summary)
        self.assertIn("99", summary)
        gh.assert_called_once_with("pr", "list", "--base", "master", "--head", self.source,
                                   "--json", "number,isCrossRepository")

    def test_customer_merge_after_preparation_requires_manual_sync(self):
        self.enter(patch.object(flow, "tags", return_value={(date(2026, 11, 30), 0): "production"}))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tip", side_effect=lambda name: "new-master" if name == "master" else "candidate"))
        self.enter(patch.object(flow, "contains", side_effect=lambda a, b: a != "new-master"))
        self.enter(patch.object(flow, "api", return_value=self.pull))
        gh = self.enter(patch.object(flow, "gh"))
        for check in [lambda: flow.prepare(self.source), flow.check_release]:
            with self.assertRaisesRegex(ValueError, "текущий master"):
                check()
        gh.assert_not_called()

    def test_customer_only_release_already_in_master_is_still_deployable(self):
        self.enter(patch.dict(os.environ, RELEASE_PR=""))
        self.enter(patch.object(flow, "tags", return_value={(date(2026, 12, 2), 0): "production"}))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tip", return_value="candidate"))
        self.enter(patch.object(flow, "contains", return_value=True))
        gh = self.enter(patch.object(flow, "gh"))
        with patch("builtins.print") as output:
            flow.prepare(self.source)
        self.assertIn("оставить пустым", output.call_args.args[0])
        self.assertEqual(flow.check_release(), (False, "production"))
        api = self.enter(patch.object(flow, "api"))
        flow.finalize()
        api.assert_called_once_with("git/refs", "-f", "ref=refs/tags/prod-2026.12.7", "-f", "sha=candidate")
        gh.assert_not_called()
        with patch.object(flow, "tip", side_effect=["candidate", "moved"]), self.assertRaises(ValueError):
            flow.check_release()

    def test_previous_revision_on_record_retry_is_the_previous_production_tag(self):
        released = {(date(2026, 12, 2), 0): "baseline", (self.now.date(), 0): "candidate"}
        self.assertEqual(flow.previous_revision((self.now.date(), 0), released), "baseline")

    def test_candidate_with_no_new_commits_is_not_redeployed_under_a_new_tag(self):
        released = {(date(2026, 12, 2), 0): "production"}
        with patch.object(flow, "contains", return_value=True), self.assertRaisesRegex(ValueError, "уже развёрнута"):
            flow.validate_candidate((self.now.date(), 0), "production", "production", released)

    def test_already_shipped_release_does_not_dispatch_again(self):
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        self.enter(patch.object(flow, "tip", side_effect=["candidate", "master"]))
        self.enter(patch.object(flow, "contains", return_value=True))
        gh = self.enter(patch.object(flow, "gh"))
        flow.prepare(self.source)
        gh.assert_not_called()

    def test_recreated_merge_commit_keeps_status_on_the_deployed_revision(self):
        self.enter(patch.object(flow, "release_inputs", return_value=(self.source, "candidate", self.pull)))
        self.enter(patch.object(flow, "tip", return_value="master"))
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        for parents, tree, includes_master, valid in [
                (["master", "candidate"], "expected", True, True),
                (["master", "other"], "expected", True, False),
                (["old-base", "candidate"], "expected", True, False),
                (["master", "candidate"], "wrong", True, False),
                (["master", "candidate"], "expected", False, False)]:
            merge_ref = "testmerge"
            statuses = {}

            def fake_api(path, *args):
                nonlocal merge_ref
                if path.startswith("statuses/"):
                    statuses[path.removeprefix("statuses/")] = args
                    merge_ref = "regenerated"
                    return {}
                if path == "pulls/99/merge":
                    self.assertEqual(args, ("-X", "PUT", "-f", "merge_method=merge", "-f", "sha=candidate"))
                    self.assertEqual(merge_ref, "regenerated")
                    return {"merged": "candidate" in statuses, "message": "release-source expected"}
                return {"git/ref/pull/99/merge": {"object": {"sha": merge_ref}},
                        "git/commits/testmerge": {"tree": {"sha": tree}, "parents": [{"sha": p} for p in parents]},
                        "git/commits/candidate": {"tree": {"sha": "expected"}},
                        "compare/master...candidate": {"status": "ahead" if includes_master else "diverged"}}[path]

            with self.subTest(parents=parents, tree=tree, includes_master=includes_master), \
                    patch.object(flow, "api", side_effect=fake_api):
                if valid:
                    flow.finalize()
                    self.assertEqual(set(statuses), {"candidate"})
                    self.assertIn("context=release-source", statuses["candidate"])
                    self.assertIn("target_url=https://github.com/owner/repo/actions/runs/123", statuses["candidate"])
                else:
                    with self.assertRaisesRegex(ValueError, "после выкладки"):
                        flow.finalize()
                    self.assertFalse(statuses)

    def test_record_incident_requires_the_exact_tag_and_the_one_matching_stop(self):
        today = (self.now.date(), 0)
        stop = {"number": 123, "title": f"Проверить выпуск {self.source}", "user": {"login": "github-actions[bot]"}}
        self.enter(patch.dict(os.environ, RECORD_INCIDENT="123"))
        self.enter(patch.object(flow, "release_inputs", return_value=(self.source, "candidate", self.pull)))
        self.enter(patch.object(flow, "tip", return_value="master"))
        self.enter(patch.object(flow, "contains", return_value=True))
        for stops, released, valid in [
                ([stop], {today: "candidate"}, True),
                ([], {today: "candidate"}, False),
                ([stop, stop], {today: "candidate"}, False),
                ([dict(stop, number=124)], {today: "candidate"}, False),
                ([dict(stop, title="Другая остановка")], {today: "candidate"}, False),
                ([dict(stop, user={"login": "operator"})], {today: "candidate"}, False),
                ([dict(stop, pull_request={})], {today: "candidate"}, False),
                ([stop], {(date(2026, 12, 2), 0): "prior"}, False),
                ([stop], {today: "different"}, False),
                ([stop], {today: "candidate", (self.now.date(), 1): "newer"}, False)]:
            with self.subTest(stops=stops, tags=released), patch.object(flow, "tags", return_value=released), \
                    patch.object(flow, "api", return_value=stops) as api:
                if valid:
                    self.assertTrue(flow.check_release()[0])
                    api.assert_called_once_with("issues?state=open&labels=pipeline%3Ahalt&per_page=2")
                else:
                    for operation in (flow.check_release, flow.finalize):
                        with self.assertRaises(ValueError):
                            operation()
                    self.assertTrue(all(call.args[0].startswith("issues?") for call in api.call_args_list))
