#!/usr/bin/env python3
"""Check the hand-maintained ART rules and the *compiled* release profile.

Usage: python3 tools/spotless_profile.py [path/to/Spotless.apk]
The v010 reader intentionally fails closed on unknown formats. No installation or
device access. Counts only implemented entity methods, not cross-DEX references.
"""
from pathlib import Path
import argparse
import re
import struct
import zipfile
import zlib

PROFILE = Path(__file__).resolve().parents[1] / "base/app/src/main/baseline-prof.txt"
ENTITY = "Lcom/music/spotui/data/entity/"


def maintained_rules(lines):
    rules = set()
    for number, raw in enumerate(lines, 1):
        line = raw.strip()
        if not line or line.startswith("#") or "->" not in line:
            continue
        if not re.fullmatch(r"[HSP]*L[^;]+;->[^()]+\(.*\).+", line):
            raise ValueError(f"line {number}: invalid method rule; expected Lclass;->method(...)result")
        descriptor = line.lstrip("HSP")
        if descriptor.startswith(ENTITY):
            rules.add(descriptor)
    if not rules:
        raise ValueError("no application entity method rules")
    return rules


def u32(data, pos):
    return struct.unpack_from("<I", data, pos)[0]


def uleb(data, pos):
    result = 0
    for shift in range(0, 35, 7):
        byte = data[pos]
        pos += 1
        result |= (byte & 127) << shift
        if byte < 128:
            return result, pos
    raise ValueError("invalid DEX ULEB128")


def concrete_entity_methods(dex):
    """Return per-DEX method IDs with code, not abstract methods or method references."""
    strings = u32(dex, 0x3c)
    types = u32(dex, 0x44)
    protos = u32(dex, 0x4c)
    methods = u32(dex, 0x5c)

    def string(index):
        _, start = uleb(dex, u32(dex, strings + 4 * index))
        return dex[start:dex.index(0, start)].decode(errors="replace")

    def type_name(index):
        return string(u32(dex, types + 4 * index))

    count, offset = struct.unpack_from("<II", dex, 0x60)
    for n in range(count):
        entry = offset + 32 * n
        owner = type_name(u32(dex, entry))
        pos = u32(dex, entry + 24)
        if not pos or not owner.startswith(ENTITY):
            continue
        static, pos = uleb(dex, pos)
        instance, pos = uleb(dex, pos)
        direct, pos = uleb(dex, pos)
        virtual, pos = uleb(dex, pos)
        for _ in range(2 * (static + instance)):
            _, pos = uleb(dex, pos)
        for size in [direct, virtual]:
            index = 0
            for _ in range(size):
                delta, pos = uleb(dex, pos)
                index += delta
                _, pos = uleb(dex, pos)
                code, pos = uleb(dex, pos)
                if not code:
                    continue
                _, proto, name = struct.unpack_from("<HHI", dex, methods + 8 * index)
                _, result, args = struct.unpack_from("<III", dex, protos + 12 * proto)
                params = struct.unpack_from(f"<{u32(dex, args)}H", dex, args + 4) if args else ()
                arguments = "".join(type_name(p) for p in params)
                yield index, f"{owner}->{string(name)}({arguments}){type_name(result)}"


def flags_by_dex(profile):
    if profile[:8] != b"pro\x00010\x00":
        raise ValueError("unsupported ART profile: expected v010")
    data = zlib.decompress(profile[17:])
    if len(data) != u32(profile, 9) or len(profile) - 17 != u32(profile, 13):
        raise ValueError("profile length mismatch")
    pos = 0
    headers = []
    for _ in range(profile[8]):
        length, classes, hot, crc, count = struct.unpack_from("<HHIII", data, pos)
        pos += 16
        name = data[pos:pos + length].decode()
        pos += length
        headers.append((name, classes, hot, crc, count))
    for name, classes, hot, crc, count in headers:
        end = pos + hot
        index = 0
        flagged = set()
        while pos < end:
            delta, caches = struct.unpack_from("<HH", data, pos)
            pos += 4
            index += delta
            if caches or index >= count:
                raise ValueError("unexpected hot region or inline caches in packaged profile")
            flagged.add(index)
        if pos != end:
            raise ValueError("invalid hot region")
        pos += classes * 2
        for bit in range(2 * count):
            if data[pos + bit // 8] & (1 << (bit % 8)):
                flagged.add(bit % count)
        pos += (2 * count + 7) // 8
        yield name, crc, count, flagged
    if pos != len(data):
        raise ValueError("trailing or missing ART data")


def coverage(apk, rules):
    profiles = {}
    for key, crc, count, flags in flags_by_dex(apk.read("assets/dexopt/baseline.prof")):
        name = key.split("!")[-1].split(":")[-1]
        if name.endswith(".apk"):
            name = "classes.dex"
        dex = apk.read(name)
        if apk.getinfo(name).CRC != crc or u32(dex, 0x58) != count:
            raise ValueError(f"{name}: profile does not match DEX")
        profiles[name] = flags
    implemented, matched = set(), set()
    for name in apk.namelist():
        if not re.fullmatch(r"classes\d*\.dex", name):
            continue
        flags = profiles.get(name, set())
        for index, method in concrete_entity_methods(apk.read(name)):
            if method in rules:
                implemented.add(method)
                if index in flags:
                    matched.add(method)
    return len(implemented), len(matched)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path, nargs="?")
    args = parser.parse_args()
    rules = maintained_rules(PROFILE.read_text().splitlines())
    print(f"Valid entity rules: {len(rules)}")
    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            implemented, matched = coverage(apk, rules)
        print(f"Profiled implemented entity rules: {matched}/{implemented}")
        # Future releases can add/remove models. A library-only profile is not a pass.
        if not implemented or matched != implemented:
            raise SystemExit("Missing app methods in packaged baseline profile")


if __name__ == "__main__":
    main()
