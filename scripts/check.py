"""Fail fast on an accidental network permission, checked-in capture or invalid version."""
import pathlib
import re
import subprocess
from xml.etree import ElementTree

android = "{http://schemas.android.com/apk/res/android}"
manifest = ElementTree.parse("app/src/main/AndroidManifest.xml")
permissions = {p.get(android + "name") for p in manifest.findall("uses-permission")}
if "android.permission.INTERNET" in permissions:
    raise SystemExit("Lantern is offline")
values = dict(line.split("=", 1) for line in pathlib.Path("version.properties").read_text().splitlines())
if not re.fullmatch(r"(0|[1-9]\d*)(\.(0|[1-9]\d*)){2}", values["versionName"]):
    raise SystemExit("Expected a semantic version")
if not 1 <= int(values["versionCode"]) <= 2100000000:
    raise SystemExit("Invalid Android build")
for name in subprocess.check_output(["git", "ls-files", "-z"], text=True).split("\0"):
    if re.search(r"(^|/)(\.signing|captures|generated)(/|$)|\.(apk|p12|jks|pcm|mp4|wav|keystore)$", name, re.I):
        raise SystemExit("Local asset in Git: " + name)
print("Lantern", values["versionName"], "build", values["versionCode"])
