import hashlib
import pathlib
import tempfile
import unittest
from dev_update_metadata import metadata

class MetadataTest(unittest.TestCase):
    def test_manifest_actual_file(self):
        with tempfile.TemporaryDirectory() as d:
            apk = pathlib.Path(d) / "test.apk"
            apk.write_bytes(b"test APK data")
            m = metadata(apk, "package: name='com.min4batanghari.portal.dev' versionCode='14967' versionName='14.9.67-DEV'", False, "Uji")
            self.assertEqual(m["sha256"], hashlib.sha256(apk.read_bytes()).hexdigest())
            self.assertEqual(m["sizeBytes"], len(apk.read_bytes()))
            self.assertEqual(m["versionCode"], 14967)
            self.assertTrue(m["apkUrl"].endswith("/portal-min4-dev-14967/Portal-Guru-MIN4-Batang-Hari.apk"))
            self.assertFalse(m["mandatory"])
    def test_reject_stable_package(self):
        with tempfile.TemporaryDirectory() as d:
            apk = pathlib.Path(d) / "test.apk"
            apk.write_bytes(b"test")
            with self.assertRaises(ValueError):
                metadata(apk, "package: name='com.min4batanghari.portal' versionCode='14967' versionName='14.9.67'", False, "")
    def test_mandatory(self):
        with tempfile.TemporaryDirectory() as d:
            apk = pathlib.Path(d) / "test.apk"
            apk.write_bytes(b"test")
            self.assertTrue(metadata(apk, "package: name='com.min4batanghari.portal.dev' versionCode='14968' versionName='14.9.68-DEV'", True, "")["mandatory"])
if __name__ == "__main__":
    unittest.main()
