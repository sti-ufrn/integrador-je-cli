"""Confere preparação, retomada e publicação usando uma release em memória."""

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "scripts"))
import publish

TAG = "v1.0.0"
SHA = "a" * 40
BASE = "integrador-je-cli-1.0.0"


class PublicationTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.out = self.root / "target"
        self.out.mkdir()
        (self.root / "pom.xml").write_text(f"<project><scm><url>{publish.URL}</url></scm></project>")
        (self.root / "README.md").write_text("Guia\n<!-- release:start -->\n<!-- release:end -->")
        for obj, key, value in (
            (publish, "ROOT", self.root),
            (publish.dist, "OUT", self.out),
            (publish.dist, "VERSION", "1.0.0"),
            (publish.dist, "BASE", BASE),
        ):
            self.start(patch.object(obj, key, value))
        self.start(patch.dict(os.environ, {"GITHUB_OUTPUT": str(self.root / "outputs")}))
        self.start(patch.object(publish, "output", side_effect=self.command))
        self.start(patch.object(subprocess, "run", side_effect=self.package))
        self.release = None
        self.files = {}
        self.interrupt = None
        self.main_sha = SHA
        self.run_action("prepare")
        with zipfile.ZipFile(self.out / (BASE + ".zip"), "w") as z:
            z.writestr(publish.dist.APP + "/bom.json", '{"bomFormat":"CycloneDX"}')

    def start(self, mock):
        self.addCleanup(mock.stop)
        return mock.start()

    def run_action(self, name, tag=TAG):
        with patch.object(sys, "argv", ["publish.py", name, tag]):
            publish.main()

    def package(self, args, check):
        p = self.out / f"{BASE}-{args[-1]}-jre25.zip"
        p.write_bytes((self.out / (BASE + ".zip")).read_bytes() + args[-1].encode())
        p.with_suffix(".zip.sha256").write_text(publish.dist.digest(p) + "  " + p.name + "\n")

    def command(self, *args):
        if args[:2] == ("git", "rev-parse"):
            return SHA
        if args[:2] == ("git", "status"):
            return ""
        if args[:2] == ("git", "ls-remote"):
            return f"{self.main_sha}\trefs/heads/main\n{SHA}\trefs/tags/{TAG}"
        if args[:2] == ("gh", "api"):
            if "--paginate" in args:
                return json.dumps([[self.release]] if self.release else [[]])
            self.assertIn("draft=false", args)
            self.release["draft"] = False
            return json.dumps(self.release)
        if args[:3] == ("gh", "release", "create"):
            self.release = {
                "id": 8,
                "tag_name": TAG,
                "target_commitish": SHA,
                "assets": [],
                "draft": True,
                "prerelease": False,
                "body": args[-1],
            }
        elif args[:3] == ("gh", "release", "edit"):
            self.release["body"] = args[-1]
        elif args[:3] == ("gh", "release", "download"):
            name = args[args.index("--pattern") + 1]
            (Path(args[-1]) / name).write_bytes(self.files[name])
        elif args[:3] == ("gh", "release", "upload"):
            path = Path(args[4])
            if path.name == self.interrupt:
                raise subprocess.CalledProcessError(1, args)
            self.assertNotIn(path.name, self.files)
            self.files[path.name] = path.read_bytes()
            self.release["assets"].append(
                {"name": path.name, "state": "uploaded", "digest": "sha256:" + publish.dist.digest(path)}
            )
        else:
            self.fail(str(args))
        return ""

    def test_interrupted_upload_resumes_from_draft_with_approved_bytes(self):
        self.interrupt = "bom.json"
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_action("stage")
        self.assertEqual(set(self.files), {BASE + ".zip"})
        self.interrupt = None
        (self.out / (BASE + ".zip")).write_bytes(b"outro build")
        self.run_action("stage")
        expected = {n: hashlib.sha256(v).hexdigest() for n, v in self.files.items()}
        self.assertEqual(set(expected), publish.names())
        with patch.dict(os.environ, {"APPROVED_DIGESTS": json.dumps(expected)}):
            self.run_action("finish")
        self.assertFalse(self.release["draft"])
        with self.assertRaises(ValueError):
            self.run_action("stage")

    def test_empty_draft_can_resume_with_a_new_approved_build(self):
        self.interrupt = BASE + ".zip"
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_action("stage")
        self.assertFalse(self.files)
        with zipfile.ZipFile(self.out / (BASE + ".zip"), "a") as archive:
            archive.writestr("integrador-je-cli/README.md", "exemplo")
        self.interrupt = None
        self.run_action("stage")
        self.assertEqual(set(self.files), publish.names())

    def test_wrong_tag_snapshot_stale_readme_and_divergent_main_are_blocked(self):
        for tag in ("v2.0.0", "v1.0.0-SNAPSHOT"):
            with self.assertRaises(ValueError):
                self.run_action("stage", tag)
        self.main_sha = "b" * 40
        with self.assertRaisesRegex(ValueError, "mesmo commit"):
            self.run_action("check")
        (self.root / "README.md").write_text("<!-- release:start -->\n<!-- release:end -->")
        with self.assertRaisesRegex(ValueError, "links"):
            self.run_action("stage")
        self.assertIsNone(self.release)

    def test_changed_asset_or_incomplete_native_approval_cannot_publish(self):
        self.run_action("stage")
        approved = publish.assets(self.release)
        with patch.dict(os.environ, {"APPROVED_DIGESTS": "{}"}), self.assertRaises(ValueError):
            self.run_action("finish")
        self.release["assets"][0]["digest"] = "sha256:" + "0" * 64
        with (
            patch.dict(os.environ, {"APPROVED_DIGESTS": json.dumps(approved)}),
            self.assertRaises(ValueError),
        ):
            self.run_action("finish")
        with self.assertRaisesRegex(ValueError, "Checksum"):
            self.run_action("stage")
        self.assertTrue(self.release["draft"])
