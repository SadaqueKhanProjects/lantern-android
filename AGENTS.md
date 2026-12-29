# Developing Lantern

Lantern is an independent Android app. Keep builds installable without another app. The desktop repository is a behaviour reference.

- Check status and open PRs. Branch from current main with type/NN-topic. Use focused Conventional Commits, PRs with validation and a clean CI result at the exact head before merging.
- Start with version.properties and app/src/main/java/app/lantern. Use JDK 21, the wrapper and Android SDK 37. Keep package signing local.
- Never log, persist or export a viewer's dialogue or audio. Keep the three recent captions only in RAM while listening. Treat every recording grant as single use.
- Use synthetic inputs for tests. Distinguish direct model tests from live capture. State the device, sample count and whether the user interface ran before drawing accuracy or speed conclusions.
- Run python3 scripts/check.py, ./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest and git diff --check. Keep personal files, device identifiers, models and signing credentials out of Git.
