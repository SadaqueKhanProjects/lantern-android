"""Fail fast on an accidental network permission, checked-in capture or invalid version."""
from pathlib import Path
import re
import subprocess
from xml.etree import ElementTree


def version():
    values = dict(line.split("=", 1) for line in Path("version.properties").read_text().splitlines())
    name, code = values["versionName"], values["versionCode"]
    if not re.fullmatch(r"(0|[1-9][0-9]*)(\.(0|[1-9][0-9]*)){2}", name):
        raise SystemExit("Invalid versionName")
    if not re.fullmatch(r"[1-9][0-9]{0,9}", code) or int(code) > 2100000000:
        raise SystemExit("Invalid versionCode")
    return name, code


if __name__ == "__main__":
    android = "{http://schemas.android.com/apk/res/android}"
    manifest = ElementTree.parse("app/src/main/AndroidManifest.xml")
    permissions = {p.get(android + "name") for p in manifest.findall("uses-permission")}
    if "android.permission.INTERNET" in permissions:
        raise SystemExit("Lantern is offline")
    name, code = version()
    for path in subprocess.check_output(["git", "ls-files", "-z"], text=True).split("\0"):
        if re.search(r"(^|/)(\.signing|captures|generated)(/|$)|\.(apk|p12|jks|pcm|mp4|wav|keystore)$", path, re.I):
            raise SystemExit("Local asset in Git: " + path)
    print("Lantern", name, "build", code)
