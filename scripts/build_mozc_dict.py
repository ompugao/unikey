#!/usr/bin/env python3
"""
Downloads Google Mozc OSS Japanese dictionary (dictionary00..09.txt + single_kanji.tsv)
and compiles it into a compact, sorted, mmap-friendly binary dictionary (UKD1 format)
for Unikey Android IME.

Licenses of upstream data:
- Mozc OSS dictionary: BSD-3-Clause / IPAdic / Okinawa Dictionary (see NOTICE.txt)
"""

from __future__ import annotations

import argparse
import gzip
import os
import struct
import sys
import urllib.request
from collections import defaultdict
from pathlib import Path

MOZC_RAW_BASE = "https://raw.githubusercontent.com/google/mozc/master/src/data"
DICT_FILES = [f"dictionary_oss/dictionary{i:02d}.txt" for i in range(10)]
SINGLE_KANJI_FILE = "single_kanji/single_kanji.tsv"
LICENSE_FILE = "dictionary_oss/README.txt"

MAGIC = b"UKD1"
MAX_READING_CHARS = 24
MAX_CANDIDATES_PER_READING = 80
MAX_COST = 30000


def download_if_missing(rel_path: str, cache_dir: Path) -> Path:
    dest = cache_dir / rel_path
    if dest.exists() and dest.stat().st_size > 0:
        return dest
    dest.parent.mkdir(parents=True, exist_ok=True)
    url = f"{MOZC_RAW_BASE}/{rel_path}"
    print(f"Downloading {url} ...", flush=True)
    req = urllib.request.Request(url, headers={"User-Agent": "Unikey-DictBuilder/1.0"})
    with urllib.request.urlopen(req, timeout=60) as resp, open(dest, "wb") as out:
        while True:
            chunk = resp.read(128 * 1024)
            if not chunk:
                break
            out.write(chunk)
    return dest


def is_valid_reading(reading: str) -> bool:
    if not reading or len(reading) > MAX_READING_CHARS:
        return False
    for ch in reading:
        o = ord(ch)
        if o < 0x20:
            return False
    return True


def is_valid_surface(surface: str) -> bool:
    if not surface or len(surface) > 48:
        return False
    for ch in surface:
        if ord(ch) < 0x20:
            return False
    return True


def hira_to_kata(text: str) -> str:
    return "".join(chr(ord(c) + 0x60) if 0x3041 <= ord(c) <= 0x3096 else c for c in text)


def has_kanji(text: str) -> bool:
    return any(
        0x4E00 <= ord(c) <= 0x9FFF
        or 0x3400 <= ord(c) <= 0x4DBF
        or 0xF900 <= ord(c) <= 0xFAFF
        or ord(c) == 0x3005  # 々
        for c in text
    )


def should_keep_mozc_entry(reading: str, surface: str, cost: int) -> bool:
    if has_kanji(surface):
        # Keep all 1..4 char kanji words/idioms up to high cost, and longer compounds up to cost 7600
        if len(surface) <= 4:
            return cost <= 10500
        return cost <= 7600

    # Exact hiragana/katakana identity: keep only common words useful for Viterbi segmentation
    # (Unikey always generates literal hiragana/katakana candidates automatically.)
    if surface == reading or surface == hira_to_kata(reading):
        return cost <= 6600 and len(reading) <= 10

    # Mixed / symbol / English-abbreviated / special-reading katakana (e.g. アイ・アム, URL, Wi-Fi)
    return cost <= 7400 and len(reading) <= 14


