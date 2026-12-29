#!/usr/bin/env python3
"""Prepare verified speech assets from the repository root. No runtime downloads."""
from hashlib import sha256
from io import BytesIO
from pathlib import Path
from shutil import copyfileobj
import subprocess
import tarfile
from tempfile import TemporaryDirectory
import wave

OUT = Path("generated")
SPEECH = OUT / "assets/speech"
NOTICES = SPEECH / "licenses"
FIXTURE = OUT / "fixtures/bilingual.pcm"
GITHUB = "https://github.com/k2-fsa/sherpa-onnx/releases/download/"
RAW = "https://raw.githubusercontent.com/"
ORT = RAW + "microsoft/onnxruntime/v1.28.2/"

DOWNLOADS = {
    OUT / "libs/sherpa.aar": (
        GITHUB + "v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar",
        "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"),
    SPEECH / "silero_vad.onnx": (
        GITHUB + "asr-models/silero_vad.onnx",
        "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"),
    NOTICES / "Silero-MIT.txt": (
        RAW + "snakers4/silero-vad/caddb3b7ce1dee88a14d5621a0e9a8fdeb2c2c48/LICENSE",
        "2e63e9a38b6e8fc0c7bc37ce174caca1862870856c6daf5697cfb785e925520b"),
    NOTICES / "Whisper-MIT.txt": (
        RAW + "openai/whisper/6e3be77e1a105e59086e3e21ff5f609fd6fa89a5/LICENSE",
        "b5d65a59060e68c4ff940e1eddfa6f94b2d68fdf58ed7f4dd57721c997e35e9d"),
    NOTICES / "Apache-2.0.txt": (
        RAW + "k2-fsa/sherpa-onnx/v2.0.4/LICENSE",
        "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"),
    NOTICES / "ONNX-Runtime.txt": (
        ORT + "LICENSE",
        "2f07c72751aed99790b8a4869cf2311df85a860b22ded05fa22803587a48922c"),
    NOTICES / "ONNX-ThirdPartyNotices.txt": (
        ORT + "ThirdPartyNotices.txt",
        "0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2"),
}
X_ASR = "sherpa-onnx-x-asr-960ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05"
WHISPER = "sherpa-onnx-whisper-small"
PACKS = [
    (X_ASR, "0a92b798bd6801c333c7ce8aebf5ba769bfe7f3f3511699a67837b2288428603", {
        "encoder.int8.onnx": "017e3cf23097302dbc57ebd72cf4a209cf55c367920669e2d9ce9c0381a96ddd",
        "decoder.onnx": "a1cbc9eac2d5e3fb6617a218c67ad6daaa7f4e0fd225f08b2c22ab0413c8c257",
        "joiner.int8.onnx": "aedb7fa697b2ab43f20499826fff7c997eea7d67db77be97769aeeeb726e63b3",
        "tokens.txt": "b818a60878b9aae978cbb8ad594acbd403d76d1af2e31ef4197c84e2dbdba27c",
        "test_wavs/0.wav": "237ee4752b8a1fb41c6284ae94f2d7baf9a1fc8f28c26d3409c69e86cecbade1",
    }),
    (WHISPER, "486a46afbb7ba798507190ffe02fea2dd726049af212e774537efac6afb210a6", {
        "small-encoder.int8.onnx": "4cbe7b22fa9026b843b60a68640c747de05bafb1a11b57edc0e66c232d9f33a9",
        "small-decoder.int8.onnx": "acad50b5c782696e91b55914cc5ab4f756f1532f76e22aa6fc615f39fb69a8ee",
        "small-tokens.txt": "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
    }),
]
CREDITS = """Lantern's offline speech components

Apache License 2.0
sherpa-onnx v2.0.4 by k2-fsa contributors, https://github.com/k2-fsa/sherpa-onnx
X-ASR Chinese-English (960 ms, int8), https://huggingface.co/GilgameshWind/X-ASR-zh-en

MIT License
Whisper Small multilingual (int8), https://github.com/openai/whisper
Silero VAD, https://github.com/snakers4/silero-vad
ONNX Runtime, https://github.com/microsoft/onnxruntime

Model archives distributed by k2-fsa
https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models
"""


def matches(path, expected):
    if not path.is_file():
        return False
    digest = sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest() == expected


def fetch(url, path, digest):
    if matches(path, digest):
        return
    print("Fetching", path.name, flush=True)
    path.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=OUT) as scratch:
        part = Path(scratch) / "part"
        subprocess.run(["curl", "--proto", "=https", "-fsSL", "--retry", "3",
                        "--connect-timeout", "30", "--max-time", "420",
                        "--output", str(part), url], check=True)
        if not matches(part, digest):
            raise SystemExit(f"Unexpected checksum for {url}")
        part.replace(path)


def unpack(pack, digest, files):
    selected = {f"{pack}/{name}": (FIXTURE if name.endswith(".wav") else SPEECH / name, sha)
                for name, sha in files.items()}
    if all(matches(path, sha) for path, sha in selected.values()):
        return
    with TemporaryDirectory(dir=OUT) as scratch:
        archive = Path(scratch) / (pack + ".tar.bz2")
        fetch(GITHUB + "asr-models/" + archive.name, archive, digest)
        # Only regular allowlisted members. The sample is for the test APK alone.
        with tarfile.open(archive, "r|bz2") as tar:
            for member in tar:
                if member.name not in selected or not member.isfile():
                    continue
                dest, expected = selected.pop(member.name)
                temp = Path(scratch) / dest.name
                with tar.extractfile(member) as stream, temp.open("wb") as sink:
                    if dest == FIXTURE:
                        with wave.open(BytesIO(stream.read())) as wav:
                            sink.write(wav.readframes(wav.getnframes()))
                    else:
                        copyfileobj(stream, sink)
                if not matches(temp, expected):
                    raise SystemExit(f"Unexpected checksum for {dest}")
                dest.parent.mkdir(parents=True, exist_ok=True)
                temp.replace(dest)
                if not selected:
                    break
        if selected:
            raise SystemExit(f"Missing files in {pack}: {list(selected)}")


if __name__ == "__main__":
    NOTICES.mkdir(parents=True, exist_ok=True)
    for dest, (url, digest) in DOWNLOADS.items():
        fetch(url, dest, digest)
    for pack in PACKS:
        unpack(*pack)
    (NOTICES / "NOTICE.txt").write_text(CREDITS, encoding="utf-8")
    print("Verified local speech models, runtime and bilingual test sample")
