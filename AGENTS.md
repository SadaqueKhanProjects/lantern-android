# Developing Lantern

Lantern is an independent Android app. Keep builds installable without another app. The desktop repository is a behaviour reference.

- Check status and open PRs. Branch from current main with type/NN-topic. Use focused Conventional Commits, PRs with validation and a clean CI result at the exact head before merging.
- Start with version.properties and app/src/main/java/app/lantern. Use JDK 21, the wrapper and Android SDK 37. Keep package signing local.
- Never log, persist or export a viewer's dialogue or audio. Keep the three recent captions only in RAM while listening. Treat every recording grant as single use.
- Use synthetic inputs for tests. Distinguish direct model tests from live capture. State the device, sample count and whether the user interface ran before drawing accuracy or speed conclusions.
- Run python3 scripts/check.py, ./gradlew testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest and git diff --check. Keep personal files, device identifiers, models and signing credentials out of Git.

## Code quality and anti-AI-slop

Apply these rules across the repository, including the app, tests, build scripts and CI. Write code as though you will maintain, debug and extend it for the next five years.

1. **Understand before implementing.** Read the relevant architecture, implementation and tests. Trace the affected flow from entry point to observable result, including callers, dependencies and failure paths. Verify existing behaviour in the code wherever possible.
2. **Reuse before creating.** Search for existing utilities, services, components and patterns. Extend the existing owner of a responsibility when appropriate. Never duplicate business rules or build a parallel implementation.
3. **Prefer simplicity.** Apply KISS, YAGNI, DRY and SOLID pragmatically. Choose the simplest maintainable solution for the current requirement. Add a helper, wrapper, interface or abstraction only when it solves a concrete problem. Never split coherent code to meet line, method or file quotas.
4. **Respect the architecture.** Follow local naming, conventions and boundaries. Keep responsibilities separate. Justify any new pattern, framework or dependency and explain why existing options are insufficient.
5. **Make the smallest coherent change.** Leave unrelated files and behaviour alone. Preserve public contracts and backwards compatibility unless explicitly instructed otherwise. Remove code the change makes obsolete after verifying it has no remaining users.
6. **Fix the root cause.** Avoid redundant checks, conversions and comments that restate the code. Leave no placeholders, unnecessary TODOs or unreachable paths. Never hide errors, suppress warnings or bypass failing tests to get a green build.
7. **Verify behaviour.** Run relevant existing tests before and after the change when possible. Cover observable outcomes, meaningful edge cases and failures. Avoid duplicate tests and unnecessary mocks. Never weaken assertions to accommodate a defect.
8. **Review the entire diff.** Inspect every changed file, including staged and new files. Is each change necessary? Could existing code do it more simply? Is there duplication or needless complexity? Does it preserve behaviour and match surrounding code? Would an experienced maintainer approve it? Resolve issues in scope and recheck the diff before handoff.
9. **Report evidence.** Separate verified facts from assumptions. Report checks run, gaps, architectural concerns, unresolved issues and regression risks. Claim a test passed only after observing a successful run.
10. **Separate existing debt.** Report unrelated duplication, dead code, inconsistent architecture and excess complexity separately. Undertake broader refactoring only with explicit authorisation.

## Change guide

- Follow the call path in README.md before changing recognition. Keep all model access on one decoder thread. A dropped buffer resets recognition and the dialogue cue. Old session callbacks must be ignored even if the user has restarted.
- Speech and dictionary downloads are build inputs. Use HTTPS, pin digests, and update notices whenever a dependency or model changes. Do not add network, analytics, transcript persistence, production speech logging or automatic microphone fallback.
- Run the offline release tests with python3 scripts/test_release.py. For capture or UI changes test allowed and blocked media, small split panes, wide windows, Stop, and rotation on ARM64. Note any gaps in the PR.
- Keep Android build numbers increasing. A release needs a clean green merge, an exact-revision signed APK, the public signing fingerprint and release notes. Never print credentials. Never commit or upload private keys. Keep sample media out of release artifacts and Git.