def build_dictionary(cache_dir: Path, output_gz: Path, notice_out: Path) -> None:
    # reading -> {surface: min_cost}
    entries: dict[str, dict[str, int]] = defaultdict(dict)

    # 1. Parse Mozc OSS main dictionary files (dictionary00..09.txt)
    total_rows = 0
    kept_rows = 0
    for rel in DICT_FILES:
        path = download_if_missing(rel, cache_dir)
        with open(path, "r", encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\r\n")
                if not line:
                    continue
                parts = line.split("\t")
                if len(parts) < 5:
                    continue
                reading = parts[0]
                surface = parts[4]
                if not is_valid_reading(reading) or not is_valid_surface(surface):
                    continue
                try:
                    cost = int(parts[3])
                except ValueError:
                    continue
                cost = max(0, min(MAX_COST, cost))
                total_rows += 1
                if not should_keep_mozc_entry(reading, surface, cost):
                    continue
                bucket = entries[reading]
                prev = bucket.get(surface)
                if prev is None or cost < prev:
                    bucket[surface] = cost
                kept_rows += 1

    print(
        f"Parsed {total_rows:,} Mozc rows -> kept {kept_rows:,} -> {len(entries):,} unique readings",
        flush=True,
    )

    # 2. Parse Mozc single_kanji.tsv so all JIS 1/2/3/4 single kanji are reachable
    single_kanji_path = download_if_missing(SINGLE_KANJI_FILE, cache_dir)
    single_kanji_added = 0
    with open(single_kanji_path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\r\n")
            if not line or line.startswith("#"):
                continue
            parts = line.split("\t")
            if len(parts) < 2:
                continue
            reading = parts[0]
            kanji_chars = parts[1]
            if not is_valid_reading(reading):
                continue
            bucket = entries[reading]
            for rank, ch in enumerate(kanji_chars):
                if not is_valid_surface(ch):
                    continue
                # Place single kanji that weren't in the main dict after common words,
                # preserving Mozc's frequency order within single_kanji.tsv.
                if ch not in bucket:
                    bucket[ch] = min(MAX_COST, 12500 + rank * 35)
                    single_kanji_added += 1

    print(f"Added {single_kanji_added:,} single-kanji entries -> {len(entries):,} total readings", flush=True)

    # 3. Copy upstream license notice
    license_src = download_if_missing(LICENSE_FILE, cache_dir)
    notice_out.parent.mkdir(parents=True, exist_ok=True)
    notice_text = (
        "Unikey Japanese Dictionary Data Notice\n"
        "======================================\n"
        "The compiled dictionary (unikey_dict.bin.gz) is generated from Google Mozc's\n"
        "open-source dictionary data (src/data/dictionary_oss and src/data/single_kanji).\n"
        "Source: https://github.com/google/mozc\n\n"
        + license_src.read_text(encoding="utf-8")
    )
    notice_out.write_text(notice_text, encoding="utf-8")

    # 4. Sort entries by UTF-8 bytes of reading (unsigned lexicographical order for binary search)
    sorted_items: list[tuple[bytes, list[tuple[int, bytes]]]] = []
    total_candidates = 0
    for reading, surf_map in entries.items():
        r_bytes = reading.encode("utf-8")
        if len(r_bytes) > 65535:
            continue
        cands = sorted(surf_map.items(), key=lambda kv: (kv[1], kv[0]))[:MAX_CANDIDATES_PER_READING]
        encoded_cands: list[tuple[int, bytes]] = []
        for surface, cost in cands:
            s_bytes = surface.encode("utf-8")
            if len(s_bytes) <= 65535:
                encoded_cands.append((cost, s_bytes))
        if encoded_cands:
            sorted_items.append((r_bytes, encoded_cands))
            total_candidates += len(encoded_cands)

    sorted_items.sort(key=lambda item: item[0])
    entry_count = len(sorted_items)
    print(f"Compiling {entry_count:,} readings with {total_candidates:,} candidates...", flush=True)

    # 5. Serialize UKD1 binary
    index_offset = 16
    data_offset = index_offset + entry_count * 4
    offsets = bytearray(entry_count * 4)
    data = bytearray()

    for idx, (r_bytes, encoded_cands) in enumerate(sorted_items):
        struct.pack_into(">I", offsets, idx * 4, len(data))
        data.extend(struct.pack(">H", len(r_bytes)))
        data.extend(r_bytes)
        data.extend(struct.pack(">H", len(encoded_cands)))
        for cost, s_bytes in encoded_cands:
            data.extend(struct.pack(">HH", cost, len(s_bytes)))
            data.extend(s_bytes)

    header = struct.pack(">4sIII", MAGIC, entry_count, index_offset, data_offset)
    raw_bytes = header + offsets + data

    output_gz.parent.mkdir(parents=True, exist_ok=True)
    with gzip.open(output_gz, "wb", compresslevel=9) as gz:
        gz.write(raw_bytes)

    raw_mb = len(raw_bytes) / (1024 * 1024)
    gz_mb = output_gz.stat().st_size / (1024 * 1024)
    print(
        f"Wrote {output_gz} (raw={raw_mb:.2f} MB, gzip={gz_mb:.2f} MB, "
        f"entries={entry_count:,}, candidates={total_candidates:,})",
        flush=True,
    )


def main() -> int:
    repo_root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description="Build Unikey binary dictionary from Mozc OSS data.")
    parser.add_argument(
        "--cache-dir",
        type=Path,
        default=repo_root / ".third_party" / "mozc_dict",
        help="Directory to cache downloaded Mozc text files.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=repo_root / "app" / "src" / "main" / "assets" / "dict" / "unikey_dict.ukd.z",
        help="Output gzipped UKD1 binary dictionary path (.ukd.z avoids AAPT2 .gz auto-unpacking).",
    )
    parser.add_argument(
        "--notice",
        type=Path,
        default=repo_root / "app" / "src" / "main" / "assets" / "dict" / "NOTICE.txt",
        help="Output license notice path.",
    )
    args = parser.parse_args()
    build_dictionary(args.cache_dir, args.output, args.notice)
    return 0


if __name__ == "__main__":
    sys.exit(main())
