#!/usr/bin/env python3
"""Build the offline translation and dictionary assets. Run from the repository root."""
import ast
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import tempfile
import unicodedata

ROOT = Path("generated")
ASSETS = ROOT / "assets/study"
CACHE = ROOT / "study-cache"
JIEBA = "https://raw.githubusercontent.com/fxsjy/jieba/67fa2e36e72f69d9134b8a1037b83fbb070b9775/"
CEDICT = ("https://raw.githubusercontent.com/rhcarvalho/cedict/"
          "bf677066d31a49ecc65cedc85e6707a8b0fe41c7/cedict_1_0_ts_utf-8_mdbg.txt")
CDN = "https://firefox-settings-attachments.cdn.mozilla.net/main-workspace/translations-models/"
FOXLET = "https://github.com/yinvoke/foxlet-translate/releases/download/v0.5.0/foxlet-v0.5.0.aar"
LANTERN = ("https://raw.githubusercontent.com/SadaqueKhanProjects/lantern-captions/"
           "eb5cf42cd3eee90a835c0bc901a9c50f166a3a55/engine/conversation.py")
# Mozilla's translation packs, also pinned in Foxlet.
MODELS = {
    "ko-en": [
        ("lex.50.50.koen.s2t.bin", "66a51334-41dd-4f08-bd22-6016035d6904.bin", "b26291f063ce216a74239275f0485534a38111203e59d42a2a56ba62d6eeb196"),
        ("model.koen.intgemm.alphas.bin", "bf6d1f85-351f-4934-934d-8a7b0d118270.bin", "7cb30cbc0a86e242084756445268a2346136771c92b884d9b4ebb077f67d5507"),
        ("vocab.koen.spm", "409950da-3a7f-4a0a-bd3e-9f655d7150eb.spm", "1c72b740ab793cdc3a8f16913dd6b4e806c77421077dd2d85edeb7be38418598"),
    ],
    "en-zh-Hans": [
        ("lex.50.50.enzh.s2t.bin", "da8fccc0-31df-4665-9703-96d36606e019.bin", "4a5e5827788060f1d718a8132b69440929387514a045796e9b77f935db68c055"),
        ("model.enzh.intgemm.alphas.bin", "a7ff7d5e-e67e-406c-a34b-a7edea35b10e.bin", "4e5accc141373565ddc8fa1565bceaa8d0c3482a82cab8131c719ebcc6c2157c"),
        ("srcvocab.enzh.spm", "ea98c52c-58dc-45d5-af23-38f2b029d020.spm", "bd9b65504acc6d9726dd281f7defc2adb7c2c22d0688fe2f84697de25197c8c5"),
        ("trgvocab.enzh.spm", "bddbda68-d4d2-4317-a0a1-119caa47525e.spm", "aded6993c36e440284d11cec3f6b8aef9c0e43188a772d80be342a713adf223d"),
    ],
    "zh-Hans-en": [
        ("lex.50.50.zhen.s2t.bin", "ae5f53d2-59ec-4aad-944d-999e50d6a65c.bin", "8524dd4c93ffd7f0ae7be32f77a7c14fea7cdbbebe34ea6ad0ec368d5ddd8b13"),
        ("model.zhen.intgemm.alphas.bin", "715efbde-c974-4696-981a-83c0c5f82ad5.bin", "5cd149601802fc8a18124a1c1306144dbbedc058630c4ddb2d53aa76fa9c7c06"),
        ("vocab.zhen.spm", "17ff5d42-6d4c-42f8-ad3c-b8042b5bafa7.spm", "dff594318ab7d8b7b60b844ab98ebe6b932ae8045fab15235404c787715965b3"),
    ],
}
NOTICE = f"""Lantern offline language data

Whole-utterance English and Mandarin examples from Lantern Desktop 1.11.4
{LANTERN}

Foxlet Translate 0.5.0 and Bergamot
MIT and MPL 2.0. The library includes original notices and source locations
in io/github/yinvoker/foxlet/licenses/. Source and changes are available from
https://github.com/yinvoke/foxlet-translate/tree/v0.5.0
https://github.com/yinvoke/foxlet-translate/archive/refs/tags/v0.5.0.zip

Firefox Translations by Mozilla
Unmodified English to Simplified Chinese 2.2, Chinese to English 2.1 and Korean to English 2.1 model packs.
MPL 2.0 https://mozilla.org/MPL/2.0/
See models.json for direct source URLs. Training tools and source
https://github.com/mozilla/translations

The dictionary is adapted from CC-CEDICT, published by MDBG and maintained
by the CC-CEDICT contributors. CEDICT copyright 1997, 1998 Paul Andrew Denisowski.
https://www.mdbg.net/chinese/dictionary?page=cc-cedict
https://cc-cedict.org/wiki/
Source snapshot from 26 December 2026
{CEDICT}
Lantern selects simplified Han headwords, marks tones, shortens definitions
and adds segmentation weights. Both the source and adapted word data are
licensed under CC BY-SA 4.0. This licence applies to the data separately.
https://creativecommons.org/licenses/by-sa/4.0/

Word frequencies from Jieba by Sun Junyi. See Jieba-LICENSE.txt.
{JIEBA}jieba/dict.txt
"""


def obtain(target, url, expected):
    """Use a trusted digest for each input, even when a local cache is supplied."""
    def verified(path):
        if not path.is_file():
            return False
        with path.open("rb") as source:
            return hashlib.file_digest(source, "sha256").hexdigest() == expected

    target.parent.mkdir(exist_ok=True, parents=True)
    if not verified(target):
        with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
            copy = Path(tmp) / target.name
            cache = os.environ.get("LANTERN_STUDY_CACHE")
            if cache and verified(Path(cache) / target.name):
                shutil.copyfile(Path(cache) / target.name, copy)
            else:
                subprocess.run(["curl", "--proto", "=https", "-fsSL", "--retry", "3",
                                "--max-time", "300", "-o", str(copy), url], check=True)
            if not verified(copy):
                raise SystemExit(f"Unexpected content for {target.name}")
            copy.replace(target)
    return target


