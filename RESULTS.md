# Android preview validation

## Courtroom and conversational dialogue

Compared branch revision `2c4ced0` with this change on an ARM64 Android 14 emulator using the same bundled offline models. Publicly available examples of courtroom, everyday English and Korean dialogue informed the scenarios. All test inputs were synthetic. No player, UI, screen capture, device audio or episode recording was used.

One AI reviewer who knew which system produced each answer judged whether the intended meaning survived. A pass required correct roles, key facts, polarity and speech act in Mandarin, plus an adequate English gloss for Korean. Awkward paraphrases could pass. Ambiguity, knowledge of the expected reading and overlap with development examples limit these figures. These results cannot estimate accuracy on a series.

| Text sample | Previous | First run on longer set | Final rerun |
| --- | ---: | ---: | ---: |
| Courtroom scenes, longer turns | 6/15 | 11/15 | 13/15 |
| Everyday English, longer turns | 6/15 | 10/15 | 11/15 |
| Korean, longer or multiple turns | 6/15 | 8/15 | 9/15 |
| **Longer set** | **18/45** | **29/45** | **33/45** |

The first run used new examples after developing on shorter turns. Four further fixes on the same set covered two uses of the prosecution, hearing someone out before deciding and an older sibling. Remaining misses included implied subjects, rain as the reason for an instruction, expressions of concern and figurative English. On the other 150 shorter inputs, the 90 development items went from 50 to 86 passes and 60 related variations from 37 to 54. These overlap heavily with the rules. Both revisions produced aligned Chinese spans and some pinyin on all 195 inputs. Pronunciation and dictionary senses were not graded.

### Speech replay for the dialogue changes

Replayed 45 selected development examples as isolated 16 kHz synthetic clips (Samantha, Daniel and Yuna) using the app's speech and translation pipeline. Recognition results matched across revisions. The last four text refinements were also replayed against all 45 fixed recognition outputs and left their captions unchanged.

| Clips | Exact recognition | Previous meaning | Updated meaning |
| --- | ---: | ---: | ---: |
| Courtroom English | 13/15 | 2/15 | 13/15 |
| Everyday English | 15/15 | 1/15 | 14/15 |
| Korean | 14/15 | 9/15 | 13/15 |
| **Total** | **42/45** | **12/45** | **40/45** |

Exact recognition ignores spacing, case and punctuation. The five remaining misses comprised three recognition errors, a figurative betrayal translated as physical harm and a Korean question rendered as a confrontation. This intentionally difficult selection emphasised known failures. It excluded background noise, overlapping speech, continuous streaming, capture restrictions and display latency. A physical player comparison remains open.

## Contextual translation comparison

We compared the proposed Android translator with the previous preview branch at `af38e64` and Lantern Desktop 1.17.2 at `d5c26d6`. Android ran on an ARM64 Android 14 emulator. The Mac used the desktop worker with fixed recognition text and full translation refinement. Both received the same text, language and optional previous turn. Neither ran a player or captured a screen.

Two AI reviewers independently graded the answers with the systems hidden and the order randomised for each example. Both had to judge that the meaning survived, including roles, negation, questions and quantities where relevant. Paraphrases were allowed. English sources required correct Mandarin, Mandarin required correct English, and Korean required both. These are small synthetic samples. The reviewers can share biases and their judgments have no human confirmation.

| Text sample | Previous Android | Updated Android | Desktop |
| --- | ---: | ---: | ---: |
| Difficult dialogue, 12 per language | 12/36 | 12/36 | 14/36 |
| Additional conversations, 15 per language | 16/45 | 17/45 | 17/45 |
| Combined English | 12/27 | 13/27 | 15/27 |
| Combined Mandarin | 9/27 | 9/27 | 11/27 |
| Combined Korean | 7/27 | 7/27 | 5/27 |
| **Combined independent examples** | **28/81** | **29/81** | **31/81** |
| Separate development examples | 12/30 | 26/30 | 23/30 |

