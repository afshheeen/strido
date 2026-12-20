# Strido progress log

Strido measures physiotherapy tests and home exercises with the phone camera, on-device and offline. It never saves video.
Team Cold Chocolate (SSN): Irfan Akthar, Afsheen S. iQOO Builders Cup, Healthtech track.

Updated at the end of each piece of work. Newest first within each section.

## Where we are

- Round 1: cleared.
- Round 2: in progress. Form needs: prototype (APK link), demo video, team video (60–120 s), code repo (public, or organisers added **by 20 Dec**), pitch deck, optional notes (≤1000 chars).
- Demo phone: Samsung Galaxy M55 (Snapdragon 7 Gen 1). Target phone in the pitch: iQOO 16.

## Done

| Date | Commit | What |
|---|---|---|
| 20 Dec 2026 | – | **Phone-testing UI & AI reliability polish.** Fixed cut-off **Progress** button and card spacing on `HomeScreen` (compact `KButton` parameters; **Progress** and **Privacy audit** now sit side-by-side inside the left rail; **Privacy audit** button removed from `ResultsScreen`). Reordered the audience toggle so **Patient summary** opens first, enlarged the summary box with a compact inline status header, and removed noisy fallback/rejected-draft/template-switcher meta text. Removed `"half"` from the number-word filter so `"first/second half"` passes, allowed derived missed/remaining coaching counts, and added a 3-attempt grounded retry pipeline in `AiNoteWriter.write` with varied seed/temperature and Gemma-friendly prompt endings. Added 1 unit test (25 total). |
| 20 Dec 2026 | `ecc2918`–`ded214b` | **Two-audience notes, multilingual patient summary + voice, and post-session coaching report.** Deterministic `CoachingFacts` (`Exercises.kt`/`Tests.kt`) compares each exercise session against the physio's plan: completed vs planned reps, target-reaching reps, average/best angle shortfall (including reverse-direction `KNEE_EXT`), hold vs target, second-half range drop, per-issue counts with late-rep pattern detection, rep-by-rep pass/fail strip, and mechanical cues. Two-audience notes (`Audience.PHYSIO` clinical note + `Audience.PATIENT` plain-language/coaching summary) in `Note.kt` and `AiNote.kt` share the exact same measured + coaching facts and strict number verifier. Patient summary supports four languages (`English`, `हिन्दी`, `தமிழ்`, `తెలుగు`) with verified deterministic templates, target-script check, Unicode-digit normalization, regional spelled-out number-word rejection, and Android TTS read-aloud (`Speaker.speakNote` + `NoteWriter.forSpeech`) on `ResultsScreen` alongside a **Plan vs session** card, segmented audience toggle, language pills, and **Listen / Stop** button. Added 7 unit tests in `CoachingAndMultilingualNoteTest.kt`. |
| 18 Dec 2026 | – | **Progress (history) screen.** A "Progress · trends" button on Home and a "Progress" button on Results open a new screen for the physio: pick a test on the left; on the right see the latest value of that test's headline number, a first-vs-latest line, a trend chart over all saved sessions, and a list of sessions (date, value, note snippet). The trend is built by `data/History.kt` (`headlineMetric`, `trend`) with 3 unit tests. By design it shows **no normal ranges or cut-offs** — only the patient's own numbers. Also fixed the Privacy audit "Permissions requested" row: a long permission list squeezed the label to one character per line (`KV` in `Theme.kt` now shares the row width with the value). |
| 18 Dec 2026 | `f3d7202` | **Exercise mode.** "Home exercises" tab with five exercises: straight leg raise, heel slides, seated knee extension, mini squat, glute bridge. The physio sets each one's sets, reps, target angle and hold on a plan screen (saved as `plan.json`, numbers only). During the exercise the app counts reps against the plan and checks each one: reached the target (±5°), held long enough, didn't go too far, and the guard held (knee straight in a leg raise, thigh on the chair, chest up in a squat). Spoken cues ("Hold", "Keep your knee straight", "Set 1 done"). Results, AI note, saving and video mode all work for exercises. The tab shows each exercise's week so far: sessions, reps, % done correctly. 7 unit tests with simulated movements. Also: the AI checker now catches "one" used as a count ("one stand"). |
| 18 Dec 2026 | – | Study guide brought up to date: AI note, two builds, video mode, sit-to-stand fixes, warnings; exercise mode described as in progress. |
| 18 Dec 2026 | `1d24f5e` | **Video mode.** Run any test on a recorded clip: pick a video, slide to the start point, analyse. Uses the clip's own timestamps; clip is only read, never saved. |
| 18 Dec 2026 | `fe7d6a4` | **On-device AI note.** Language model phrases the note from the measured numbers. A strict checker rejects any draft containing a number that wasn't measured (or a number written as a word) and falls back to the template. Unit tests for the checker. Two builds: `Strido.apk` (no model, user can add one) and `Strido-AI.apk` (model built in, set up on first launch). |
| 18 Dec 2026 | `247ab4d` | **Trustworthy tests.** Sit-to-stand times each stand from the previous one (first stand shown separately, so reaction time no longer skews the average); stopping early reports the real length. Setup warnings for framing, leg visibility, tilt, frame rate and low light. Warnings never block: Start becomes "Start anyway". |
| 17 Dec 2026 | `cd7455f` | **Demo app.** Four live tests (30-s sit-to-stand, Timed Up and Go, knee range of motion, walking timing), skeleton overlay, quality score, confidence labels, template note with number checker, results saved as numbers only, privacy audit screen. No internet permission. |
| Before Round 1 | – | Round 1 pitch deck (14 slides), architecture diagram, study guide (`Strido system guide.html`). |

