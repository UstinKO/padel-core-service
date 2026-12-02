import os
import unittest
from unittest.mock import patch

import customer_master as customer


class CustomerMasterTest(unittest.TestCase):
    def setUp(self):
        self.repo = {"full_name": "org/repo"}
        self.author = {"id": 226348735, "login": "eugenegwork-coder"}
        self.pull = {"user": self.author, "draft": False, "state": "open",
                     "head": {"repo": self.repo, "ref": "feature/task", "sha": "topic"},
                     "base": {"repo": self.repo, "ref": "master"}}
        self.responses = {"": {"default_branch": "control"}, "pulls/7": self.pull,
                          "git/ref/pull/7/merge": {"object": {"sha": "tested"}},
                          "git/commits/tested": {"parents": [{"sha": "master"}, {"sha": "topic"}]},
                          "pulls/7/merge": {"merged": True}, "statuses/tested": {}}
        self.api = self.start(patch.object(customer, "api", side_effect=lambda path, *args: self.responses[path]))
        self.start(patch.dict(os.environ, GITHUB_REF_NAME="control", GITHUB_REPOSITORY="org/repo"))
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

    def test_status_is_bound_to_synthetic_merge_and_merge_is_bound_to_pr_head(self):
        customer.merge_checked(7, "tested")
        self.assertEqual(self.api.call_args_list[-2].args[:5],
                         ("statuses/tested", "-f", "state=success", "-f", "context=release-source"))
        self.api.assert_called_with("pulls/7/merge", "-X", "PUT", "-f", "merge_method=squash", "-f", "sha=topic")