The additional set covered replies to questions and offers, multiple short turns and challenging TV-style dialogue in equal proportions. Neither set came from a series. We scored the first set before adding embedded idiom handling. An intermediate change to apostrophes altered two translations. We removed unnecessary normalisation, then reconfirmed all 36 initial outputs and graded the second set. One independent example gained a pass and none lost a pass. Most gains were on the 30 development examples used during implementation, including six embedded English idioms. We cannot infer general accuracy or equivalent models from these scores.

Android now keeps a denial in an unpunctuated question and reply, distinguishes legal roles from sponsorship and handles more everyday idioms. Unfamiliar expressions, implied subjects and meanings lost in the Korean to English step remain significant problems. Both Android builds reassembled the Mandarin from the word spans and produced some pinyin on 111/111 inputs. This checks alignment and presence, without grading pronunciation or dictionary senses.

### Android audio cross-check

We also replayed 84 synthetic audio clips directly through both Android engines at their supplied speed. Each clip starts with empty context. The same checks apply to both builds and require every predefined concept in the expected language. Korean needs both translations.

| Source | Language and study fields | Previous concept passes | Updated concept passes | Source edits on both builds |
| --- | ---: | ---: | ---: | ---: |
| English | 20/20 | 20/20 | 20/20 | 2/121 words |
| Mandarin | 20/20 | 20/20 | 20/20 | 2/154 characters |
| Korean | 44/44 | 36/44 | 36/44 | 9/447 characters |

Both builds passed 76/84 from audio and 81/84 from clean reference text. Concept checks can miss wrong wording or extra details, so these scores are separate from the stricter dialogue review. This offscreen replay does not measure continuous video capture, live display delay, battery use or performance on a physical phone.

## Paired speech replay

Lantern 0.1.0 engine, Galaxy Z Fold (ARM64, Android 17), compared with Lantern for macOS 1.11.4 using the same 16 kHz mono audio. Each row has 24 clips. Lower error rates are better. English uses word edit distance (WER). Korean and simplified Mandarin use character edit distance (CER), ignoring punctuation and spaces. The denominator is all reference units in the row. A completely missed transcript contributes its full reference length.

| Speech | Desktop error | Fold error | Fold edits / units |
| --- | ---: | ---: | ---: |
| English, original | 11.70% | 4.26% | 8 / 188 |
| English, harder | 16.49% | 5.85% | 11 / 188 |
| Korean, original | 19.52% | 13.97% | 88 / 630 |
| Korean, harder | 35.87% | 22.70% | 143 / 630 |
| Mandarin, original | 5.29% | 5.14% | 35 / 681 |
| Mandarin, harder | 9.40% | 9.10% | 62 / 681 |
| Korean, short synthetic dialogue | 2.02% | 1.01% | 2 / 198 |
| Mandarin, short synthetic dialogue | 0.50% | 0.50% | 1 / 201 |

- 192 replays include repeated material. The 72 harder samples reuse the 72 original read-speech recordings with speed and/or noise changes. Sources are LibriSpeech for English and Google FLEURS for Korean and Mandarin. The remaining 48 are synthetic everyday lines. These are local development samples used to choose models. They do not represent 192 independent speakers or an unseen television benchmark.
- Whisper Base alone made 20.74% and 28.72% word errors on the two English rows. Switching to X-ASR improved both. Moving to multilingual Whisper Small for detection and Korean reduced Korean errors from 22.70% and 43.02%. It increases download size and compute time.
- 191/192 replays included the expected language. All 192 produced some output. Nonempty English, Hanzi, pinyin and dictionary output was checked separately from transcript scoring. Presence does not guarantee the correct sense, pronunciation, grammar or tone. Korean translation passes through English, which can compound errors.
- Processing 839.35 seconds of audio took 289 seconds in total including the study step. Per-clip median was 1.19 seconds, 95th percentile 3.30 seconds. In 191/192 cases processing took less than the clip duration. This feeds prerecorded buffers directly to the engine. Live captions additionally wait for a phrase boundary. Sustained heat, other apps and speech without pauses can increase delay.
- Desktop and Android have different engines. This comparison only scores source recognition. It cannot establish translation parity or accuracy on a particular series, accent, music bed or stream.

