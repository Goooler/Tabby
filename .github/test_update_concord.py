import json
import tempfile
import unittest
from hashlib import sha256
from pathlib import Path
from unittest.mock import patch

import update_concord as updater


class UpdateTest(unittest.TestCase):
    def setUp(self):
        root = tempfile.TemporaryDirectory()
        self.addCleanup(root.cleanup)
        catalog = Path(root.name, "versions.toml")
        sums = Path(root.name, "SHA256SUMS")
        catalog.write_text('[versions]\nconcord = "android-v0.1.0+3"\nother = "1"\n')
        sums.write_bytes(updater.SUMS.read_bytes())
        self.before = sums.read_bytes()
        self.pins = patch.multiple(updater, CATALOG=catalog, SUMS=sums)
        self.pins.start()
        self.addCleanup(self.pins.stop)

    def changed(self, name):
        digest = updater.hashes(self.before)[name].encode()
        return self.before.replace(digest, sha256(b"new asset").hexdigest().encode())

    def test_update_and_repeat(self):
        data = self.changed("concord-android-arm64-v8a.zip")
        tag = "android-v0.1.0+10"
        updater.update(tag, data)
        self.assertEqual(updater.SUMS.read_bytes(), self.before)
        updater.update(tag, data, apply=True)
        updater.update(tag, data, apply=True)
        self.assertEqual(updater.SUMS.read_bytes(), data)
        self.assertEqual(updater.CATALOG.read_text(), f'[versions]\nconcord = "{tag}"\nother = "1"\n')

    def test_refuse_unreviewed_changes(self):
        for tag, data in [
            ("android-v0.1.0+2", self.before),
            ("android-v0.2.0-rc1", self.before),
            ("android-v0.1.0+3", self.changed("concord-android-x86_64.zip")),
            ("android-v0.2.0", self.changed("concord.h")),
            ("android-v0.2.0", self.changed("api.json")),
            ("android-v0.2.0", self.before * 2),
            ("android-v0.2.0", self.before.split(b"\n", 1)[1]),
        ]:
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                updater.update(tag, data, apply=True)
            self.assertEqual(updater.SUMS.read_bytes(), self.before)
            self.assertIn("android-v0.1.0+3", updater.CATALOG.read_text())

    def test_match_release_asset_digests(self):
        assets = updater.hashes(self.before)
        assets["SHA256SUMS"] = sha256(self.before).hexdigest()
        release = dict(tag_name="android-v0.1.0+3", draft=False, prerelease=False)
        for name in [None, *assets]:
            release["assets"] = [
                dict(name=key, digest="sha256:" + value) for key, value in assets.items() if key != name
            ]
            with patch("subprocess.check_output", side_effect=[json.dumps(release), self.before]):
                if name is None:
                    self.assertEqual(updater.latest(), (release["tag_name"], self.before))
                else:
                    with self.assertRaises(ValueError):
                        updater.latest()


if __name__ == "__main__":
    unittest.main()
