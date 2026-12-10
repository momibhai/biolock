# BioLock — Face + Fingerprint sign-in (Android demo)

A small, professional Android demo that lets a user **register** and **log in**
using their **face** (live front camera) and the phone's **fingerprint** sensor.

- **Register once:** scan your face, then touch the fingerprint sensor.
- **Log in:** scan your face (a different person is rejected), then touch the
  same finger.
- Built-in **picture guide** explains how to use it (good light, remove glasses,
  one face, hold still, same finger).

Everything runs **on the phone** — no face data leaves the device.

## Technology
- Kotlin, native Android (Gradle)
- **CameraX** — live camera preview
- **ML Kit Face Detection** — finds the face in real time
- **TensorFlow Lite (MobileFaceNet)** — turns a face into a signature and matches it
- **AndroidX BiometricPrompt** — real-time fingerprint scan

## Build
GitHub Actions builds the APK automatically (see `.github/workflows/build.yml`).
The workflow downloads the face model, then runs `gradle :app:assembleDebug`.
The installable APK is published as **BioLock.apk**.

## Notes / honest limits
- The phone's fingerprint sensor confirms *a* registered fingerprint; Android
  does not tell an app *which* finger was used, so "only one specific finger"
  cannot be enforced by the OS. Face recognition provides the per-person identity.
- Camera-photo fingerprint scanning is intentionally **not** used — it is
  unreliable on ordinary phones.