## Not yet tested on a phone

- **Multilingual TTS & AI summaries:** check whether Hindi, Tamil and Telugu TTS voices are installed on the M55, and how reliably the on-device 1B model follows regional-language prompts vs falling back to the verified templates.
- **AI note:** load time and note speed on the M55 (GPU or CPU fallback); how often drafts pass the number check.
- **Video mode:** whether frames come out upright for portrait and landscape clips; analysis speed for a 35 s 1080p clip.
- **Exercise mode:** everything. The thresholds (start at 30% of the way to the target, ±5° tolerance, guard limits: knee bend >15° in a leg raise, thigh >30° off the chair, trunk >45° forward in a squat, 20° past target is "too deep") are first guesses. Check them on recorded clips and with a physio. Lying exercises need the phone at floor level; check the pose model copes with people lying down.

## Next up

1. **Test exercise mode on the phone**: record each of the five exercises done well and done with the classic mistake (bent knee, short lift, short hold, too deep, leaning); run them through video mode; tune thresholds.
2. **Accuracy check** with recorded clips: true counts and stopwatch times in the filenames, compare with the app's numbers. Evidence for the deck.
3. **Demo video and team video** for the Round 2 form.
4. **Study guide**: keep it in step with the code (exercise mode is built; the new Progress screen is written up in section 8).
5. **Deck updates**: AI note is now built, video mode, exercise mode; remove the phone number from the cover before sharing publicly; decide on the accuracy slide.
6. Later: a per-exercise progress chart for the physio (range over weeks), front-facing setup (knee caving in, hip abduction), shoulder exercises, 60 fps capture, heat check during long sessions.

## Decisions

- **No internet permission, ever.** Android permissions are app-wide; adding one for downloads would break the privacy claim and the audit screen. Models are bundled or added from storage.
- **Warnings, never blocking.** Poor setup lowers confidence labels; the user can always start.
- **The AI only phrases; it never measures.** Every number it writes must match a measurement or the template note is used.
- **Progress shows one number per test and no normal ranges.** The physio reads the trend and interprets it; the app never states what is "good" or "at risk".
- **Gemma 3 1B (int4) is bundled only in `Strido-AI.apk`.** The model file is git-ignored; the Gemma terms notice is shown in the app and shipped as `MODEL_NOTICE.txt`. Pitch material says "on-device AI", not the model name.
- **Exercises come only from the physio's plan.** The app checks form; it doesn't prescribe. Cues are guidance, not a clinical judgement.
- **Commits are authored by the team only** (no Claude co-author line from `1d24f5e` on).

## Build

- `gradlew assembleLiteDebug` → `Strido.apk` (~67 MB)
- `gradlew assembleAiDebug` → `Strido-AI.apk` (~596 MB; needs `app/src/ai/assets/note_model.task`)
- `gradlew testLiteDebugUnitTest` → unit tests (25: AI checker 7, coaching & multilingual notes 8, exercise checker 7, history trend 3)
