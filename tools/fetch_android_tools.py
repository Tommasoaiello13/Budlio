# SPDX-License-Identifier: GPL-3.0-only
"""Fetch the minimum official Android build tools without storing the archives.

Each archive is held in memory, checked against the SHA-1 published in Google's
repository2-3.xml catalogue, and only the files needed to build are written.
Usage: python fetch_android_tools.py <destination folder>
"""
import hashlib
import io
import shutil
import sys
import urllib.request
import zipfile
from pathlib import Path

BASE = "https://dl.google.com/android/repository/"
FLOOR = 300 * 10**6  # never leave the drive with less free space than this
# Archive, SHA-1, destination folder, files to keep.
PACKAGES = [
    ("platform-37.0_r02.zip", "ed8ebf7f8822a4de5686d427f237d2fa30ff7410", "platform",
     ("android.jar", "source.properties")),
    ("build-tools_r37_windows.zip", "e9c97e26b5b5678002e9d3fed632c841ae62d99f", "build-tools",
     ("aapt2.exe", "zipalign.exe", "d8.jar", "apksigner.jar", "libwinpthread-1.dll",
      "source.properties", "NOTICE.txt")),
]


def main() -> None:
    dest = Path(sys.argv[1])
    if not dest.is_dir():
        sys.exit(f"missing destination: {dest}")
    for name, sha1, folder, wanted in PACKAGES:
        data = urllib.request.urlopen(BASE + name, timeout=120).read()
        if hashlib.sha1(data).hexdigest() != sha1:
            sys.exit(f"SHA-1 mismatch: {name}")
        archive = zipfile.ZipFile(io.BytesIO(data))
        picked = [i for i in archive.infolist() if Path(i.filename).name in wanted]
        need = sum(i.file_size for i in picked)
        if shutil.disk_usage(dest).free - need < FLOOR:
            sys.exit(f"stopped before {name}: needs {need / 1e6:.1f} MB, floor reached")
        (dest / folder).mkdir(exist_ok=True)
        for item in picked:
            target = dest / folder / Path(item.filename).name
            target.write_bytes(archive.read(item))
            print(f"{folder}/{target.name} {item.file_size / 1e6:.1f} MB")
        missing = set(wanted) - {Path(i.filename).name for i in picked}
        print(f"{name}: SHA-1 ok, missing: {sorted(missing) or 'none'}")


if __name__ == "__main__":
    main()
