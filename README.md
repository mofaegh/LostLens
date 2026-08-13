<p align="center">
  <img src="docs/assets/lostlens-icon.png" width="140" alt="LostLens icon">
</p>

<h1 align="center">LostLens</h1>

<p align="center">
  <strong>Find what you've lost.</strong>
</p>

<p align="center">
  An Android computer-vision app for locating lost objects using color clues, reference photos, or both.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/CameraX-Live%20Camera-4285F4" alt="CameraX">
  <img src="https://img.shields.io/badge/MediaPipe-Image%20Embedding-00A67E" alt="MediaPipe">
  <img src="https://img.shields.io/badge/Release-v0.1.0-blue" alt="Release v0.1.0">
</p>

---

## Overview

**LostLens** is a camera-based Android application designed to help users find misplaced everyday objects.

Instead of requiring the user to select from a predefined list of object classes, LostLens works with simple visual clues:

- An approximate **color**
- A **reference photo**
- Or both together

The app analyzes the live camera feed and highlights candidate regions directly on screen.

---

## Screenshots

<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/01-home.png" width="210" alt="LostLens home screen"><br>
      <strong>Home</strong>
    </td>
    <td align="center">
      <img src="docs/screenshots/02-color-search.png" width="210" alt="Color search"><br>
      <strong>Color Search</strong>
    </td>
    <td align="center">
      <img src="docs/screenshots/03-photo-search.png" width="210" alt="Reference photo search"><br>
      <strong>Photo Search</strong>
    </td>
    <td align="center">
      <img src="docs/screenshots/04-color-photo-search.png" width="210" alt="Color and photo search"><br>
      <strong>Color + Photo</strong>
    </td>
  </tr>
</table>

---

## Features

- Live CameraX camera analysis
- HSV-based color matching
- Reference-photo visual search
- Color + photo fusion
- MobileNetV3 visual embeddings
- MediaPipe Image Embedder
- Cosine-similarity comparison
- Coarse-to-fine visual localization
- Stabilized bounding boxes
- Temporal match confirmation
- Fully on-device visual processing
- Jetpack Compose UI

---

## Search Modes

### 🎨 Color Search

Choose an approximate color and LostLens searches the live camera feed for matching regions.

```text
Selected Color
      ↓
HSV Matching
      ↓
Connected Components
      ↓
Candidate Region
      ↓
Bounding Box
```

This mode intentionally uses color only, so different objects with a similar color may also be detected.

### 📷 Reference Photo Search

Provide a photo of the object you want to find.

LostLens creates a visual embedding from the reference image using **MobileNetV3 Small** through **MediaPipe Image Embedder**.

The live camera image is searched using coarse-to-fine regions and cosine similarity.

```text
Reference Photo
      ↓
MobileNetV3 Small
      ↓
1024-D Embedding
      ↓
Camera Candidate Embeddings
      ↓
Cosine Similarity
      ↓
Temporal Confirmation
      ↓
Match Confirmed
```

No predefined object category is required.

### 🎯 Color + Photo Fusion

When both clues are provided, LostLens uses color detection to propose a candidate and visual similarity to verify it.

```text
HSV Color Match
      ↓
Candidate Region
      ↓
MobileNetV3 Verification
      ↓
Visual Similarity
      ↓
Temporal Confirmation
      ↓
Verified Bounding Box
```

This helps reject objects that have the correct color but do not visually resemble the reference object.

---

## Match States

Visual matches are confirmed across multiple scans instead of trusting a single frame.

```text
SEARCHING
    ↓
POSSIBLE_MATCH
    ↓
MATCH_CONFIRMED
```

LostLens also requires repeated weak results before removing an already confirmed match. This reduces flickering and one-frame false detections.

---

## AI & Computer Vision

LostLens v0.1.0 uses:

- **MobileNetV3 Small** as a pretrained visual feature extractor
- **MediaPipe Image Embedder**
- **Cosine similarity**
- **HSV color matching**
- **Connected-component analysis**
- **Bounding-box stabilization**
- **Coarse-to-fine visual localization**
- **Temporal confirmation / hysteresis**

The app does **not** depend on a fixed list of object names or a custom-trained classifier.

---

## On-Device Processing

The visual-search pipeline runs locally on the Android device.

Reference images and live camera frames are processed on-device for feature extraction and matching.

No cloud-based AI inference is required for the core search functionality.

---

## Tech Stack

| Technology | Purpose |
|---|---|
| Kotlin | Application language |
| Jetpack Compose | User interface |
| CameraX | Camera preview and frame analysis |
| MediaPipe Tasks Vision | Image embedding |
| MobileNetV3 Small | Visual feature extraction |
| Android Canvas | Bounding-box overlay |
| HSV Color Space | Approximate color detection |
| Gradle | Build system |

---

## Project Structure

```text
app/
└── src/main/
    ├── assets/
    │   └── mobilenet_v3_small.tflite
    │
    └── java/com/mofaegh/lostlens/
        ├── ai/
        │   └── ImageSimilarityEngine.kt
        │
        ├── camera/
        │   ├── ColorDetectionResult.kt
        │   ├── FrameAnalyzer.kt
        │   └── VisualMatchState.kt
        │
        ├── ui/
        │   ├── colorpicker/
        │   ├── home/
        │   ├── search/
        │   └── theme/
        │
        ├── LostLensApp.kt
        └── MainActivity.kt
```

---

## Installation

### Download the APK

Download the latest APK from:

**[LostLens Releases](https://github.com/mofaegh/LostLens/releases/latest)**

Current release:

`LostLens-v0.1.0.apk`

> Android may display a warning because the APK is distributed directly through GitHub rather than Google Play.

### Build from Source

Clone the repository:

```bash
git clone https://github.com/mofaegh/LostLens.git
cd LostLens
```

Linux/macOS:

```bash
./gradlew assembleDebug
```

Windows:

```powershell
.\gradlew.bat assembleDebug
```

---

## Requirements

- Android 7.0 (API 24) or newer
- Camera access
- A physical Android device is recommended for testing the live search experience

---

## Privacy

Core object-search processing is performed locally on the device.

LostLens does not require cloud AI inference to analyze the reference image or camera feed.

---

## Current Limitations

LostLens v0.1.0 is an MVP.

- Visual similarity is **not a probability score**
- Similar-looking objects may occasionally produce similar embeddings
- Detection quality depends on lighting, angle, distance, and visibility
- Photo-only localization uses search regions rather than a dedicated object detector
- Very small or heavily occluded objects can be difficult to localize
- Current similarity thresholds are empirically tuned rather than calibrated on a large benchmark dataset

---

## Roadmap

Possible future improvements:

- Reference-photo cropping
- Better small-object localization
- Faster visual-search inference
- Dedicated object-region proposal model
- Custom metric-learning model
- Wider real-world calibration
- Automated tests
- Accessibility improvements

---

## Release

### v0.1.0

First public MVP release.

Includes:

- Color-only search
- Reference-photo search
- Color + photo fusion
- CameraX live preview
- MobileNetV3 embeddings
- Bounding-box localization
- Temporal match confirmation
- Signed Android APK

**[Download v0.1.0](https://github.com/mofaegh/LostLens/releases/tag/v0.1.0)**

---

## Author

**Mofaegh**

[GitHub Profile](https://github.com/mofaegh) · [Repositories](https://github.com/mofaegh?tab=repositories)

---

<p align="center">
  Built with Kotlin, Jetpack Compose, CameraX, MediaPipe and MobileNetV3.
</p>