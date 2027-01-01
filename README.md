# Lantern for Android

Live Mandarin study captions alongside videos. Lantern detects English, Korean or Mandarin speech, shows simplified Chinese with tone-marked pinyin, and explains the words you tap. The player stays in its own app.

**[Download the signed Android app](https://github.com/SadaqueKhanProjects/lantern-android/releases/latest)** · [Measured results and limitations](RESULTS.md) · [Playback test](tests/player/README.md)

The first preview targets ARM64 phones running Android 11 or newer. Use a recent phone with room for a large offline model pack. The app has no internet permission, account, ads, subscription or paid inference service. Installing and updating use your normal internet connection. No Play Store account is required.

## Watch a video

1. Download the APK from Releases and open it on the phone. If Android asks, allow this installation from the browser or file manager you used. Verify the package against the adjacent SHA-256 file before installing. Update with an APK signed by the same key.
2. Choose **Device audio** and tap **Start listening**. Change playback speed in the video app whenever you like. Lantern estimates the pace of each spoken phrase locally, so you can keep the same session running. It never reads or changes the player’s speed setting.
   Android labels the audio permission as microphone access even for playback capture. Accept audio sharing for the current session and notifications for the Stop control. Screen sharing is Android’s consent mechanism. Lantern never requests video frames, creates a display or saves a recording.
3. Play content in the other app. For split screen, put your player above Lantern using Android Recents, or use them side by side when unfolded. On wider windows a dictionary appears on the left. Tap a word to hold the line and see its meaning. Use the arrows to revisit a caption or **Back to live** to catch up.
4. For full-screen viewing, tap **Float captions** and allow Lantern to appear on top. Drag the language label, tap it to move between top and bottom, or tap **•••** for size, opacity, lock and recent words. **−** collapses the panel. The square stops listening. Tap the notification to reopen Lantern.
5. Stop in the app, panel or notification. Locking the phone, removing the task or ending Android sharing also stops capture.

### Long movies and pauses

- During playback, Lantern asks **Still watching?** every hour. Tap **Keep listening** within one minute to start a fresh hour. This keeps the models warm and the last three captions available. Autoplay cannot answer for you.
- After ten seconds without an audio signal, Lantern stops sending silent audio to the decoder and discards pending audio. After a minute of silence it releases the speech and translation models. Audio capture stays open so playback can resume without a new sharing prompt. The first caption can take longer while the models reload.
- After five minutes without sound, Lantern asks whether to continue. A paused player, blocked capture or a stalled recorder can all cause this. Music and other audible sounds can keep the silence check from triggering. The hourly check still applies.
- A check-in appears in the app, floating panel and notifications where enabled. If you do nothing for one minute, Lantern ends the session, releases capture and clears the captions. Starting again requires fresh sharing approval for device audio.

### Watching on a plane or with a weak signal

Lantern can caption its first video offline. The APK includes speech recognition, translation, pinyin and the dictionary. Leave about 200 MB free after installation for the translators to unpack as you use each language.

1. Download the movie in your player before leaving. Try the actual download in airplane mode with Wi-Fi off and the headphones you plan to use. Some players need to renew download access or restrict audio sharing.
2. Start **Device audio** and approve Android’s sharing prompt. Play a scene with dialogue and check that captions appear. If the player blocks sharing, use its own subtitles or try a permitted local video in a compatible player.
3. Respond to **Keep listening** within a minute during long movies or playback stalls. A stream that stalls for five minutes can trigger the silence check.

### When captions are missing

- [Android playback capture](https://developer.android.com/media/platform/av-capture) depends on the source app, audio usage, user profile and individual player. It can deliver silence even when the video is audible. Try an ordinary spoken clip first. Protected services can also hide floating windows or restrict split screen. Lantern cannot override these policies.
- If you have permission to listen to the surrounding audio, stop, choose **Microphone** and start again with the video on speakers. This is a separate, visible choice. It can hear nearby conversations. Headphones work best with allowed device audio.
- Playback capture may include other eligible media in the same profile. Pause unrelated audio. For privacy, only the latest three captions are available in memory during a session. No transcript, audio, screenshots or viewer data are saved. Only language model files and panel layout preferences are written by Lantern.
- The first caption for each language can take longer while the model loads. The decoder waits for a short pause or a bounded phrase. If the phone falls behind, it drops stale audio and clears context. Short interjections, overlapping speakers, noise and accents can cause language or translation mistakes. Pinyin and definitions can reflect a different sense of an ambiguous word.

## Develop

Use JDK 21, Python 3.11+, curl, Android SDK platform 37.0, Build Tools 36.0.0 and platform-tools. Set ANDROID_HOME or local.properties for the SDK. The first build needs internet to retrieve pinned dependencies. Run from the project root.

```sh
python3 scripts/check.py
python3 scripts/test_release.py
python3 scripts/speech.py
python3 scripts/study.py
./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest
python3 scripts/release.py --check-debug
```

Use an unlocked ARM64 test device, set SERIAL to its adb identifier, then run the tests. The opt-in replay in [RESULTS.md](RESULTS.md) requires local inputs.

```sh
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w io.github.lanterncaptions.android.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## Code map

All runtime code lives in `app/src/main/java/app/lantern`.

| Start here | Responsibility |
| --- | --- |
| MainActivity, CaptionService, CheckIn | Consent, one foreground session, Stop, projection revocation, notifications, hourly and silence deadlines |
| AudioReader, AudioActivity, AudioBacklog | 16 kHz capture, silence detection and a 4.8-second queue. On overflow retain the newest 800 ms and discard stale results |
| CaptionDecoder, SpeechFrames | Single-worker model ownership, idle unload, phrase boundaries and resets of recognition and dialogue context after gaps |
| SpeechPace, SpeechTempo | Estimate cadence per phrase, adjust pauses and short-reply hints, and prepare Whisper input with a quiet lead for short phrases or expansion for fast speech |
| Speech | Whisper Small detects language per phrase and transcribes Korean. X-ASR decodes English and Mandarin with a fallback to the first pass |
| Study, CaptionTranslation | Own offline translators, use speech continuity to choose context and assemble both languages before the dictionary runs |
| MandarinDialogue, MandarinNames | Preserve simplified source characters. Resolve clear question/reply pairs, missing subjects and titles for the English gloss |
| Dialogue, CourtDialogue, EnglishModelInput | Resolve short replies, courtroom speech and English idioms. Preserve the spoken English even when the model needs different wording |
| KoreanDialogue | Resolve known Korean turns in both languages and take remaining turns through English |
| TranslationChecks | Check for lost details before choosing an alternative translation |
| Lexicon | Weighted segmentation, word sense hints, tone marks and fallback readings |
| Captions, LanternScreen, CaptionPanel, FloatingPanel | Immutable in-memory state and the two adaptive views |

The Python preparation scripts check hashes and generate local assets. No external service runs alongside the app. The independent [desktop app](https://github.com/SadaqueKhanProjects/lantern-captions) supplies a pinned snapshot of conversation examples during preparation.

### Following a reply through the translator

1. `Speech` emits an `Utterance` with the recognised text, language and whether the previous speech was adjacent in the same language. A pause, missed recognition, queue gap, language change or session restart breaks continuity.
2. `Study` normalises traditional characters and passes the text to `CaptionTranslation`. The translator uses at most one earlier turn in memory. For English it keeps a cue such as an offer. For Mandarin and Korean it keeps a short source fragment. For example, “I'm good” can decline coffee or answer a greeting.
3. Each language can resolve up to three turns within a phrase. On Korean input, a resolved greeting and farewell can surround a model-translated sentence. An English bridge never becomes context for the next English speaker.
4. Android's offline model returns a single result. Where an alternative input is available, `TranslationChecks` can compare boundaries, wording or punctuation. A retry must reduce detected issues without adding a new one. The checks cover a limited set of digits, day words, negatives, questions and malformed output. They cannot establish semantic correctness.
5. `Lexicon` segments the final Mandarin line for pinyin and tap definitions. English-only repairs never rewrite the original Mandarin study text. See [validation results](RESULTS.md) for how this compares with desktop.

## Releases

CI runs offline-policy and release checks, JVM tests, lint and debug assembly on pull requests. Both CI and release verification inspect the built APK for unexpected permissions, missing offline assets and mismatched model checksums. GitHub’s standard Linux runner compiles the instrumentation suite. A physical phone or ARM64 emulator runs the device checks separately. No hosted test farm, paid runner, build cache or persistent build artifact is required.

1. Increment the semantic version and Android version code in version.properties. Update RELEASE.md. Merge only a green PR after review and local device testing.
2. On a clean updated main branch, prepare the models as above, then run `./gradlew assembleRelease` and `python3 scripts/release.py --check`. Only the release owner has the local PKCS12 key under .signing/ with alias lantern and a separately protected password file. Keep an encrypted backup outside the project. signing.sha256 contains only the public certificate fingerprint.
3. Set GH_TOKEN through your local credential manager with repository release and workflow permissions. Run `python3 scripts/release.py --dispatch`. This stages the signed APK and checksum, then requests the Publish Android workflow. Omit --dispatch to stage for manual review and run that workflow later with the draft ID.
4. The workflow verifies the current merged tree, successful PR checks, signed APK identity, build revision, permissions, draft and digests before publishing the version tag. Existing release tags are never overwritten. The key stays off GitHub.

## Third-party material

See the notices inside the APK under assets/speech/licenses and assets/study. [Speech preparation](scripts/speech.py) and [study preparation](scripts/study.py) include upstream locations, license details, checksums and transformation steps. Speech uses sherpa-onnx, ONNX Runtime, Silero, Whisper and X-ASR. Translation uses Foxlet, Bergamot and Firefox Translations. Word segmentation uses Jieba frequencies. The adapted [CC-CEDICT](https://www.mdbg.net/chinese/dictionary?page=cc-cedict) dictionary by its contributors is separately licensed under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). It uses simplified headwords, shortened glosses, tone marks and segmentation weights.
