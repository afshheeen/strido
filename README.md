# Kadam (demo build)

Phone-camera rehab tests, measured on the phone itself. Kotlin, Jetpack Compose, CameraX, MediaPipe Pose Landmarker (full model, GPU with CPU fallback). Landscape only.

## Install on the phone

1. Phone: Settings → About phone → Software information → tap **Build number** 7 times. Then Developer options → turn on **USB debugging**.
2. Plug the phone into the PC and accept the "Allow USB debugging" prompt.
3. From this folder:

```powershell
.\gradlew.bat installDebug
```

Or copy `..\apk\Kadam.apk` to the phone and open it (allow "install unknown apps" for your file manager).

## What's in it

| Screen | What it does |
|---|---|
| Home | Four tests + Privacy audit |
| Test | Live camera with skeleton, knee angle, quality and level badges, voice countdown, live counter |
| Results | Key number, details with confidence, chart, comparison with last saved session |
| Note | Draft note built only from measured numbers (highlighted), checker shows all numbers match, Approve saves it |
| Privacy audit | Live: photos/videos created = 0, no internet permission, exact files and bytes the app keeps |

Tests: 30 s sit-to-stand (auto stops at 30 s), Timed Up and Go (auto stops when you sit back down), knee range of motion, walking timing (cadence, step time, left vs right).

## Filming tips

- Tripod or books, phone **side-on** to the person, lens at hip height, whole body in frame, 2–4 m away.
- Wait for **Level** to go green (within 2°) and **Quality: Good** before tapping Start.
- Plain wall behind, good light, fitted clothes (loose kurta / saree hides the knee).
- Show the phone screen with `scrcpy` on a laptop, or film over the shoulder with a second phone.
- Turn on airplane mode on camera: the app works the same.
