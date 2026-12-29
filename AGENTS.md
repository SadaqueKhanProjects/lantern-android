# Developing Lantern

Lantern is an independent Android app. Keep builds installable without another app. The desktop repository is a behaviour reference.

- Check status and open PRs. Branch from current main with type/NN-topic. Use focused Conventional Commits, PRs with validation and a clean CI result at the exact head before merging.
- Start with version.properties and app/src/main/java/app/lantern. Use JDK 21, the wrapper and Android SDK 37. Keep package signing local.
- Never log, persist or export a viewer's dialogue or audio. Keep the three recent captions only in RAM while listening. Treat every recording grant as single use.
- Use synthetic inputs for tests. Distinguish direct model tests from live capture. State the device, sample count and whether the user interface ran before drawing accuracy or speed conclusions.
- Run python3 scripts/check.py, ./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest and git diff --check. Keep personal files, device identifiers, models and signing credentials out of Git.

## Change guide

- Follow the call path in README.md before changing recognition. Keep all model access on one decoder thread. A dropped buffer resets recognition and the dialogue cue. Old session callbacks must be ignored even if the user has restarted.
- Speech and dictionary downloads are build inputs. Use HTTPS, pin digests, and update notices whenever a dependency or model changes. Do not add network, analytics, transcript persistence, production speech logging or automatic microphone fallback.
- Run the offline release tests with python3 scripts/test_release.py. For capture or UI changes test allowed and blocked media, small split panes, wide windows, Stop, and rotation on ARM64. Note any gaps in the PR.
- Keep Android build numbers increasing. A release needs a clean green merge, an exact-revision signed APK, the public signing fingerprint and release notes. Never print credentials. Never commit or upload private keys. Keep sample media out of release artifacts and Git.
