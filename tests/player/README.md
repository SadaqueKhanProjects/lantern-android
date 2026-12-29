# Playback capture check

This small second app plays a local video under a separate Android UID. It loops the same clip with media capture allowed or blocked. It requires no network, storage or microphone permissions. It is outside the Lantern build and release.

## Build locally

Use macOS or Linux with Python 3, JDK 21 on PATH, Android SDK Platform 34 or 37.0, Build Tools 36.0.0 and platform tools. Set ANDROID_HOME to your SDK. From this directory, supply your own short synthetic speech video with H.264 video and AAC audio. Include clear pauses and known phrases. The APK contains the complete file, so keep both outside the repository and never publish them.

```sh
fixture_dir=$(mktemp -d)
python3 build.py /path/to/synthetic.mp4 "$fixture_dir/player.apk"
adb devices -l
export SERIAL=emulator-5554  # replace with the chosen test device
adb -s "$SERIAL" install "$fixture_dir/player.apk"
```

The script verifies the APK and discards its temporary key. Uninstall the previous **test player** before installing a new build. If another app owns this package name, use a clean emulator.

## Run both cases

Use an unlocked Android 14 (API 34) ARM64 emulator or a compatible phone with the debug build of Lantern installed in the same Android profile. Leave media playback enabled in the emulator. Use a visible window for the system sharing prompt. Close other audio sources and keep the test player visible in split screen or behind the floating panel. The clock shows playback position. Tap it to restart or tap the video to pause.

**Allowed playback**

```sh
adb -s "$SERIAL" shell am start -S -n test.lantern.player/.MainActivity
```

Launch Lantern alongside the player. Select **Device audio**, start listening and approve Android's sharing prompt. If prompted to select an app, choose **Lantern test player**. Wait for a fresh loop after the models are ready. Check Mandarin, pinyin, English and a tapped word against your known phrases. Try rotating and resizing. Stop listening before switching cases.

**Blocked playback**

```sh
adb -s "$SERIAL" shell am start -S -n test.lantern.player/.MainActivity --ez block true
```

Verify **sharing blocked** and an advancing clock. Repeat with a fresh sharing grant. The video should still play while Lantern receives no speech from it. Keep the microphone off. A silent result alone is inconclusive unless the allowed case worked. If both fail, check that the player is visible, sharing is still active and the clip contains audible dialogue. The player stops when fully hidden.

Record the OS, device type, Lantern version, playback mode and counts of expected and observed phrases. This tests the local capture path. Each streaming service and protected player requires a separate check.

After stopping Lantern, remove the disposable player.

```sh
adb -s "$SERIAL" uninstall test.lantern.player
```
