#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Make optional update transports from already-signed Spotless Android APKs."""
import argparse
import hashlib
import io
import json
import lzma
from pathlib import Path
import re
import struct
import zipfile

MAX_BYTES = 200 * 1024 * 1024
MAX_OPS = 8192
MAX_DECODER_MEMORY = 12 * 1024 * 1024  # bytes in Python; the Java bound is in KiB
MAGIC = b"SPTDIF1\n"
TARGET_NAME = re.compile(r"Spotless-[0-9]+[.][0-9]+[.][0-9]+-(ARMv8|ARMv7|universal|TV)[.]apk")


def sha(data):
    return hashlib.sha256(data).hexdigest()


def read_apk(path):
    with path.open("rb") as fh:
        data = fh.read(MAX_BYTES + 1)
    if not 0 < len(data) <= MAX_BYTES or not zipfile.is_zipfile(io.BytesIO(data)):
        raise ValueError("Not a bounded APK ZIP")
    return data


def entries(data):
    """Reusable compressed ZIP payload ranges; keep all container bytes literal."""
    result = {}
    with zipfile.ZipFile(io.BytesIO(data)) as apk:
        for info in apk.infolist():
            h = info.header_offset
            if data[h:h + 4] != b"PK\x03\x04":
                raise ValueError("Invalid entry header")
            start = h + 30 + sum(struct.unpack_from("<HH", data, h + 26))
            end = start + info.compress_size
            if end > len(data) or info.filename in result:
                raise ValueError("Invalid or ambiguous ZIP entry")
            result[info.filename] = (start, end)
    return result


def make_delta(base, target):
    old = entries(base)
    ops = []
    last = 0
    for name, (start, end) in sorted(entries(target).items(), key=lambda pair: pair[1]):
        if name not in old:
            continue
        a, b = old[name]
        if start < last or end - start <= 8 or b - a != end - start:
            continue
        if memoryview(base)[a:b] != memoryview(target)[start:end]:
            continue
        if start > last:
            ops.append((2, last, start))
        ops.append((1, a, b))
        last = end
        if len(ops) + 2 > MAX_OPS:
            return None
    if last < len(target):
        ops.append((2, last, len(target)))
    out = io.BytesIO()
    out.write(MAGIC)
    for kind, start, end in ops:
        if kind == 1:
            out.write(struct.pack(">BII", kind, start, end - start))
        else:
            out.write(struct.pack(">BI", kind, end - start))
            out.write(memoryview(target)[start:end])
    out.write(b"\0")
    return out.getvalue()


def expand(data, limit):
    decoder = lzma.LZMADecompressor(format=lzma.FORMAT_XZ, memlimit=MAX_DECODER_MEMORY)
    unpacked = decoder.decompress(data, max_length=limit + 1)
    if not decoder.eof or decoder.unused_data or len(unpacked) > limit:
        raise ValueError("Alternate asset is not one bounded XZ stream")
    return unpacked


def apply_delta(base, data, size):
    if not data.startswith(MAGIC):
        raise ValueError("Unknown delta format")
    cursor = len(MAGIC)
    result = bytearray()
    for _ in range(MAX_OPS):
        code = data[cursor]
        cursor += 1
        if code == 0:
            if len(result) != size or cursor != len(data):
                raise ValueError("Invalid delta length")
            return result
        if code == 1:
            offset, length = struct.unpack_from(">II", data, cursor)
            cursor += 8
            source = base
        elif code == 2:
            length, = struct.unpack_from(">I", data, cursor)
            offset = cursor + 4
            cursor = offset + length
            source = data
        else:
            raise ValueError("Unknown delta record")
        if length <= 0 or offset + length > len(source) or len(result) + length > size:
            raise ValueError("Invalid delta range")
        result.extend(memoryview(source)[offset:offset + length])
    raise ValueError("Too many delta records")


def write_asset(apk, folder, suffix, data):
    path = folder / (apk.name + suffix)
    # The workflow uses a new directory separate from the signed artifacts.
    with path.open("xb") as f:
        f.write(data)
    return {"name": path.name, "bytes": len(data), "sha256": sha(data)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, help="already signed target APK, not a key or an archive")
    parser.add_argument("--out", required=True, type=Path, help="separate transport output directory")
    parser.add_argument("--base", type=Path, help="optional, exact signed predecessor of the same ABI")
    parser.add_argument("--base-sha256", help="published SHA-256 for --base; required for a delta")
    args = parser.parse_args()
    match = TARGET_NAME.fullmatch(args.apk.name)
    if not match or bool(args.base) != bool(args.base_sha256):
        parser.error("Use a standard release APK name and provide both --base and --base-sha256, or neither")
    target = read_apk(args.apk)
    base = None
    if args.base:
        old = TARGET_NAME.fullmatch(args.base.name)
        if not old or old.group(1) != match.group(1) or args.base.name == args.apk.name:
            parser.error("Predecessor must have a different version and the same APK variant")
        base = read_apk(args.base)
        if sha(base) != args.base_sha256:
            parser.error("Predecessor did not match the published SHA-256")
    folder = args.out
    folder.mkdir(parents=True, exist_ok=True)
    full = lzma.compress(target, format=lzma.FORMAT_XZ, preset=6)
    created = []
    if len(full) < len(target):
        if expand(full, len(target)) != target:
            raise ValueError("Compressed APK failed byte-for-byte verification")
        created.append(write_asset(args.apk, folder, ".xz", full))
    if base is not None:
        patch = make_delta(base, target)
        if patch is not None:
            smaller = lzma.compress(patch, format=lzma.FORMAT_XZ, preset=6)
            if len(smaller) < min(len(full), len(target)):
                decoded = expand(smaller, len(target) + 9 * MAX_OPS + len(MAGIC))
                if apply_delta(base, decoded, len(target)) != target:
                    raise ValueError("Patched APK failed byte-for-byte verification")
                created.append(write_asset(args.apk, folder, f".from-{args.base_sha256}.spdelta.xz", smaller))
    print(json.dumps({"apk": args.apk.name, "bytes": len(target), "sha256": sha(target), "assets": created}))


if __name__ == "__main__":
    main()
