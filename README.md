# Strido

**On-device physiotherapy assessment and guided home-exercise tracking using only a phone camera — completely offline, with zero video saved.**

Built by **Team Cold Chocolate** (SSN) for the **iQOO Builders Cup (Healthtech track)**.

---

## Why Strido?

Physiotherapy progress often relies on stopwatches, subjective visual estimates, and unmonitored home exercises between clinic visits. Recording patients on cloud-connected apps introduces privacy risks and fails in clinics or homes with unreliable connectivity.

**Strido** turns a standard Android phone into an offline clinical movement analyser:
- Measures validated mobility tests and home exercises directly on the phone using on-device pose estimation.
- Gives real-time visual skeleton tracking, live joint angles, setup quality checks, and spoken form cues.
- Generates clinician-ready progress notes verified against exact measured numbers.
- Guarantees privacy by design: **no internet permission**, **no video recording**, and a built-in **Privacy Audit** screen to prove it live on the device.

---

## Key Features

### 1. Clinic Mobility Tests
- **30-Second Sit-to-Stand (STS):** Counts completed stands in 30 s, per-stand cycle duration (average, fastest, slowest), first-stand reaction time, and first-to-last-third fatigue slow-down.
- **Timed Up and Go (TUG):** Measures total time with approximate phase splits (stand, walk out, turn, walk back, sit) and auto-stops once seated.
- **Knee Range of Motion (ROM):** Tracks peak knee flexion (median of best 3 bends), best straightening, bend count, and a knee-angle curve over time.
- **Walking Timing (Gait):** Measures cadence (steps/min), average step time, step-time variability (CV%), and left vs. right step symmetry.

### 2. Guided Home Exercises & Clinician Plan
- Five knee and lower-limb rehab exercises: **Straight leg raise**, **Heel slides**, **Seated knee extension**, **Mini squat**, and **Glute bridge**.
- **Physio Plan Editor:** Clinicians configure active exercises, sets, reps, target angle, and hold duration (saved locally as `plan.json`).
- **Real-Time Form Checks & Spoken Cues:** Counts reps against the plan, checks target angle (±5°), hold duration, excessive depth, and posture guards (e.g., keeping the knee straight, thigh on the chair, or chest upright) with live voice feedback.
- **Weekly Progress Summary:** Tracks sessions, total reps, and percentage performed correctly over the past 7 days.

### 3. Capture Quality & Trustworthy Measurements
- Non-blocking setup checks for whole-body framing, leg visibility, phone tilt (gravity sensor), frame rate, and lighting.
- Every metric carries a confidence label (**High**, **Medium**, or **Low**) adjusted by capture quality.
- Smooth One Euro filtering reduces landmark jitter while preserving responsiveness.

### 4. Verified Clinical Progress Notes
- Automatically drafts a concise progress note comparing the current test with the patient's previous saved session.
- **Strict Number Checker:** Every number written in a note is cross-checked against actual measurements. When an optional on-device LLM is loaded, any draft containing an unmeasured number (or number written as a word) is automatically rejected in favour of the deterministic verified template.
- Notes are only saved once reviewed and approved by the clinician.

### 5. Privacy by Design
- `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, storage, and `RECORD_AUDIO` permissions are explicitly removed in `AndroidManifest.xml`.
- CameraX binds only `Preview` and `ImageAnalysis` — there is no photo or video capture path in the codebase.
- **Privacy Audit Screen:** Displays live permissions requested, photos/videos created by Strido (`0`), and exact files/bytes stored in private app storage (`sessions.json`, `plan.json`).

---

## Tech Stack & Architecture

- **Language & UI:** Kotlin, Jetpack Compose (Material 3), landscape-first clinical layout
- **Camera & Vision:** Android CameraX (`1.4.2`), MediaPipe Pose Landmarker (`tasks-vision`, full BlazePose model, GPU delegate with automatic CPU fallback)
- **Signal Processing:** One Euro filter, pixel-space joint kinematics, side-selection hysteresis
- **Audio:** Android `TextToSpeech` for countdowns and live exercise cues
- **Optional On-Device LLM:** MediaPipe GenAI (`tasks-genai`, GPU with CPU fallback)

```text
app/src/main/java/com/coldchocolate/strido/
├── MainActivity.kt        # Fullscreen landscape host & camera permission flow
├── StridoController.kt    # Coordinates camera/feed, pose engine, test runs & state
├── pose/                  # CameraX binding, PoseEngine, kinematics, QualityCheck, VideoSource
├── tests/                 # Clinic test state machines (Tests.kt) & exercise checker (Exercises.kt)
├── data/                  # SessionStore, PlanStore, StorageAuditor, NoteWriter & AiNoteWriter
└── ui/                    # Home, Test/Exercise runner, Plan editor, Results, Privacy Audit
```

---

## Getting Started

### Prerequisites
- **Android device:** Android 9+ (`minSdk 28`), `arm64-v8a` architecture, rear or front camera
- **Development machine:** JDK 17 and Android SDK (compile/target SDK 35)

### Build & Run from Source

1. Clone the repository and open it in Android Studio (or use the Gradle wrapper from the terminal):
   ```bash
   git clone https://github.com/afshheeen/strido.git
   cd strido
   ```
2. Connect an Android phone with **USB debugging** enabled (Settings → Developer options → USB debugging).
3. Build and install the app:
   ```bash
   ./gradlew installLiteDebug
   ```
   *(On Windows PowerShell: `.\gradlew.bat installLiteDebug`)*

### Other Useful Gradle Commands
- **Build APK:** `./gradlew assembleLiteDebug` → outputs `app/build/outputs/apk/lite/debug/Strido-lite-debug.apk`
- **Run unit tests:** `./gradlew testLiteDebugUnitTest` (runs the 14 unit tests covering the AI number checker and simulated exercise movements)

### Optional: On-Device AI Note Model
Out of the box, Strido generates verified progress notes using its deterministic clinical template with zero extra setup. To enable LLM-phrased notes completely offline:
- Obtain a MediaPipe `.task` instruction model (e.g., Gemma 3 1B IT int4) and either:
  - Import it on the phone via **Home → On-device AI → + Add model file (.task)**, or
  - Place it at `app/src/ai/assets/note_model.task` (git-ignored) and build with `./gradlew assembleAiDebug`.

---

## Using Strido (Setup Tips)

1. **Position the phone:** Mount or prop the phone in **landscape**, side-on to the patient, lens roughly at hip height (or floor level for lying exercises), 2–4 m away so the full body is in frame.
2. **Check the live badges:** Wait until **Level** is green (within 2°) and **Quality** reads **Good**. Good room lighting and fitted clothing improve joint tracking.
3. **Run a test or exercise:** Tap **Start test** for the 3-2-1 voice countdown and live tracking. Most tests stop automatically on completion, or you can tap **Stop** / **Finish** at any time.
4. **Review & approve:** Inspect the metrics, confidence labels, chart, and drafted note, then tap **Approve note** to save numbers and text locally.
5. **Verify privacy anytime:** Open **Privacy audit** from the Home or Results screen (even in Airplane Mode) to confirm zero media saved and zero network permissions.