def mark(syllable):
    stem = syllable[:-1].lower().replace("u:", "ü")
    tone = int(syllable[-1])
    if tone == 5:
        return stem
    # 'a' or 'e' takes precedence, then 'ou', then the last vowel.
    index = next((stem.index(v) for v in ["a", "e", "ou"] if v in stem), None)
    if index is None:
        index = max((i for i, c in enumerate(stem) if c in "iouü"), default=0)
    accent = "\u0304\u0301\u030c\u0300"[tone - 1]
    return unicodedata.normalize("NFC", stem[:index + 1] + accent + stem[index + 1:])


def readings(lines):
    rows = {}
    han = re.compile(r"\S+ ([㐀-䶿一-鿿]{1,12}) \[([^\]]+)\] /(.+)/")
    # A pointer to a Chinese headword is metadata. "See you tomorrow" is a gloss.
    skip = re.compile(
        r"^(?:CL:|see (?:also\b|.*[㐀-鿿])|variant |surname |used in |also |old variant|abbr\.|same as )", re.I
    )
    for line in lines:
        match = han.fullmatch(line.strip())
        if not match:
            continue
        key, syllables, senses = match.groups()
        raw = syllables.split()
        if any(not re.fullmatch("[a-zA-Z:ü]+[1-5]", s) or s == "xx5" for s in raw):
            continue
        pronunciation = " ".join(map(mark, raw))
        if pronunciation.endswith(" r"):
            pronunciation = pronunciation[:-2] + "r"
        meanings = []
        for sense in senses.split("/"):
            text = re.sub(r"\([^()]*\)|\[[^\]]*\]", "", sense).split(";")[0].strip()
            text = re.sub(r"\b(sb|sth)\b", lambda m: "someone" if m[0] == "sb" else "something", text)
            if not skip.match(text) and re.search("[A-Za-z]", text) and len(text) <= 96:
                meanings.append(text)
            if len(meanings) == 3:
                break
        if meanings:
            candidate = (int(syllables[0].isupper()), pronunciation, *meanings)
            rows.setdefault(key, []).append(candidate)
    return rows


def dictionary():
    source = obtain(CACHE / "cedict.txt", CEDICT, "aae3c23776e75fb717b80a6b3b19700d05a2067a6abced73822ff2945b91416d")
    counts = obtain(CACHE / "dict.txt", JIEBA + "jieba/dict.txt", "7197c3211ddd98962b036cdf40324d1ea2bfaa12bd028e68faa70111a88e12a8")
    obtain(ASSETS / "Jieba-LICENSE.txt", JIEBA + "LICENSE", "18ba0984839f85853b29fadaf992f7dba8fd0ca0fbeae34de2b8735222dc7a37")
    freq = {key: int(count) for key, count, _ in (row.split() for row in counts.read_text("utf8").splitlines())}
    entries = readings(source.read_text("utf8").splitlines())
    if len(entries) < 95_000:
        raise ValueError("Incomplete dictionary")
    # Flat, read-only word table. A byte offset index makes binary search cheap on Android.
    # Each record contains a headword, negative log frequency and up to four readings.
    offsets = [0]
    data = bytearray()
    for key, alternatives in sorted(entries.items()):
        choices = sorted(alternatives, key=lambda row: row[0])[:4]
        weight = round(100 * math.log(60_000_000 / max(1, freq.get(key, 5))))
        data += "\t".join([key, str(weight), *["|".join(row[1:]) for row in choices]]).encode()
        offsets.append(len(data))
    with (ASSETS / "words.lex").open("wb") as out:
        out.write(struct.pack(">I", len(entries)))
        out.write(struct.pack(f">{len(offsets)}I", *offsets))
        out.write(data)
    print(f"Built {len(entries):,} headwords")


def dialogue():
    """Extract only the pinned literal phrase pairs. Never execute downloaded Python."""
    source = obtain(CACHE / "conversation.py", LANTERN, "031fedeb1d996af8726c28677d42aca5bfd505f5910e6854f1b3f16e121de9d1")
    tree = ast.parse(source.read_text("utf8"))
    lines = next(ast.literal_eval(node.value) for node in tree.body
                 if isinstance(node, ast.Assign) and isinstance(node.targets[0], ast.Name)
                 and node.targets[0].id == "_LINES")
    phrases = [variant + "\t" + zh for en, zh, _ in lines for variant in en.split("|")]
    (ASSETS / "dialogue.tsv").write_text("\n".join(phrases) + "\n", encoding="utf8")
    print(f"Prepared {len(phrases)} everyday expressions")


def main():
    obtain(ROOT / "libs/foxlet.aar", FOXLET, "5dbb384907d69c2aba129fd15dba30dda94ede0fa556dc6a167d041ee479ec0e")
    catalog = {}
    for direction, files in MODELS.items():
        catalog[direction] = {}
        for filename, remote, digest in files:
            obtain(ASSETS / direction / filename, CDN + remote, digest)
            catalog[direction][filename] = {"url": CDN + remote, "sha256": digest}
    (ASSETS / "models.json").write_text(json.dumps(catalog, indent=2) + "\n", encoding="utf8")
    (ASSETS / "NOTICE.txt").write_text(NOTICE, encoding="utf8")
    dialogue()
    dictionary()


if __name__ == "__main__":
    main()
