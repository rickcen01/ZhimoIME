"""Exercise immutable release verification without credentials or network access."""
import gzip
import hashlib
import io
import json
from pathlib import Path
import sqlite3
import tempfile
import unittest
from unittest.mock import patch

import publish_extended_lexicon as pub


class PublishChecks(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        root = Path(self.temp.name)
        db = root / "source.db"
        connection = sqlite3.connect(db)
        connection.execute("CREATE TABLE dict(word TEXT)")
        connection.close()
        plain = db.read_bytes()
        packed = gzip.compress(plain, mtime=0)
        parts = [packed[:37], packed[37:]]
        directory = root / "extended-lexicon"
        directory.mkdir()
        self.paths = []
        for i, data in enumerate(parts):
            path = directory / f"part-{i:03d}"
            path.write_bytes(data)
            self.paths.append(path)
        sha = lambda data: hashlib.sha256(data).hexdigest()
        self.m = dict(schema=1, version=1000, entries=1, uniqueWords=1, sourceCommit="a" * 40,
                      bytes=len(packed), sha256=sha(packed), expandedBytes=len(plain), expandedSha256=sha(plain),
                      parts=[dict(bytes=len(data), sha256=sha(data)) for data in parts])
        self.manifest = root / "extended-lexicon.json"
        self.save()

    def save(self):
        self.manifest.write_text(json.dumps(self.m), encoding="utf-8")

    def test_local_split_stream(self):
        self.assertEqual(pub.validate(self.manifest), (self.m, self.paths))
        self.paths[1].write_bytes(self.paths[1].read_bytes()[::-1])
        with self.assertRaisesRegex(ValueError, "Corrupt local part"):
            pub.validate(self.manifest)

    def test_expanded_digest_and_length(self):
        self.m["expandedSha256"] = "0" * 64
        self.save()
        with self.assertRaisesRegex(ValueError, "SQLite payload"):
            pub.validate(self.manifest)
        self.m["expandedBytes"] = 1
        self.save()
        with self.assertRaisesRegex(ValueError, "exceeds declared size"):
            pub.validate(self.manifest)

    def test_github_existing_parts(self):
        tag = "lexicon-1000"
        release = dict(id=5, tag_name=tag, prerelease=True, draft=False)
        assets = [dict(name=p.name, size=part["bytes"], state="uploaded", digest="sha256:" + part["sha256"])
                  for p, part in zip(self.paths, self.m["parts"])]
        for conflict in (False, True):
            if conflict:
                assets[-1]["digest"] = "sha256:" + "0"*64
            with patch.object(pub, "github_token", return_value="unused"), patch.object(pub, "api", side_effect=[release, assets]) as api:
                if conflict:
                    with self.assertRaisesRegex(ValueError, "Conflicting immutable"):
                        pub.github(self.m, self.paths, tag)
                else:
                    pub.github(self.m, self.paths, tag)
                self.assertEqual(len(api.call_args_list), 2)
                self.assertTrue(all(len(call.args) == 2 for call in api.call_args_list))

    def test_gitlab_tag_is_immutable(self):
        for identical in (True, False):
            commit = "c" * 40
            existing = commit if identical else "a" * 40
            with patch.object(pub, "git", side_effect=["b" * 40, "b" * 40, "d"*40, commit, existing + "\trefs/tags/lexicon-1000"]) as git:
                if identical:
                    pub.gitlab(self.m, self.paths, "lexicon-1000")
                else:
                    with self.assertRaisesRegex(ValueError, "already exists"):
                        pub.gitlab(self.m, self.paths, "lexicon-1000")
                self.assertFalse(any("push" in call.args for call in git.call_args_list))

    def test_public_bytes_must_match(self):
        reply = io.BytesIO(b"x" * self.m["parts"][0]["bytes"])
        reply.status = 200
        with patch.object(pub.opener, "open", return_value=reply) as transport:
            with self.assertRaisesRegex(ValueError, "Public bytes differ"):
                pub.verify_remote(self.m, self.paths, "lexicon-1000", "gitlab")
            self.assertNotIn("Authorization", transport.call_args.args[0].headers)


if __name__ == "__main__":
    unittest.main()
