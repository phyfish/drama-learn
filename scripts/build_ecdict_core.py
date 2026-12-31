#!/usr/bin/env python3
"""Build app/src/main/assets/study/ecdict_core.tsv from ECDICT (ecdict.csv).

Source: https://github.com/skywind3000/ECDICT (MIT License, Copyright (c) 2025 Linwei)
The full ecdict.csv is ~63 MB / 770,611 rows, so only a compact core subset is bundled:
non-empty Chinese translation AND any of:
  - exam tag (zk/gk/cet4/cet6/ky/toefl/ielts/gre)
  - oxford=1 (Oxford 3000 core word)
  - collins>0 (Collins star rating)
  - 0 < frq <= 20000 (COCA contemporary corpus rank)
  - 0 < bnc <= 20000 (BNC corpus rank)

Output format: 9 tab-separated columns, no header row, sorted by word.
  word \t phonetic \t pos \t translation \t tags \t bnc \t frq \t collins \t oxford
- translation keeps ECDICT line breaks as the literal two-char sequence "\\n"
  (decoded to real newlines by StudyData at load time).
- tags are mapped to the app's level vocabulary and space separated.

Usage:
  python3 scripts/build_ecdict_core.py --input /path/to/ecdict.csv
  python3 scripts/build_ecdict_core.py --input /path/to/ecdict.csv --output <path>
"""

import argparse
import csv
import gzip
import os
import re
import sys

FREQ_LIMIT = 20000

TAG_MAP = {
    "zk": "JUNIOR",
    "gk": "HIGH",
    "cet4": "CET4",
    "cet6": "CET6",
    "ky": "KAOYAN",
    "toefl": "TOEFL",
    "ielts": "IELTS",
    "gre": "GRE",
}
TAG_ORDER = ["JUNIOR", "HIGH", "CET4", "CET6", "KAOYAN", "TOEFL", "IELTS", "GRE"]

# ECDICT uses "a." / "int." abbreviations; normalize to the app's POS chips.
POS_NORMALIZE = {"a.": "adj.", "int.": "interj."}
POS_LINE_RE = re.compile(r"^([A-Za-z]{1,5}\.)\s*(.*)$")
# Lines without any Chinese character (e.g. "=would not", "=sherif") are useless for a
# Chinese-first offline card and previously short-circuited online lookup; drop them.
CJK_RE = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]")

# Cyrillic lookalikes / nbsp occasionally present in ECDICT phonetics.
PHONETIC_REPLACE = {
    "\u04d9": "\u0259",  # Cyrillic schwa -> IPA schwa
    "\u0454": "\u025b",  # Cyrillic ie -> IPA open-mid front vowel
    "\u00a0": " ",
}


def intval(raw):
    try:
        return int(str(raw or "").strip())
    except ValueError:
        return 0


def clean_phonetic(raw):
    s = raw or ""
    for src, dst in PHONETIC_REPLACE.items():
        s = s.replace(src, dst)
    return " ".join(s.split())


def map_tags(raw):
    found = set()
    for token in (raw or "").split():
        mapped = TAG_MAP.get(token.strip().lower())
        if mapped:
            found.add(mapped)
    return " ".join(t for t in TAG_ORDER if t in found)


def process_translation(raw):
    # Normalize real line breaks/tabs, then split on ECDICT's literal "\n" separators.
    text = (raw or "").replace("\r\n", "\\n").replace("\r", "\\n").replace("\n", "\\n")
    text = text.replace("\t", " ")
    # Some rows carry a literal "\r\n" escape sequence; drop the stray "\r".
    text = text.replace("\\r", "")
    lines = []
    pos_tokens = []
    for part in text.split("\\n"):
        line = " ".join(part.split()).strip()
        if not line:
            continue
        m = POS_LINE_RE.match(line)
        token = ""
        if m:
            token = POS_NORMALIZE.get(m.group(1).lower(), m.group(1).lower())
            rest = m.group(2).strip()
            if rest:
                line = token + " " + rest
            else:
                token = ""
        if not CJK_RE.search(line):
            continue
        if token and token not in pos_tokens:
            pos_tokens.append(token)
        lines.append(line)
    return "\\n".join(lines), "/".join(pos_tokens[:4])


def keep(row):
    if not (row.get("translation") or "").strip():
        return False
    if (row.get("tag") or "").strip():
        return True
    if (row.get("oxford") or "").strip() == "1":
        return True
    if intval(row.get("collins")) > 0:
        return True
    frq = intval(row.get("frq"))
    bnc = intval(row.get("bnc"))
    return 0 < frq <= FREQ_LIMIT or 0 < bnc <= FREQ_LIMIT


def build(input_path, output_path):
    entries = {}
    total = 0
    skipped_dup = 0
    with open(input_path, "r", encoding="utf-8-sig", newline="") as fh:
        for row in csv.DictReader(fh):
            total += 1
            if not keep(row):
                continue
            word = " ".join((row.get("word") or "").split()).lower()
            if not word or "\t" in word:
                continue
            translation, pos = process_translation(row.get("translation"))
            if not translation:
                continue
            if word in entries:
                skipped_dup += 1
                continue
            entries[word] = [
                word,
                clean_phonetic(row.get("phonetic")),
                pos,
                translation,
                map_tags(row.get("tag")),
                str(intval(row.get("bnc"))),
                str(intval(row.get("frq"))),
                str(intval(row.get("collins"))),
                "1" if (row.get("oxford") or "").strip() == "1" else "0",
            ]

    lines = ["\t".join(entries[word]) for word in sorted(entries)]
    data = ("\n".join(lines) + "\n").encode("utf-8")
    os.makedirs(os.path.dirname(os.path.abspath(output_path)), exist_ok=True)
    with open(output_path, "wb") as out:
        out.write(data)

    tagged = sum(1 for row in entries.values() if row[4])
    sized = len(gzip.compress(data, 9))
    print("rows_in=%d kept=%d tagged=%d skipped_dup=%d" % (total, len(entries), tagged, skipped_dup))
    print("bytes=%d gzip_bytes=%d output=%s" % (len(data), sized, output_path))
    return len(entries)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--input", default="ecdict.csv", help="path to ECDICT ecdict.csv")
    parser.add_argument(
        "--output",
        default="app/src/main/assets/study/ecdict_core.tsv",
        help="output TSV path (default: app/src/main/assets/study/ecdict_core.tsv)",
    )
    args = parser.parse_args()
    if not os.path.isfile(args.input):
        print("input csv not found: %s" % args.input, file=sys.stderr)
        print("download: https://raw.githubusercontent.com/skywind3000/ECDICT/master/ecdict.csv", file=sys.stderr)
        return 1
    build(args.input, args.output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
