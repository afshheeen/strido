# Strido (demo build)

Phone-camera rehab tests, measured on the phone itself. Kotlin, Jetpack Compose, CameraX, MediaPipe Pose Landmarker (full model, GPU with CPU fallback). Landscape only.

## Install on the phone

1. Phone: Settings → About phone → Software information → tap **Build number** 7 times. Then Developer options → turn on **USB debugging**.
2. Plug the phone into the PC and accept the "Allow USB debugging" prompt.
3. From this folder:

```powershell
.\gradlew.bat installDebug
```

Or copy `..\apk\Strido.apk` to the phone and open it (allow "install unknown apps" for your file manager).

## What's in it

| Screen | What it does |
|---|---|
| Home | Four tests + Privacy audit |
| Test | Live camera with skeleton, knee angle, quality and level badges, voice countdown, live counter |
| Results | Key number, details with confidence, chart, comparison with last saved session |
| Note | Draft note built only from measured numbers (highlighted), checker shows all numbers match, Approve saves it |
| Privacy audit | Live: photos/videos created = 0, no internet permission, exact files and bytes the app keeps |

Tests: 30 s sit-to-stand (auto stops at 30 s), Timed Up and Go (auto stops when you sit back down), knee range of motion, walking timing (cadence, step time, left vs right).

## On-device AI note (optional)

Strido writes the progress note with a small language model that runs on the phone. There are two builds:

- **Strido-AI.apk** (~600 MB) has the model built in. On first launch it spends about half a minute setting it up, then works offline. Needs ~1.1 GB free.
- **Strido.apk** (~67 MB) has no model. The app has no internet permission, so you add the model file yourself:

To build the AI version, put `gemma3-1b-it-int4.task` at `app/src/ai/assets/note_model.task` (git-ignored) and run `gradlew assembleAiDebug`. To add a model to the small version:

1. Download a MediaPipe LLM `.task` model, for example **Gemma3-1B-IT int4** (about 0.5 GB) from the `litert-community` page on Hugging Face. You have to accept the model's licence there first.
2. Put the file on the phone (USB, Quick Share or Drive).
3. In Strido, on the home screen: **On-device AI → + Add model file** and pick it. The app copies it into its private storage and loads it (GPU first, CPU if the GPU fails).

After a test, the AI rewrites the measured numbers as a note. Every number in its draft is checked against the measurements; if it writes any number that wasn't measured (or writes a number as a word), the draft is rejected and the template note is used. Without a model, the template note is used.

## Filming tips

- Tripod or books, phone **side-on** to the person, lens at hip height, whole body in frame, 2–4 m away.
- Wait for **Level** to go green (within 2°) and **Quality: Good** before tapping Start.
- Plain wall behind, good light, fitted clothes (loose kurta / saree hides the knee).
- Show the phone screen with `scrcpy` on a laptop, or film over the shoulder with a second phone.
- Turn on airplane mode on camera: the app works the same.
