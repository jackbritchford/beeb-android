# SPDX-License-Identifier: GPL-3.0-or-later
"""Exercise the Preview cache check without credentials or workflow dispatches."""

import hashlib
import unittest
from unittest.mock import call, patch

import preview_cache as cache


class CacheKeyTest(unittest.TestCase):
    def test_hashes_only_committed_gradle_inputs_in_path_order(self):
        paths = ["settings.gradle.kts", "gradle/wrapper/gradle-wrapper.properties", "gradle/libs.versions.toml",
                 "buildSrc/src/Versions.kt", "app/build.gradle.kts"]
        ignored = ["local.properties", "gradle.properties", "app/src/main/MainActivity.kt"]
        listing = "\0".join(paths + ignored).encode() + b"\0"
        blobs = [name.encode() for name in sorted(paths)]
        expected = hashlib.sha256(b"".join(hashlib.sha256(data).digest() for data in blobs)).hexdigest()
        with patch.object(cache.subprocess, "check_output", side_effect=[listing] + blobs) as git:
            self.assertEqual(cache.cache_key("rev"), "setup-java-Linux-x64-gradle-" + expected)
            self.assertEqual(git.call_args_list[1:], [call(["git", "show", "rev:" + p]) for p in sorted(paths)])


class PreviewCacheTest(unittest.TestCase):
    def setUp(self):
        self.repo = "owner/example"
        self.entries = []
        self.runs = []
        for name, value in (("repository", self.repo), ("cache_key", "current")):
            mock = patch.object(cache, name, return_value=value)
            mock.start()
        self.api = patch.object(cache, "api", side_effect=[
            {"sha": "rev"}, {"actions_caches": self.entries}, {"workflow_runs": self.runs}
        ]).start()
        self.dispatch = patch.object(cache.subprocess, "run").start()
        self.addCleanup(patch.stopall)

    def test_wrong_target_stops_before_api_access(self):
        with self.assertRaises(SystemExit):
            cache.check("other/example", True)
        self.api.assert_not_called()

    def test_miss_is_read_only_by_default(self):
        self.assertEqual(cache.check(self.repo, False), 1)
        self.dispatch.assert_not_called()

    def test_main_hit_skips_even_requested_warmup(self):
        self.entries.append({"key": "current", "ref": "refs/heads/main", "size_in_bytes": 123})
        self.assertEqual(cache.check(self.repo, True), 0)
        self.dispatch.assert_not_called()

    def test_branch_cache_and_stale_key_do_not_cover_main(self):
        self.entries.extend([{"key": "current", "ref": "refs/heads/topic"},
                             {"key": "current-old", "ref": "refs/heads/main"}])
        self.assertEqual(cache.check(self.repo, True), 0)
        self.dispatch.assert_called_once_with(["gh", "workflow", "run", "development-ci.yml", "--repo",
                                               "github.com/owner/example", "--ref", "main", "-f",
                                               "verification=full"], check=True)

    def test_active_build_prevents_duplicate_dispatch(self):
        self.runs.append({"status": "in_progress", "html_url": "fixture"})
        self.assertEqual(cache.check(self.repo, True), 1)
        self.dispatch.assert_not_called()
