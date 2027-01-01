# SPDX-License-Identifier: GPL-3.0-or-later
import hashlib
import importlib.util
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

spec = importlib.util.spec_from_file_location("apk", Path(__file__).with_name("development-apk.py"))
apk = importlib.util.module_from_spec(spec)
spec.loader.exec_module(apk)


class DownloadTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.directory = Path(temp.name)
        self.file = self.directory / "Beeb-debug-example.apk"
        self.file.write_bytes(b"fixture")
        digest = hashlib.sha256(self.file.read_bytes()).hexdigest()
        self.file.with_suffix(".apk.sha256").write_text(f"{digest}  {self.file.name}\n")
        self.event = {"pull_request": {"number": 12, "head": {"sha": "b"*40}}}
        self.metadata = dict(signing="persistent", commit="a"*40, testedMergeCommit="a"*40,
                             headCommit="b"*40, pullRequest=12, verification="full",
                             apk=self.file.name, apkSha256=digest, certificateSha256="d"*64)

    def receive(self, **changes):
        (self.directory / "metadata.json").write_text(json.dumps(dict(self.metadata, **changes)))
        return apk.received_apk(self.directory, "a"*40, self.event, "full")

    def test_matching_bundle(self):
        self.assertEqual(self.receive(), (self.file, "d"*64))

    def test_reject_other_build(self):
        for key, value in dict(signing="ephemeral", commit="c"*40, testedMergeCommit="c"*40,
                               headCommit="c"*40, pullRequest=13, verification="apk-only",
                               apk="other.apk", apkSha256="c"*64).items():
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.receive(**{key: value})

    def test_reject_modified_or_duplicate_apk(self):
        self.file.write_bytes(b"modified")
        with self.assertRaises(ValueError):
            self.receive()
        self.file.write_bytes(b"fixture")
        (self.directory / "extra.apk").write_bytes(b"fixture")
        with self.assertRaises(ValueError):
            self.receive()

    def test_reject_wrong_checksum_file(self):
        self.file.with_suffix(".apk.sha256").write_text("bad")
        with self.assertRaises(ValueError):
            self.receive()
