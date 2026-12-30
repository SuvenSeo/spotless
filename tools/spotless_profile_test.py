import struct
import unittest
import zlib

from spotless_profile import ENTITY, flags_by_dex, maintained_rules


class ProfileTest(unittest.TestCase):
    def test_original_missing_class_terminator_fails(self):
        with self.assertRaisesRegex(ValueError, "line 2"):
            maintained_rules(["# source", f"HSP{ENTITY}A->get()V"])

    def test_rules_and_constructor(self):
        rule = f"{ENTITY}A;-><init>(Ljava/lang/String;)V"
        self.assertEqual(maintained_rules(["", "# ignore", "HSP" + rule, "S" + rule]), {rule})

    def test_non_app_profile_rejected(self):
        with self.assertRaises(ValueError):
            maintained_rules(["HLandroidx/B;->m()V"])

    def test_v010_all_three_flags_across_dex_files(self):
        def header(name):
            return struct.pack("<HHIII", len(name), 1, 4, 42, 4) + name
        body = header(b"classes.dex") + header(b"classes2.dex")
        # Hot method 0, class delta 1, and S/P method bitmaps.
        body += struct.pack("<HHHB", 0, 0, 1, 0b01000010)
        body += struct.pack("<HHHB", 0, 0, 1, 0b10001000)
        packed = zlib.compress(body)
        profile = b"pro\x00010\x00" + struct.pack("<BII", 2, len(body), len(packed)) + packed
        self.assertEqual(list(flags_by_dex(profile)), [
            ("classes.dex", 42, 4, {0, 1, 2}), ("classes2.dex", 42, 4, {0, 3}),
        ])

    def test_unknown_version_not_reported_as_success(self):
        with self.assertRaises(ValueError):
            list(flags_by_dex(b"pro\x00015\x00"))
