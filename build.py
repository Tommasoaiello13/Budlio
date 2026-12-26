# SPDX-License-Identifier: GPL-3.0-only
"""Test, build and sign the APK with Google's command line tools only (no Gradle).

Usage: python build.py <tools folder> <signing key folder> [private theme folder]
Tools folder layout: platform/android.jar (API 37), build-tools/{aapt2,zipalign}.exe,
build-tools/{d8,apksigner}.jar. The key folder must stay outside the public repository:
it is created on the first run and the same key must sign every update.
The optional theme folder has the layout of res/ and replaces the resources of the same name;
that APK is marked "-private", because this folder alone cannot reproduce it.
"""
import secrets
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "build"
VERSION_CODE, VERSION_NAME = "24", "0.9.12"
# Android 17 ignores the volume changes of a background app that targets API 37 (see Sound.step).
MIN_SDK, TARGET_SDK = "36", "36"


def run(*args) -> None:
    subprocess.run([str(a) for a in args], check=True)


def main() -> None:
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    absent = [name for name in ("java", "javac", "keytool") if not shutil.which(name)]
    if absent:
        sys.exit(f"not on the PATH: {absent}. Add the bin folder of a JDK 17.")
    tools, keys = Path(sys.argv[1]), Path(sys.argv[2])
    sdk, bt = tools / "platform/android.jar", tools / "build-tools"
    OUT.mkdir(exist_ok=True)
    # New for every build and removed at the end, so code that is no longer in src/ cannot reach the APK.
    temporary = tempfile.TemporaryDirectory()
    work = Path(temporary.name)
    for d in ("classes", "gen", "test"):
        (work / d).mkdir()

    run("javac", "-encoding", "UTF-8", "-d", work / "test",
        ROOT / "src/app/budlio/Aap.java", ROOT / "test/AapTest.java")
    run("java", "-cp", work / "test", "app.budlio.AapTest")

    # The licences travel inside the APK.
    for name in ("LICENSE", "NOTICE", "LICENSES/Apache-2.0.txt", "LICENSES/OFL-1.1.txt"):
        (work / "assets" / name).parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(ROOT / name, work / "assets" / name)

    run(bt / "aapt2.exe", "compile", "--dir", ROOT / "res", "-o", OUT / "res.zip")
    theme, suffix = [], ""
    if len(sys.argv) > 3:
        run(bt / "aapt2.exe", "compile", "--dir", Path(sys.argv[3]), "-o", OUT / "theme.zip")
        theme, suffix = ["-R", OUT / "theme.zip"], "-private"
    run(bt / "aapt2.exe", "link", OUT / "res.zip", *theme, "-A", work / "assets", "-I", sdk,
        "--manifest", ROOT / "AndroidManifest.xml",
        "--java", work / "gen", "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK,
        "--version-code", VERSION_CODE, "--version-name", VERSION_NAME, "-o", OUT / "base.apk")
    sources = [*(ROOT / "src").rglob("*.java"), *(work / "gen").rglob("*.java")]
    run("javac", "-encoding", "UTF-8", "-Xlint:all,-options,-classfile", "-Werror", "--release", "17",
        "-cp", sdk, "-d", work / "classes", *sources)
    run("java", "-cp", bt / "d8.jar", "com.android.tools.r8.D8", "--release", "--min-api", MIN_SDK,
        "--lib", sdk, "--output", OUT, *(work / "classes").rglob("*.class"))
    with zipfile.ZipFile(OUT / "base.apk", "a", zipfile.ZIP_DEFLATED) as apk:
        # A fixed date (1 January 1980), so the same code and tools always give the same APK.
        apk.writestr(zipfile.ZipInfo("classes.dex"), (OUT / "classes.dex").read_bytes(), zipfile.ZIP_DEFLATED)
    run(bt / "zipalign.exe", "-f", "4", OUT / "base.apk", OUT / "aligned.apk")

    store, secret = keys / "budlio.p12", keys / "password.txt"
    if not store.exists():
        keys.mkdir(parents=True, exist_ok=True)
        (keys / ".gitignore").write_text("*\n", encoding="ascii")
        secret.write_text(secrets.token_urlsafe(24), encoding="ascii")
        run("keytool", "-genkeypair", "-keystore", store, "-storetype", "PKCS12", "-alias", "budlio",
            "-keyalg", "RSA", "-keysize", "3072", "-validity", "10000", "-dname", "CN=Budlio",
            "-storepass:file", secret)
    final = OUT / f"Budlio-{VERSION_NAME}{suffix}.apk"
    run("java", "-jar", bt / "apksigner.jar", "sign", "--ks", store, "--ks-pass", f"file:{secret}",
        "--out", final, OUT / "aligned.apk")
    run("java", "-jar", bt / "apksigner.jar", "verify", "--min-sdk-version", MIN_SDK, final)
    run(bt / "aapt2.exe", "dump", "permissions", final)
    print(final.relative_to(ROOT), final.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
