# wordly! — 100% Offline English Voice Keyboard for Android

<p align="center">
  <strong>Instant on-device English voice-to-text with zero cloud dependencies, zero latency, and zero tracking.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-black?style=flat-square" alt="Platform" />
  <img src="https://img.shields.io/badge/Architecture-ARM64--v8a-black?style=flat-square" alt="Architecture" />
  <img src="https://img.shields.io/badge/Models-%3C%201%20GB%20INT8-purple?style=flat-square" alt="Models" />
  <img src="https://img.shields.io/badge/Privacy-100%25%20Air--Gapped-emerald?style=flat-square" alt="Privacy" />
  <img src="https://img.shields.io/badge/License-Apache%202.0%20%2F%20MIT-blue?style=flat-square" alt="License" />
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.jpg" alt="Wordly Showcase" width="100%" />
</p>

---

## Overview

**Wordly** (`wordly!`) is an open-source, private Android Input Method Editor (keyboard) that runs speech recognition entirely on your device. Powered by the official `sherpa-onnx` C++ engine and Silero VAD, Wordly loads speech models directly into RAM the instant the keyboard opens—giving you near-instant voice dictation without cold-start lags or network requests.

### Core Highlights

- **100% Air-Gapped & Private:** Microphone audio is converted to text in volatile phone memory and discarded immediately. No audio files or transcripts ever touch storage or the internet.
- **Pre-Warmed in RAM:** Rather than waiting until you tap the mic, Wordly loads the speech weights as soon as the keyboard appears on screen. Voice typing starts the millisecond you speak.
- **Silero VAD Intelligence:** Automatically detects human speech boundaries and breathing pauses up to 15 seconds, preventing cut-offs during natural sentences.
- **Two Flagship English Models Under 1 GB:**
  1. **NVIDIA Parakeet TDT 0.6B v2 INT8** (~663 MB) — Default #1 on the Open ASR Leaderboard (~6.0% WER), featuring fast non-autoregressive CPU decoding and native punctuation.
  2. **Whisper Distil-Large v3.5 INT8** (~986 MB) — Distilled Whisper Large-v3 English model for noisy environments and complex accents under 1 GB.
- **Rule-Based English Formatting:** Automatic sentence capitalization and optional filler-word cleanup (`um`, `uh`) done strictly on-device.
- **Aesthetic Black & White Design:** High-contrast minimalist theme paired with a signature purple-to-pink gradient (`#7C3AED` to `#EC4899`) on the exclamation mark dot, voice visualizer, and mic button.
- **Completely Free:** No ads, no subscriptions, no accounts, and no telemetry.

---

## Architecture & How It Works

```text
┌────────────────────────────────────────────────────────────────────────┐
│                        Wordly Android System                           │
├──────────────────────────────┬─────────────────────────────────────────┤
│    Compose App / Model Lab   │        Wordly InputMethodService        │
│   • Guided 4-Step Setup      │   • RAM Pre-Warming on View Open        │
│   • Model Manager & Verifier │   • RMS-Driven Gradient Voice Bar       │
│   • Live Voice Testing & RAM │   • Punctuation Strip (. , ? ! ')       │
│   • Light / Dark Mode Toggle │   • Tap or Hold-to-Talk Mic Control     │
└──────────────┬───────────────┴────────────────────┬────────────────────┘
               │                                    │
               ▼                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                        Local Speech Pipeline                           │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │ AudioCaptureController (16 kHz 16-bit Mono PCM AudioRecord)    │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   ▼                                    │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │ SherpaOfflineVadEngine + Silero VAD (Pause Segmentation)       │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   ▼                                    │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │ OfflineRecognizer (sherpa-onnx static-link ORT C++ INT8)       │   │
│   │ • Parakeet TDT v2 (FastConformer Transducer)                   │   │
│   │ • Whisper Distil-Large v3.5 (Transformer Encoder/Decoder)      │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   ▼                                    │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │ TextFormatter (Auto-Caps, um/uh Cleanup, Punctuation)          │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   ▼                                    │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │ Android InputConnection (Committed directly into active app)   │   │
│   └────────────────────────────────────────────────────────────────┘   │
└────────────────────────────────────────────────────────────────────────┘
```

---

## Supported Offline Speech Models

| Model | Size (Disk) | Format | Benchmarks | Best For |
| :--- | :---: | :---: | :---: | :--- |
| **NVIDIA Parakeet TDT 0.6B v2** *(Default)* | ~663 MB | INT8 ONNX | ~6.0% WER (Open ASR #1) | Daily typing, speed, lowest CPU usage, fast sentences |
| **Whisper Distil-Large v3.5** | ~986 MB | INT8 ONNX | Whisper Large-v3 level | Noisy environments, heavy accents, technical vocabulary |

*Both models bundle `silero_vad.onnx` (~1.8 MB) with SHA-256 integrity verification and resumable downloads.*

---

## Getting Started

### Requirements
- **OS:** Android 8.0 (API 26) or higher.
- **CPU:** ARM64-v8a 64-bit device.
- **RAM:** 8 GB or more recommended (runs comfortably alongside daily apps).
- **Storage:** ~1.2 GB free space for model weights and safety buffer.

### 1. Build & Install the APK

#### Option A: Inside Google AI Studio
1. Open the **Settings / Export** menu.
2. Click **Generate APK** (or **Build APK**).
3. Transfer and install the generated `.apk` on your phone *(allow "Install unknown apps" if prompted)*.

#### Option B: Via Android Studio / CLI
1. Clone or export the project repository:
   ```bash
   git clone https://github.com/your-username/wordly.git
   cd wordly
   ```
2. Build the debug APK using Gradle:
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. Install on your connected USB-debugging device:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

### 2. First-Time Setup on Device
1. Open the **Wordly** app from your home screen.
2. Complete the quick 4-step checklist:
   - **Step 1:** Allow microphone permission.
   - **Step 2:** Enable **Wordly Voice Keyboard** in Android Keyboard Settings.
   - **Step 3:** Select **Wordly Voice Keyboard** as your active input method.
   - **Step 4:** Download your preferred speech model (Parakeet v2 ~663 MB recommended).
3. Tap inside any app (Notes, WhatsApp, Chrome, Email) and tap the mic button to start voice-typing!

---

## Keyboard Controls & Settings

- **Microphone Button:** Tap once to start/stop, or switch to **Hold to Talk** in Settings.
- **Model Switcher Pill:** When both models are installed, tap the model badge (`Parakeet v2` / `Distil-v3.5`) in the keyboard header to cycle models instantly.
- **Punctuation Strip:** Tap `.`, `,`, `?`, `!`, or `'` for instant one-touch punctuation.
- **Globe Key:** Quickly switch between Wordly and your standard typing keyboard (Gboard, Samsung Keyboard, etc.).
- **Voice Bar Themes:** Customize the multi-bar equalizer gradient between Purple-Pink, Emerald Pulse, Solar Flare, Aurora, and Monochrome Mist.

---

## Privacy & Security Guarantee

Wordly was engineered around an absolute air-gap philosophy:
- **No Network Permissions in the Core Engine:** Once model weights are downloaded from Hugging Face, no internet connection is ever needed or used.
- **No Analytics / Telemetry:** There are zero tracking SDKs, crash reporters, or usage analytics.
- **No Transcript Logging:** Audio buffers exist solely in volatile memory during active recording and are cleared immediately after processing.

---

## License

This project is licensed under the Apache License 2.0. Underlying model weights are authored by NVIDIA (CC BY 4.0) and OpenAI/Distil-Whisper, exported and optimized for mobile by the `sherpa-onnx` project.
