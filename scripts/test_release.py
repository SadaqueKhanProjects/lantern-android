"""Exercise release gates offline. These tests never talk to GitHub or use a signing key."""
from contextlib import chdir
from hashlib import sha256
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile
from unittest.mock import patch

import assets
import release


def write_apk(path, overrides=None):
    files = dict.fromkeys(release.OFFLINE_FILES, b"fixture")
    files["assets/study/models.json"] = json.dumps({
        pair: {name: {"sha256": digest} for name, _, digest in models}
        for pair, models in release.study.MODELS.items()
    })
    files.update(overrides or {})
    with ZipFile(path, "w") as archive:
        archive.writestr("META-INF/version-control-info.textproto", '  revision: "abcdef"')
        for name, content in files.items():
            if content is not None:
                archive.writestr(name, content)


FIXTURE_HASHES = dict.fromkeys(release.MODEL_HASHES, sha256(b"fixture").hexdigest())


class BuildInputTest(unittest.TestCase):
    def test_version_uses_the_same_canonical_decimal_format_for_build_and_release(self):
        with TemporaryDirectory() as tmp, chdir(tmp):
            path = Path("version.properties")
            path.write_text("versionName=1.20.0\nversionCode=2100000000\n")
            self.assertEqual(release.version(), ("1.20.0", "2100000000"))
            for name, code in [("01.2.3", "1"), ("1.2", "1"), ("1.2.3", "01"),
                               ("1.2.3", "+1"), ("1.2.3", "0"), ("1.2.3", "2100000001")]:
                with self.subTest(name=name, code=code), self.assertRaises(SystemExit):
                    path.write_text(f"versionName={name}\nversionCode={code}\n")
                    release.version()

    def test_reuse_only_verified_inputs_and_preserve_destination_on_failure(self):
        digest = sha256(b"valid").hexdigest()
        with TemporaryDirectory() as tmp, patch.object(assets.subprocess, "run") as curl:
            cache = Path(tmp)
            target = cache / "output" / "model"
            cached = cache / target.name
            cached.write_bytes(b"valid")
            url = "https://example.invalid/model"
            assets.fetch(target, url, digest, cache=cache)
            cached.unlink()
            assets.fetch(target, url, digest)
            curl.assert_not_called()
            self.assertEqual(target.read_bytes(), b"valid")

            cached.write_bytes(b"wrong")
            target.write_bytes(b"previous")

            def corrupt_download(command, check):
                Path(command[command.index("--output") + 1]).write_bytes(b"truncated")

            curl.side_effect = corrupt_download
            with self.assertRaisesRegex(SystemExit, "Unexpected checksum"):
                assets.fetch(target, url, digest, cache=cache)
            curl.assert_called_once()
            self.assertEqual(target.read_bytes(), b"previous")
            self.assertEqual(list(target.parent.iterdir()), [target])


