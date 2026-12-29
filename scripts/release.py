#!/usr/bin/env python3
"""Stage local release artifacts. Actions verifies the draft independently before publication."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from zipfile import ZipFile
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import Request, urlopen

import speech
import study

REPO = "SadaqueKhanProjects/lantern-android"
PACKAGE = "io.github.lanterncaptions.android"
APK = Path("app/build/outputs/apk/release/app-release.apk")
DEBUG_APK = Path("app/build/outputs/apk/debug/app-debug.apk")
TOOLS = Path(os.getenv("ANDROID_HOME", Path.home() / "Library/Android/sdk")) / "build-tools/36.0.0"
PERMISSIONS = {
    "android.permission." + name for name in (
        "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MEDIA_PROJECTION", "FOREGROUND_SERVICE_MICROPHONE",
        "POST_NOTIFICATIONS", "RECORD_AUDIO", "SYSTEM_ALERT_WINDOW",
    )
}
# Reuse build-time pins without downloading anything, even on the publication runner.
MODEL_HASHES = {
    "assets/speech/silero_vad.onnx": speech.DOWNLOADS[speech.SPEECH / "silero_vad.onnx"][1],
    **{f"assets/speech/{name}": digest for _, _, files in speech.PACKS
       for name, digest in files.items() if not name.endswith(".wav")},
    **{f"assets/study/{pair}/{name}": digest for pair, files in study.MODELS.items()
       for name, _, digest in files},
}
OFFLINE_FILES = {
    "assets/study/words.lex", "assets/study/dialogue.tsv", "assets/study/models.json",
    "lib/arm64-v8a/libsherpa-onnx-jni.so", "lib/arm64-v8a/libfoxlet.so", "lib/arm64-v8a/libc++_shared.so",
    *MODEL_HASHES,
}


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def output(*command):
    return subprocess.check_output(command, text=True).strip()


def version():
    values = dict(line.split("=", 1) for line in Path("version.properties").read_text().splitlines())
    name, code = values["versionName"], values["versionCode"]
    require(re.fullmatch(r"(0|[1-9][0-9]*)(\.(0|[1-9][0-9]*)){2}", name), "Invalid versionName")
    require(re.fullmatch(r"[1-9][0-9]*", code) and int(code) <= 2100000000, "Invalid versionCode")
    return name, code


def check_offline_apk(path, *, debug):
    name, code = version()
    package = PACKAGE + ".debug" if debug else PACKAGE
    if debug:
        name += "-debug"
    info = output(TOOLS / "aapt2", "dump", "badging", path)
    identity = f"package: name='{package}' versionCode='{code}' versionName='{name}'"
    require(info.startswith(identity) and ("application-debuggable" in info) == debug, "Wrong package or build")
    require("native-code: 'arm64-v8a'" in info, "Missing ARM64 libraries")
    permissions = set(re.findall(r"^uses-permission[^:]*: name='([^']+)'", info, re.M))
    permissions.discard(package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    require(permissions == PERMISSIONS, f"Unexpected permissions: {permissions ^ PERMISSIONS}")
    with ZipFile(path) as archive:
        require(not any(n.startswith("assets/bench") or n.endswith((".wav", ".pcm", ".mp4"))
                        for n in archive.namelist()), "Found test media in APK")
        missing = OFFLINE_FILES - {entry.filename for entry in archive.infolist() if entry.file_size}
        require(not missing, f"Missing or empty offline files: {sorted(missing)}")
        # Study.install uses the packaged catalog to decide which files to unpack and verify.
        catalog = json.loads(archive.read("assets/study/models.json"))
        require(set(catalog) == set(study.MODELS), "Unexpected offline translation directions")
        for pair, files in study.MODELS.items():
            expected = {name: digest for name, _, digest in files}
            listed = {name: entry.get("sha256") for name, entry in catalog[pair].items()}
            require(listed == expected, f"Incorrect offline model catalog: {pair}")
        for filename, expected in MODEL_HASHES.items():
            with archive.open(filename) as model:
                require(hashlib.file_digest(model, "sha256").hexdigest() == expected,
                        f"Unexpected model checksum: {filename}")


def check_package(path):
    expected = Path("signing.sha256").read_text().strip().lower().replace(":", "")
    require(re.fullmatch("[0-9a-f]{64}", expected), "Invalid signing.sha256")
    certs = output(TOOLS / "apksigner", "verify", "--print-certs", path)
    actual = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]+)$", certs, re.M)
    require(actual == [expected], "Unexpected signing identity")
    check_offline_apk(path, debug=False)
    # Reject a correctly signed but stale APK. AGP writes this on release builds.
    with ZipFile(path) as archive:
        metadata = archive.read("META-INF/version-control-info.textproto").decode()
        revisions = re.findall(r'^\s*revision: "([a-f0-9]+)"$', metadata, re.M)
        require(revisions == [output("git", "rev-parse", "HEAD")], "APK revision differs from checkout")
    with path.open("rb") as fp:
        return hashlib.file_digest(fp, "sha256").hexdigest()


def api(route, *, method="GET", payload=None, upload=None, download=None):
    token = os.environ.get("GH_TOKEN")
    require(token, "Set GH_TOKEN for GitHub operations")
    host = "uploads" if upload else "api"
    endpoint = f"https://{host}.github.com/repos/{REPO}" + route
    headers = {"Accept": "application/vnd.github+json" if not download else "application/octet-stream"}
    body = json.dumps(payload).encode() if payload is not None else None
    if upload:
        headers["Content-Type"] = "application/octet-stream"
        headers["Content-Length"] = str(os.fstat(upload.fileno()).st_size)
        body = upload
    elif body:
        headers["Content-Type"] = "application/json"
    request = Request(endpoint, body, headers, method=method)
    # A release asset may redirect to storage. Only GitHub receives credentials.
    request.add_unredirected_header("Authorization", "Bearer " + token)
    try:
        with urlopen(request, timeout=600) as response:
            if download:
                with download.open("wb") as sink:
                    shutil.copyfileobj(response, sink, length=1024 * 1024)
            elif response.status != 204:
                return json.load(response)
    except HTTPError as error:
        if method == "GET" and error.code == 404 and route.startswith("/git/ref/tags/"):
            return None
        raise SystemExit(f"GitHub {method} {route}: HTTP {error.code}") from None


def verified_main():
    sha = output("git", "rev-parse", "HEAD")
    require(not output("git", "status", "--porcelain"), "Commit or set aside local changes first")
    require(api("/commits/main")["sha"] == sha, "Checkout differs from remote main")
    merged = [p for p in api(f"/commits/{sha}/pulls")
              if p["merged_at"] and p["merge_commit_sha"] == sha and p["base"]["ref"] == "main"]
    require(len(merged) == 1, "Expected one merged PR at the tip of main")
    head = merged[0]["head"]["sha"]
    tree = api("/commits/" + head)["commit"]["tree"]["sha"]
    require(tree == output("git", "rev-parse", "HEAD^{tree}"), "Merge tree differs from tested PR")
    runs = api(f"/actions/workflows/android.yml/runs?head_sha={head}&event=pull_request&per_page=1")
    run = next(iter(runs["workflow_runs"]), {})
    require(run.get("head_sha") == head and run.get("conclusion") == "success", "Android CI not green")
    jobs = api(f"/commits/{head}/check-runs?per_page=100")
    contexts = api(f"/commits/{head}/status?per_page=100")
    checks, statuses = jobs["check_runs"], contexts["statuses"]
    require(len(checks) == jobs["total_count"] and len(statuses) == contexts["total_count"],
            "Incomplete check results")
    require(any(j["name"] == "verify" and j["conclusion"] == "success" for j in checks)
            and all(j["conclusion"] in ("success", "skipped", "neutral") for j in checks)
            and all(j["state"] == "success" for j in statuses), "PR checks pending or failed")
    print(f"Verified PR #{merged[0]['number']} and {sha}", flush=True)
    return sha


def check_draft(draft, metadata, expected):
    require(draft["draft"] and not draft["prerelease"] and all(
        (draft[key] or "").replace("\r\n", "\n") == value for key, value in metadata.items()
    ), "Draft does not match this release")
    assets = {asset["name"]: asset for asset in draft["assets"]}
    require(len(assets) == len(draft["assets"]) and assets.keys() <= expected, "Unexpected draft assets")
    return assets


def stage(metadata, apk_name, checksum_name):
    digest = check_package(APK)
    candidates = [r for r in api("/releases?per_page=100") if r["tag_name"] == metadata["tag_name"]]
    require(len(candidates) <= 1, "Multiple drafts exist")
    draft = candidates[0] if candidates else api("/releases", method="POST", payload={**metadata, "draft": True})
    assets = check_draft(draft, metadata, {apk_name, checksum_name})
    with tempfile.TemporaryDirectory() as tmp:
        checksum = Path(tmp) / checksum_name
        checksum.write_text(f"{digest}  {apk_name}\n")
        for name, path in [(apk_name, APK), (checksum_name, checksum)]:
            wanted = digest if path == APK else hashlib.sha256(path.read_bytes()).hexdigest()
            if name not in assets:
                print(f"Uploading {name}", flush=True)
                route = f"/releases/{draft['id']}/assets?" + urlencode({"name": name})
                with path.open("rb") as file:
                    assets[name] = api(route, method="POST", upload=file)
            require(assets[name]["state"] == "uploaded" and assets[name]["digest"] == "sha256:" + wanted,
                    f"{name} incomplete or mismatched. Inspect the draft before retrying.")
    print("Verified draft", draft["id"], "APK SHA-256", digest, flush=True)
    return draft["id"]


def publish(release_id, metadata, apk_name, checksum_name):
    path = f"/releases/{release_id}"
    draft = api(path)
    names = {apk_name, checksum_name}
    assets = check_draft(draft, metadata, names)
    require(assets.keys() == names, "Missing release files")
    with tempfile.TemporaryDirectory() as tmp:
        for name, asset in assets.items():
            require(asset["state"] == "uploaded", "Incomplete upload")
            api(f"/releases/assets/{asset['id']}", download=Path(tmp) / name)
        digest = check_package(Path(tmp) / apk_name)
        checksum = (Path(tmp) / checksum_name).read_bytes()
        require(assets[apk_name]["digest"] == "sha256:" + digest
                and assets[checksum_name]["digest"] == "sha256:" + hashlib.sha256(checksum).hexdigest()
                and checksum == f"{digest}  {apk_name}\n".encode(), "APK checksum mismatch")
    require(api("/commits/main")["sha"] == metadata["target_commitish"], "Main moved")
    require(api("/git/ref/tags/" + metadata["tag_name"]) is None, "Tag already exists")
    # Download counters change when we fetch the files. Compare the immutable asset IDs and hashes.
    fresh = check_draft(api(path), metadata, names)
    require(fresh.keys() == names and all(
        fresh[name]["state"] == "uploaded" and fresh[name]["id"] == asset["id"]
        and fresh[name]["digest"] == asset["digest"] for name, asset in assets.items()
    ), "Draft changed during verification")
    release = api(path, method="PATCH", payload={"draft": False})
    require(not release["draft"] and api("/commits/" + metadata["tag_name"])["sha"] == metadata["target_commitish"],
            "Published tag verification failed")
    print(release["html_url"], "APK SHA-256", digest)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--check-debug", action="store_true", help="Check the assembled debug APK offline")
    mode.add_argument("--check", action="store_true", help="Check only the signed APK, offline")
    mode.add_argument("--dispatch", action="store_true", help="Start publication after staging")
    mode.add_argument("--publish", type=int, metavar="DRAFT_ID", help="Re-verify and publish an existing draft")
    args = parser.parse_args()
    if args.check_debug:
        check_offline_apk(DEBUG_APK, debug=True)
        print("Verified debug APK permissions, offline models and language assets")
        return
    if args.check:
        print("APK SHA-256", check_package(APK))
        return
    if args.publish is None:
        require(output("git", "branch", "--show-current") == "main", "Switch to main first")
    else:
        require(args.publish > 0, "Expected a positive draft ID")
    sha = verified_main()
    name, _ = version()
    tag = "v" + name
    require(api("/git/ref/tags/" + tag) is None, "Existing tag must never be replaced")
    metadata = {"tag_name": tag, "target_commitish": sha, "name": "Lantern for Android " + name,
                "body": Path("RELEASE.md").read_text().strip()}
    apk = f"Lantern-{name}.apk"
    checksum = apk + ".sha256"
    if args.publish is not None:
        publish(args.publish, metadata, apk, checksum)
    else:
        release_id = stage(metadata, apk, checksum)
        if args.dispatch:
            api("/actions/workflows/publish.yml/dispatches", method="POST",
                payload={"ref": "main", "inputs": {"release_id": str(release_id)}})


if __name__ == "__main__":
    main()
