# SPDX-License-Identifier: GPL-3.0-or-later
import importlib.util
from pathlib import Path
import unittest

spec = importlib.util.spec_from_file_location("policy", Path(__file__).with_name("authorize-preview.py"))
policy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(policy)


class PreviewPolicyTest(unittest.TestCase):
    def setUp(self):
        self.repo = {"id": 1}
        actor = {"type": "User", "id": 42}
        self.run = dict(event="pull_request", conclusion="success", run_attempt=1,
                        path=".github/workflows/development-ci.yml", actor=actor.copy(),
                        triggering_actor=actor.copy(), head_repository=self.repo,
                        head_sha="b"*40, head_branch="feature/example")
        self.pr = dict(state="open", user=actor, merge_commit_sha="a"*40,
                       head=dict(repo=self.repo, ref="feature/example", sha="b"*40),
                       base=dict(repo=self.repo, ref="main"))

    def check_policy(self, allowed=("42",)):
        policy.authorize(self.repo, self.run, self.pr, list(allowed), "a"*40, self.run["conclusion"])

    def test_trusted(self):
        self.check_policy()

    def test_denied(self):
        for data, key, value in [
            (self.run, "event", "workflow_dispatch"), (self.run, "run_attempt", 2),
            (self.run, "conclusion", "failure"), (self.run, "path", "other.yml"),
            (self.run["triggering_actor"], "id", 43), (self.run["actor"], "id", 43),
            (self.pr["user"], "id", 43), (self.pr["user"], "type", "Bot"),
            (self.pr["head"], "repo", {"id": 2}), (self.pr["base"], "ref", "other"),
            (self.pr["head"], "sha", "c"*40), (self.pr, "merge_commit_sha", "c"*40),
            (self.pr, "state", "closed")
        ]:
            with self.subTest(key=key, value=value):
                old = data[key]
                data[key] = value
                with self.assertRaises(ValueError):
                    self.check_policy()
                data[key] = old

    def test_malformed_allowlist(self):
        for values in ([], [42], ["042"], ["42", ""]):
            with self.assertRaises(ValueError):
                self.check_policy(values)

    def test_manual_feature_preview_requires_matching_commit_and_allowed_actor(self):
        self.run["event"] = "workflow_dispatch"
        policy.authorize(self.repo, self.run, None, ["42"], "b"*40, self.run["conclusion"])
        with self.assertRaises(ValueError):
            policy.authorize(self.repo, self.run, None, ["42"], "c"*40, self.run["conclusion"])
        with self.assertRaises(ValueError):
            policy.authorize(self.repo, self.run, None, ["43"], "b"*40, self.run["conclusion"])
        self.run["head_branch"] = "main"
        with self.assertRaises(ValueError):
            policy.authorize(self.repo, self.run, None, ["42"], "b"*40, self.run["conclusion"])

    def test_signer_can_publish_before_source_job_finishes(self):
        steps = [{"name": name, "conclusion": "success"} for name in (
            "Build and verify debug variant", "Verify APK for signing", "Transfer verified APK to isolated signer")]
        job = {"status": "in_progress", "steps": steps}
        self.assertTrue(policy.verified_input_ready(job))
        steps[-1]["conclusion"] = None
        self.assertFalse(policy.verified_input_ready(job))
        steps[0]["conclusion"] = "failure"
        with self.assertRaises(ValueError):
            policy.verified_input_ready(job)