### Long sessions and paused playback

On the Android 17 Fold, a temporary instrumentation test fed the bundled bilingual sample through the production decoder nine times. Each cycle played the sample three times, advanced the silence clock by a minute, invalidated the queue and unloaded the models. The test sampled Android process proportional set size (PSS) immediately before unloading and 1.5 seconds afterwards. It did not force garbage collection.

| Cycle | Loaded (MiB) | After unload (MiB) | Reduction (MiB) |
| --- | ---: | ---: | ---: |
| 1 | 1,104 | 143 | 961 |
| 2 | 1,114 | 147 | 967 |
| 3 | 1,110 | 147 | 964 |

The median paired reduction was **964 MiB**. The Fold also passed a separate unload and resume test with the same sequence of English and Mandarin language labels and nonempty study output. These tests used the full offline models without opening a recorder. They do not establish battery life, thermal behaviour, sustained memory use or the actual delay after a player resumes.

JVM tests advanced a monotonic clock through 12 hourly confirmations, a missed check-in, five minutes of silence, stalled input and resumed playback. The ordinary device suite includes the bilingual resume test in `SpeechDeviceTest`. The memory figures above come from a separate development run.

### Short phrases and Korean dialogue on the Fold

On the Android 17 Galaxy Z Fold, we compared the previous automatic build (`888193f`) with the revised decoder using identical audio. The original synthetic video has 60 lines. Two additional videos use seven synthetic voices and 30 different lines in total. Each speed repeats the same material. The scoring rules for the new videos were fixed before the first comparison. We adjusted the duration limits during testing, so these are development results.

A line passes when the language is correct and the translations contain every required idea. Missing lines fail. These checks cannot establish fluency, tone accuracy or performance on a movie.

| Playback | Original video / 60 | Two additional videos / 30 | Combined / 90 |
| --- | ---: | ---: | ---: |
| 0.75× | 54 → 57 | 24 → 26 | 78 → 83 |
| 1× | 54 → 58 | 26 → 27 | 80 → 85 |
| 1.25× | 54 → 58 | 26 → 26 | 80 → 84 |

Across the three speeds, **238 → 252 of 270** replays passed. Fourteen gained a pass and none lost one. With clean text instead of speech the same checks went from 258 to 264 of 270. Both builds identified the correct language and produced study fields in 270/270 replays. Three lines split across two captions in each build.

| Source | Recognition edits, fewer is better | Meaning checks / 90 |
| --- | ---: | ---: |
| English | 17 → 17 / 555 words | 85 → 85 |
| Korean | 22 → 14 / 924 characters | 63 → 77 |
| Mandarin | 8 → 8 / 735 characters | 90 → 90 |

The original video also improved at 1.5× (53 → 55 of 60), 1.75× (48 → 49 of 60) and 2× (49 → 50 of 60). Across these 180 replays no line lost a pass. Recognition edit counts were unchanged at each of these speeds.

Whisper gets 128 ms of leading silence for slow or ordinary phrases of at least 1.5 s, capped at 2.5 s including the lead. The decoder supplies the silence without waiting for more playback. Padding very short replies and longer phrases in earlier trials lost previously correct lines. Limiting the range recovered them, at the cost of one potential gain on the additional videos at 1.25×. Fast phrases retain their existing expansion. X-ASR still gets the original audio.

Korean changes include punctuation for specific question and negative request endings, and bilingual rules for complete shopping requests, offers to pay and simple residence statements. The rules can still misread context. For example, asking for just a little off an unspecified item can mean trimming it.

We ran 474 offscreen inputs including 24 extra Korean cases. After adjusting the duration range and punctuation, we compared Whisper input samples for all 474. We reran all Korean clips and every other clip whose samples changed, 221 in total. The tables retain the other paired results. These measurements precede a separate payment-method question refinement. Replays reset language and dialogue context between clips and exclude player capture and screen rendering.

