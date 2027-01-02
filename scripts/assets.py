"""Fetch pinned build inputs without replacing a local file until the new bytes verify."""
from hashlib import file_digest
from pathlib import Path
from shutil import copyfile
import subprocess
from tempfile import TemporaryDirectory


def matches(path, expected):
    if not path.is_file():
        return False
    with path.open("rb") as source:
        return file_digest(source, "sha256").hexdigest() == expected


def fetch(target, url, expected, *, cache=None, timeout=420):
    if matches(target, expected):
        return target

    target.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=target.parent) as scratch:
        pending = Path(scratch) / target.name
        if cache and matches(cache / target.name, expected):
            copyfile(cache / target.name, pending)
        else:
            print("Fetching", target.name, flush=True)
            subprocess.run(["curl", "--proto", "=https", "-fsSL", "--retry", "3",
                            "--connect-timeout", "30", "--max-time", str(timeout),
                            "--output", str(pending), url], check=True)
        if not matches(pending, expected):
            raise SystemExit(f"Unexpected checksum for {target.name}")
        pending.replace(target)
    return target
