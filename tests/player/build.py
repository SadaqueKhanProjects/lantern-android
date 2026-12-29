"""Build an isolated local player with a disposable key and an explicit test clip."""
import argparse
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import tempfile
import zipfile

SOURCE = Path(__file__).resolve().parent


def build(clip: Path, output: Path) -> None:
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]).resolve()
    tools = sdk / "build-tools" / "36.0.0"
    android = sdk / "platforms" / "android-34" / "android.jar"
    if not android.exists():
        android = sdk / "platforms" / "android-37.0" / "android.jar"
    if not android.is_file() or not tools.is_dir():
        raise SystemExit("Install SDK Platform 34 or 37.0 and Build Tools 36.0.0.")

    with tempfile.TemporaryDirectory(prefix="lantern-fixture-") as folder:
        temp = Path(folder)
        env = dict(os.environ, PLAYER_KEY=secrets.token_hex(24), TMPDIR=folder)

        def run(*args):
            subprocess.run(args, cwd=temp, env=env, check=True)

        for subdir in ("res/raw", "java", "classes", "dex"):
            (temp / subdir).mkdir(parents=True)
        shutil.copyfile(clip, temp / "res/raw/dialogue.mp4")
        run(tools / "aapt2", "compile", "--dir", "res", "-o", "compiled.zip")
        run(tools / "aapt2", "link", "-I", android, "--manifest", SOURCE / "AndroidManifest.xml",
            "-0", "mp4", "--java", "java", "-o", "unsigned.apk", "compiled.zip")
        run("javac", "-J-Xmx160M", "--release", "11", "-encoding", "UTF-8", "-cp", android,
            "-d", "classes", SOURCE / "MainActivity.java", "java/test/lantern/player/R.java")
        run(tools / "d8", "-JXmx192M", "--thread-count", "1", "--min-api", "30",
            "--lib", android, "--output", "dex", *sorted((temp / "classes").rglob("*.class")))
        with zipfile.ZipFile(temp / "unsigned.apk", "a") as apk:
            apk.write(temp / "dex/classes.dex", "classes.dex")
        run(tools / "zipalign", "4", "unsigned.apk", "aligned.apk")
        run("keytool", "-J-Xmx96M", "-genkeypair", "-keystore", "player.p12",
            "-storepass:env", "PLAYER_KEY", "-alias", "fixture", "-keyalg", "RSA",
            "-keysize", "2048", "-validity", "14", "-dname", "CN=Disposable fixture", "-noprompt")
        signer = tools / "apksigner"
        run(signer, "-JXmx128M", "sign", "--ks", "player.p12", "--ks-pass", "env:PLAYER_KEY",
            "--out", "player.apk", "aligned.apk")
        run(signer, "-JXmx128M", "verify", "player.apk")
        with output.open("xb") as dest, (temp / "player.apk").open("rb") as src:
            shutil.copyfileobj(src, dest)
        print("Verified local test APK", output)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("clip", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if not os.environ.get("ANDROID_HOME") and not os.environ.get("ANDROID_SDK_ROOT"):
        parser.error("Set ANDROID_HOME to your Android SDK directory.")
    if args.clip.suffix.lower() != ".mp4" or not args.clip.is_file() or not args.clip.stat().st_size:
        parser.error("Supply a non-empty local MP4 file.")
    if args.output.suffix.lower() != ".apk" or args.output.exists() or not args.output.parent.is_dir():
        parser.error("Choose an unused .apk path inside an existing directory.")
    os.umask(0o077)
    build(args.clip, args.output)