### Automatic pacing on the Fold

The Android 17 Fold replayed the same 60 synthetic clips at six rates, with 20 clips per language at each rate. The earlier development build used a matching manual setting. The automatic build received only audio. It measures the rate of distinct rises in high-frequency energy to adjust pause timing, short-reply language hints and the amount of pitch-preserving expansion for Whisper. X-ASR still receives the original audio.

| Video rate | English word edits / 121 | Korean character edits, manual → automatic / 203 | Mandarin character edits / 154 | Concept passes, manual → automatic / 60 |
| --- | ---: | ---: | ---: | ---: |
| 0.75× | 3 | 6 → 6 | 1 | 54 → 54 |
| 1× | 2 | 6 → 6 | 2 | 54 → 54 |
| 1.25× | 1 | 7 → 6 | 2 | 53 → 54 |
| 1.5× | 1 | 10 → 9 | 1 | 53 → 53 |
| 1.75× | 5 | 14 → 15 | 1 | 48 → 48 |
| 2× | 4 | 17 → 16 | 4 | 49 → 49 |

Both builds identified the expected language on all 360 replays. English and Mandarin edit counts stayed the same at each rate. A pass requires every predefined translation concept in the expected language. At 1.75× one line gained a pass and another lost one. Overall, 311 → 312 passed. The 1× scores matched on every clip. At 0.75× two lines split across captions, up from one with the manual setting.

On 24 additional Korean lines, automatic pacing made 6 character edits out of 244 at 1× and 42 at 2×. The earlier manual build made 39 at 2×, compared with 61 without compensation. Both compensated builds passed only 6/24 concept checks at 2×. The same lines passed 15/24 with automatic pacing at 1× and 18/24 from clean text.

The final adjustment changed the short-reply rule, slow-pause threshold and silence padding. We compared the exact phrase samples, expansion factor, continuity and applicable reply hints against the first automatic pass. We replayed all 41 affected clips and retained the original automatic scores for the other 319. In a separate paired test, all 24 short replies at 1.25× and 1.75× were labelled correctly after a Korean or Mandarin lead-in.

In a 59-second offscreen Fold replay, four synthetic lines each played at 1×, 2×, 0.75×, 1.5×, 1.25× and 1.75× in a single session. The test fed the audio queue in real time. All 24 lines produced captions, one split in two and there were no queue overflows. Matching the nearest cue by audio position, 20 lines had at least one caption with all required concepts. Median time from the reference speech end to the last caption being ready was 1.02 s, p95 was 2.12 s and the first line took 3.77 s. Fifteen of 23 results arrived after the next line began.

These are tuning examples. Audio cadence varies by speaker and language, and the detector cannot infer the exact speed of a player. Very short or unclear phrases use ordinary timing. Direct tests exclude live capture, rendering and playback stalls.

### Earlier manual speed comparison on the Fold

Before automatic pacing, we compared the manual setting with `62a0614` on one SM-F976B running Android 17. Each row reuses the same 60 synthetic lines, 20 per language, from one video. A pitch-preserving filter changed playback speed before extracting the clips. This gave 360 paired comparisons with identical audio within each pair. These are tuning examples. The numbers show previous → adjusted scores. Fewer edits and more passing lines are better.

| Player | English edits / 121 | Korean edits / 203 | Mandarin edits / 154 | Right language / 60 | Concepts / 60 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0.75× | 3 → 3 | 7 → 6 | 1 → 1 | 60 → 60 | 54 → 54 |
| 1× | 2 → 2 | 6 → 6 | 2 → 2 | 60 → 60 | 54 → 54 |
| 1.25× | 1 → 1 | 7 → 7 | 2 → 2 | 60 → 60 | 53 → 53 |
| 1.5× | 1 → 1 | 19 → 10 | 1 → 1 | 60 → 60 | 51 → 53 |
| 1.75× | 5 → 5 | 14 → 14 | 1 → 1 | 60 → 60 | 48 → 48 |
| 2× | 4 → 4 | 66 → 17 | 4 → 4 | 58 → 60 | 46 → 49 |