class ReleaseTest(unittest.TestCase):
    def test_only_publish_for_a_successfully_tested_merge_tree(self):
        pr = {"merged_at": "today", "merge_commit_sha": "abc", "base": {"ref": "main"},
              "head": {"sha": "def"}, "number": 1}
        for tree, result in [("tested", "success"), ("other", "success"), ("tested", "failure")]:
            responses = [
                {"sha": "abc"}, [pr], {"commit": {"tree": {"sha": tree}}},
                {"workflow_runs": [{"head_sha": "def", "conclusion": result}]},
                {"total_count": 1, "check_runs": [{"name": "verify", "conclusion": "success"}]},
                {"total_count": 0, "statuses": []},
            ]
            with patch.object(release, "api", side_effect=responses), \
                    patch.object(release, "output", side_effect=["abc", "", "tested"]):
                if tree == "tested" and result == "success":
                    self.assertEqual(release.verified_main(), "abc")
                else:
                    with self.assertRaises(SystemExit):
                        release.verified_main()

    def test_retry_only_resumes_matching_draft(self):
        metadata = {"tag_name": "v0.1.0", "target_commitish": "abc"}
        digest = sha256(b"apk").hexdigest()
        checksum = sha256(f"{digest}  app.apk\n".encode()).hexdigest()
        assets = [{"name": name, "state": "uploaded", "digest": "sha256:" + value}
                  for name, value in [("app.apk", digest), ("app.apk.sha256", checksum)]]
        draft = {**metadata, "id": 42, "draft": True, "prerelease": False, "assets": assets}
        with patch.object(release, "api", return_value=[draft]) as api, \
                patch.object(release, "check_package", return_value=digest):
            self.assertEqual(release.stage(metadata, "app.apk", "app.apk.sha256"), 42)
            assets[0]["digest"] = "mismatch"
            with self.assertRaises(SystemExit):
                release.stage(metadata, "app.apk", "app.apk.sha256")
            self.assertEqual(api.call_count, 2)
            self.assertTrue(all(not call.kwargs for call in api.call_args_list))

    @patch.object(release, "MODEL_HASHES", FIXTURE_HASHES)
    def test_apk_identity_permissions_and_signer(self):
        cert = "Signer #1 certificate SHA-256 digest: " + "d" * 64
        info = f"package: name='{release.PACKAGE}' versionCode='1' versionName='0.1.0'\n"
        info += "native-code: 'arm64-v8a'\n"
        info += "".join(f"uses-permission: name='{p}'\n" for p in release.PERMISSIONS)
        with TemporaryDirectory() as tmp, chdir(tmp), patch.object(release, "output") as tool:
            Path("version.properties").write_text("versionName=0.1.0\nversionCode=1\n")
            Path("signing.sha256").write_text("d" * 64)
            apk = Path("app.apk")
            write_apk(apk)
            tool.side_effect = [cert, info, "abcdef"]
            self.assertEqual(release.check_package(apk), sha256(apk.read_bytes()).hexdigest())
            for result in [
                [cert, info, "123456"],
                [cert.replace("dd", "ee")],
                [cert, info.replace("0.1.0", "0.1.1")],
                [cert, info.replace(release.PACKAGE, "example")],
                [cert, info + "application-debuggable\n"],
                [cert, info + "uses-permission: name='android.permission.INTERNET'\n"],
            ]:
                with self.subTest(result=result), self.assertRaises(SystemExit):
                    tool.side_effect = result
                    release.check_package(apk)

    @patch.object(release, "MODEL_HASHES", FIXTURE_HASHES)
    def test_debug_apk_requires_offline_payload(self):
        info = f"package: name='{release.PACKAGE}.debug' versionCode='1' versionName='0.1.0-debug'\n"
        info += "application-debuggable\nnative-code: 'arm64-v8a'\n"
        info += "".join(f"uses-permission: name='{p}'\n" for p in release.PERMISSIONS)
        with TemporaryDirectory() as tmp, patch.object(release, "version", return_value=("0.1.0", "1")), \
                patch.object(release, "output", return_value=info) as tool:
            apk = Path(tmp) / "app-debug.apk"
            write_apk(apk)
            release.check_offline_apk(apk, debug=True)
            empty_pairs = json.dumps(dict.fromkeys(release.study.MODELS, {}))
            for name, content, error in [
                ("assets/study/words.lex", b"", "Missing or empty"),
                ("assets/study/models.json", b"{}", "Unexpected offline translation directions"),
                ("assets/study/models.json", empty_pairs, "Incorrect offline model catalog"),
                ("assets/study/ko-en/vocab.koen.spm", None, "Missing or empty"),
                ("assets/speech/encoder.int8.onnx", b"truncated", "Unexpected model checksum"),
            ]:
                with self.subTest(name=name), self.assertRaisesRegex(SystemExit, error):
                    write_apk(apk, {name: content})
                    release.check_offline_apk(apk, debug=True)
            tool.return_value = info + "uses-permission: name='android.permission.INTERNET'\n"
            with self.assertRaisesRegex(SystemExit, "Unexpected permissions"):
                release.check_offline_apk(apk, debug=True)

    def test_publish_verifies_assets_and_rejects_replacement(self):
        apk = "Lantern-0.1.0.apk"
        checksum = apk + ".sha256"
        metadata = {"target_commitish": "abc", "tag_name": "v0.1.0"}
        digest = sha256(b"apk").hexdigest()
        files = [b"apk", f"{digest}  {apk}\n".encode()]
        assets = [{"name": name, "id": i, "state": "uploaded", "digest": "sha256:" + sha256(files[i]).hexdigest()}
                  for i, name in enumerate([apk, checksum])]
        draft = {**metadata, "assets": assets, "draft": True, "prerelease": False}
        for replaced in (True, False):
            published = []
            reads = 0

            def fake_api(route, method="GET", download=None, **kwargs):
                nonlocal reads
                if download:
                    download.write_bytes(files[int(route.split("/")[-1])])
                elif method == "PATCH":
                    published.append(kwargs["payload"])
                    return {"draft": False, "html_url": "example"}
                elif route == "/releases/42":
                    reads += 1
                    change = int(replaced and reads == 2)
                    return dict(draft, assets=[dict(a, id=a["id"] + change, download_count=reads) for a in assets])
                elif route.startswith("/commits/"):
                    return {"sha": "abc"}
                else:
                    self.assertEqual(route, "/git/ref/tags/v0.1.0")

            with patch.object(release, "api", fake_api), patch.object(release, "check_package", return_value=digest):
                if replaced:
                    with self.assertRaisesRegex(SystemExit, "Draft changed"):
                        release.publish(42, metadata, apk, checksum)
                    self.assertEqual(published, [])
                else:
                    release.publish(42, metadata, apk, checksum)
                    self.assertEqual(published, [{"draft": False}])


if __name__ == "__main__":
    unittest.main()
