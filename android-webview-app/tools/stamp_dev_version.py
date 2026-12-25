#!/usr/bin/env python3
"""Keep the bundled DEV header version equal to the APK's Gradle version."""
import argparse
import json
from pathlib import Path
import re
import zipfile

# Match exactly the header label, not the web-update logic or other version strings.
HEADER = re.compile(r"(PORTAL GURU MIN 4 BATANG HARI • v)(\d+\.\d+\.\d+-DEV)(?=</div>)")
VERSION = re.compile(r'^\s*versionName\s+"(\d+\.\d+\.\d+-DEV)"\s*$', re.M)

def stamp(gradle, html):
    versions = VERSION.findall(gradle.read_text(encoding="utf-8"))
    if len(versions) != 1:
        raise ValueError("Expected exactly one DEV versionName in app/build.gradle")
    version = versions[0]
    content = html.read_text(encoding="utf-8")
    updated, count = HEADER.subn(lambda m: m.group(1) + version, content)
    if count != 1:
        raise ValueError("Expected exactly one DEV portal header")
    html.write_text(updated, encoding="utf-8")
    print(f"Stamped DEV portal header: v{version}")

def verify(apk, metadata):
    info = json.loads(metadata.read_text(encoding="utf-8"))
    with zipfile.ZipFile(apk) as archive:
        html = archive.read("assets/index.html").decode("utf-8")
    found = HEADER.findall(html)
    if len(found) != 1 or found[0][1] != info["versionName"]:
        raise ValueError("APK header does not match APK metadata")
    print(f"APK header verified: v{found[0][1]}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="action", required=True)
    make = sub.add_parser("stamp")
    make.add_argument("gradle", type=Path)
    make.add_argument("html", type=Path)
    check = sub.add_parser("verify")
    check.add_argument("apk", type=Path)
    check.add_argument("metadata", type=Path)
    args = parser.parse_args()
    if args.action == "stamp":
        stamp(args.gradle, args.html)
    else:
        verify(args.apk, args.metadata)