English uses word edits and Korean and Mandarin use character edits. A concept pass requires the correct language and every predefined concept in the relevant translations. The same translations from clean reference text passed 58/60. This offscreen engine test excludes player capture, rendering and sustained device load.

At 0.75× the number of split lines fell from four to one. At 1.5× two lines gained all required concepts with no losses. At 2× five gained and two lost them. Fast speech can still produce errors. The intermediate rates change short-reply language carryover, which isolated lines cannot test.

On a separate Android 14 ARM64 emulator, each of six short synthetic replies followed a Korean lead-in and a Mandarin lead-in. The correct language was identified in 11 → 12 of 12 replies at 1.25× and 10 → 12 at 1.75×. The same emulator ran the setup and caption control tests with inert audio callbacks.

### Airplane mode on the Fold

An isolated development install on the SM-F976B (Android 17) had no unpacked translation models before the first run. Airplane mode was on, Wi-Fi was off and Android reported no default network before and after the replay. We repeated the same 12 synthetic clips at 1× with connectivity restored. They contain 26.78 seconds of speech and pauses across five English, three Korean and four Mandarin clips.

- Each run produced one caption per clip with the expected language, Chinese, English and at least one word with pinyin and a definition. Eleven clips matched their normalized reference. The same English clip had two word edits in both runs.
- Both runs matched all 18 Mandarin and 17 English concept checks, on both clean text and speech-derived captions. Separate device tests exercised all three translation directions and contextual readings. All ten unpacked translation files matched their pinned checksums.
- These are direct engine checks. Matching scores on this small sample cannot establish fluency, time to a visible caption, a player’s download rights or its audio-sharing policy. The signed preview passed the packaged asset and permission checks separately.

An Android 14 ARM64 emulator repeated the sample twice with Wi-Fi off, a 14.4 kbps network cap and 35–200 ms simulated network latency. Removing cellular registration alone left a default network. On the second run we disabled mobile data after the third clip and restored it after the eighth. Android reported no default network during the interruption and a new default network afterwards. All per-clip scores matched the Fold in both runs. Audio came from the test package, so this measures continued processing of available speech during a network change. A streaming player may still run out of audio.

Separate airplane-mode UI tests on that emulator used invented captions and inert audio callbacks. One automated Start click failed after a resize and passed on retry. We changed the test to wait for the old layout to disappear. Caption navigation, speed selection across resize and the floating dictionary and Stop controls then passed in three consecutive runs with no default network.

## Repeat the procedure

1. Create matched, consented test clips. Put raw mono signed 16-bit little-endian PCM at 16 kHz in generated/eval/bench/ID.pcm. Write generated/eval/bench.tsv with tab-separated ID, source language (en, zh or ko) and single-line reference, no header. Use one safe file stem per ID.
2. Build with the opt-in benchmark flag. Only the isolated test APK contains those clips. Install both debug packages on a selected ARM64 device. Keep all generated files and local test packages private.
3. Run the commands below. Each status record gives ID, edits, reference unit count, language match, caption count, study output coverage flag, sample count and elapsed milliseconds. Sum edits and reference units before dividing. Use the same files and normalization for both platforms.

