import os
from subprocess import CalledProcessError
import unittest
from unittest.mock import call, patch

import customer_master as customer


class CustomerMasterTest(unittest.TestCase):
    def setUp(self):
        self.repo = {"full_name": "org/repo"}
        self.author = {"id": 226348735, "login": "eugenegwork-coder"}
        self.pull = {"user": self.author, "draft": False, "state": "open",
                     "head": {"repo": self.repo, "ref": "feature/task", "sha": "topic"},
                     "base": {"repo": self.repo, "ref": "master"}}
        self.responses = {"": {"default_branch": "control", "delete_branch_on_merge": True},
                          "pulls/7": self.pull, "pulls": [],
                          "git/ref/pull/7/merge": {"object": {"sha": "tested"}},
                          "git/commits/tested": {"parents": [{"sha": "master"}, {"sha": "topic"}],
                                                  "tree": {"sha": "verified-tree"}},
                          "git/commits/superseded": {"parents": [{"sha": "master"}, {"sha": "topic"}],
                                                      "tree": {"sha": "old-tree"}},
                          "pulls/7/merge": {"merged": True}, "statuses/topic": {}}
        self.api = self.start(patch.object(customer, "api", side_effect=lambda path, *args: self.responses[path]))
        self.start(patch.dict(os.environ, GITHUB_REF_NAME="control", GITHUB_REPOSITORY="org/repo",
                                   GITHUB_SERVER_URL="https://github.com", GITHUB_RUN_ID="123"))
        self.branch_ref = "refs/heads/feature/task"
        self.git = self.start(patch.object(customer, "git", side_effect=[f"topic\t{self.branch_ref}", ""]))
        self.start(patch.object(customer, "check_halt"))
        self.start(patch.object(customer, "tip", return_value="master"))
        self.start(patch.object(customer, "tags", return_value={1: "production"}))
        self.start(patch.object(customer, "contains", return_value=True))

    def start(self, patcher):
        self.addCleanup(patcher.stop)
        return patcher.start()

    def test_only_customer_authored_open_local_topic_to_master(self):
        for obj, change in [(self.author, {"id": 1}), (self.author, {"login": "other"}),
                            (self.pull, {"draft": True}), (self.pull, {"state": "closed"}),
                            (self.pull["base"], {"ref": "other"}), (self.pull["head"], {"repo": None}),
                            (self.pull["head"], {"repo": {"full_name": "fork/repo"}}),
                            (self.pull["head"], {"ref": "realese-2026.12.7"}),
                            (self.pull["head"], {"ref": "hotfix-2026.12.7.1"}),
                            (os.environ, {"GITHUB_REF_NAME": "feature/7"})]:
            with self.subTest(change=change), patch.dict(obj, change), self.assertRaises(ValueError):
                customer.merge_checked(7, "tested")
        self.assertFalse(any(c.args[0].startswith("statuses/") for c in self.api.call_args_list))

    def test_stale_base_head_or_ci_never_receives_status(self):
        for base, head, tested in [("previous", "topic", "tested"), ("master", "other", "tested"),
                                   ("master", "topic", "superseded")]:
            with self.subTest(base=base, head=head, tested=tested):
                self.responses["git/commits/tested"]["parents"] = [{"sha": base}, {"sha": head}]
                with self.assertRaises(ValueError):
                    customer.merge_checked(7, tested)
        self.assertFalse(any(c.args[0].startswith("statuses/") for c in self.api.call_args_list))

    def test_status_and_merge_are_bound_to_checked_pr_head(self):
        customer.merge_checked(7, "tested")
        status = next(c.args for c in self.api.call_args_list if c.args[0].startswith("statuses/"))
        self.assertEqual(status[:5], ("statuses/topic", "-f", "state=success", "-f", "context=release-source"))
        self.assertEqual(status[-2:], ("-f", "target_url=https://github.com/org/repo/actions/runs/123"))
        self.api.assert_any_call("pulls/7/merge", "-X", "PUT", "-f", "merge_method=squash", "-f", "sha=topic")
        self.git.assert_has_calls([
            call("ls-remote", "--heads", "origin", self.branch_ref),
            call("push", f"--force-with-lease={self.branch_ref}:topic", "origin", f":{self.branch_ref}"),
        ])

    def test_merge_failure_never_deletes_branch(self):
        self.responses["pulls/7/merge"] = {"merged": False, "message": "merge denied"}
        with self.assertRaisesRegex(ValueError, "merge denied"):
            customer.merge_checked(7, "tested")
        self.git.assert_not_called()

    def test_missing_or_changed_branch_is_preserved(self):
        for remote in ("", f"new-tip\t{self.branch_ref}"):
            with self.subTest(remote=remote):
                self.git.reset_mock()
                self.git.side_effect = [remote]
                customer.merge_checked(7, "tested")
                self.git.assert_called_once_with("ls-remote", "--heads", "origin", self.branch_ref)

    def test_branch_used_as_base_or_head_of_open_pull_is_preserved(self):
        for field in ("base=feature/task", "head=org:feature/task"):
            def api(path, *args):
                return [{"number": 8}] if path == "pulls" and field in args else self.responses[path]

            with self.subTest(field=field):
                self.git.reset_mock()
                self.git.side_effect = [f"topic\t{self.branch_ref}"]
                self.api.side_effect = api
                customer.merge_checked(7, "tested")
                self.git.assert_called_once_with("ls-remote", "--heads", "origin", self.branch_ref)

    def test_repository_opt_out_preserves_branch(self):
        self.responses[""]["delete_branch_on_merge"] = False
        customer.merge_checked(7, "tested")
        self.git.assert_not_called()

    def test_push_refusal_warns_after_successful_merge(self):
        self.git.side_effect = [f"topic\t{self.branch_ref}", CalledProcessError(1, ["git", "push"])]
        with patch("builtins.print") as log:
            customer.merge_checked(7, "tested")
        log.assert_called_once_with("::warning::PR влит, не удалось подтвердить удаление ветки feature/task")

    def recreate_merge(self, tree="verified-tree"):
        self.responses["git/ref/pull/7/merge"] = {"object": {"sha": "regenerated"}}
        self.responses["git/commits/regenerated"] = {
            "parents": [{"sha": "master"}, {"sha": "topic"}], "tree": {"sha": tree}}

    def test_equivalent_recreated_merge_keeps_checked_head_status(self):
        self.recreate_merge()
        customer.merge_checked(7, "tested")
        self.assertTrue(any(c.args[0] == "statuses/topic" for c in self.api.call_args_list))
        self.api.assert_any_call("pulls/7/merge", "-X", "PUT", "-f",
                                    "merge_method=squash", "-f", "sha=topic")

    def test_recreated_merge_with_changed_tree_never_receives_status(self):
        self.recreate_merge(tree="unverified-tree")
        with self.assertRaises(ValueError):
            customer.merge_checked(7, "tested")
        self.assertFalse(any(c.args[0].startswith("statuses/") for c in self.api.call_args_list))

    def test_status_failure_prevents_merge(self):
        def deny_status(path, *args):
            if path.startswith("statuses/"):
                raise PermissionError("status denied")
            return self.responses[path]
        self.api.side_effect = deny_status
        with self.assertRaises(PermissionError):
            customer.merge_checked(7, "tested")
        self.assertFalse(any(c.args[0] == "pulls/7/merge" for c in self.api.call_args_list))

    def test_production_history_or_outdated_head_prevents_status(self):
        for ancestry in ([False], [True, False]):
            with self.subTest(ancestry=ancestry), patch.object(customer, "contains", side_effect=ancestry):
                with self.assertRaises(ValueError):
                    customer.merge_checked(7, "tested")
        self.assertFalse(any(c.args[0].startswith("statuses/") for c in self.api.call_args_list))

    def test_halt_prevents_status(self):
        with patch.object(customer, "check_halt", side_effect=ValueError("halt")):
            with self.assertRaises(ValueError):
                customer.merge_checked(7, "tested")
        self.assertFalse(any(c.args[0].startswith("statuses/") for c in self.api.call_args_list))