```sh
./gradlew -Pbenchmark assembleDebug assembleDebugAndroidTest
adb -s "$SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$SERIAL" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s "$SERIAL" shell am instrument -w -r -e benchmark true \
  -e class app.lantern.BenchmarkTest io.github.lanterncaptions.android.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The [separate player](tests/player/README.md) checks the Android capture path with both capture policies. Test devices and the CI build are distinct. CI compiles device tests and runs JVM tests. Device testing is local.

### Comparing network conditions

Use a fresh, isolated debug install for the offline run. Before the first replay, enable airplane mode on the test device, turn Wi-Fi off and confirm there is no active default network. Add `-e limit 12 -e checks true` to the benchmark above with a multilingual sample and its [concept checks](#optional-translation-checks). The limit selects the first matching rows after any group filter. Restore the original network settings and repeat with the same files. Compare per-clip errors, language, caption count, study fields and concept scores. Startup costs can differ after the first run unpacks the models.

### Comparing playback speeds

Use the same source material, reference text and concept patterns at each rate. Prepare the audio at the actual player rate first (for example, use FFmpeg `atempo=1.5` before converting to 16 kHz mono PCM). Prefix the clip IDs for each rate, such as `sp150-`. Add `-e group sp150-` to select those clips. Only audio reaches the recognizer. The group selects test files and supplies no timing information. Repeat the same files on both builds.

Compare paired word or character errors per language and check which lines gained or lost required concepts. Keep unrelated languages separate. Each clip resets language and dialogue context, so this benchmark cannot measure language hints across replies, sustained queue pressure or time to a visible caption.

### Optional translation checks

To separate translation errors from speech errors, add a local `generated/eval/checks.tsv` before building the benchmark APK. Supply three tab-separated fields per row with no header. Use the matching clip ID, required Mandarin concepts, then required English concepts. Separate concepts with `;` and use `|` for alternatives within a concept. Patterns are trusted, case-insensitive Kotlin regular expressions. Use `-` for a direction that does not need translation. For example, a Mandarin line about finding a lost key might have this row.

```text
zh01	-	key;found|located
```

Add `-e checks true` alongside `-e benchmark true`. Each `concepts` record contains the ID followed by Mandarin matches, Mandarin total, English matches and English total for the clean reference, then the same four counts for speech-derived captions in the expected language. A missing caption scores zero matches. The reference pass runs after the timed replay with dialogue context reset. Keep checks fixed between builds and count missed lines in the denominator.

Use independent sentences for this test. The checks can miss valid paraphrases or accept a sentence with the wrong intent. Review naturalness, polarity, contextual replies, pronunciation and dictionary senses separately. Playback latency needs a real player and a visible caption.

### Timed synthetic UI replay

For a repeatable timing check without an audio grant, use the opt-in build above. Put one synthetic mono 16 kHz signed 16-bit little-endian clip at `generated/eval/paced.pcm`. Use a whole number of 80 ms blocks and leave silence after the last word. Keep a separate cue sheet of speech boundaries. Run on an unlocked test display with Lantern in front.

```sh
adb -s "$SERIAL" shell am instrument -w -r -e paced true -e loops 2 \
  -e class app.lantern.PacedCaptionTest io.github.lanterncaptions.android.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The first loop includes startup. The next loop uses the same decoder. The test feeds synthetic audio into the queue and displays captions in the Compose panel. A `line` event gives the sequence number, triggering block end, decoder acceptance, recognition completion, study completion and detected language. A `frame` event pairs the sequence with the frame commit. All times use elapsed milliseconds from the same origin. Match against the reference by audio position, count unmatched lines and gaps, and subtract the cue end from the corresponding committed frame. A frame commit estimates submission to the display. It excludes player capture and cannot confirm physical visibility or word accuracy.

### Model startup and recovery

Run the ordinary instrumentation APK with `-e studyStartup true -e class app.lantern.StudyStartupTest`. This uses only temporary test model copies. For each route `studyUs` reports four render times in microseconds, starting with an empty directory, followed by an immediate repeat, a fresh session over existing files and another session repairing a same-length damaged copy. Construction and teardown are excluded. The test verifies equal outputs and removes its scratch directory.

## Device checks

- Android 17 on the Fold ran the native speech and machine translation tests, local model replay and silence rejection without opening the microphone or changing the foreground.
- Android 14 on a separate ARM64 emulator ran the interactive caption test using synthetic dialogue. This checked tapping a word, previous and live navigation, the wide dictionary, the float control and the Stop button in a 175 dp panel. The first cold run timed out while the emulator was under load. The unchanged test passed on a subsequent boot.
- JVM tests cover the hourly check-in and timeout with a simulated clock. Device coverage does not certify third-party services, protected video, Bluetooth, microphone quality or long-term battery use.
