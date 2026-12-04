# NavAI – AI-Powered Accessibility Assistant

**An offline-first Android accessibility application designed to assist visually impaired users through on-device AI, voice feedback, and accessible touch interactions.**

<p align="center">
  <img src="docs/screenshots/navai-logo.jpeg" alt="NavAI Logo" width="160"/>
</p>

<p align="center">
  <b>Making everyday smartphone interactions more accessible.</b>
</p>

---

## About the Project

NavAI is an Android application developed to make visual information more accessible to people who are blind or visually impaired.

It uses the smartphone's built-in camera, GPS, and speech capabilities to provide real-time information through voice feedback. The application combines on-device object detection, text recognition, location assistance, and weather information in a single accessible interface.

A key design principle behind NavAI is **offline-first functionality**. Its core vision and text-recognition features run directly on the device, reducing dependence on internet connectivity and cloud-based processing.

## Screenshots

<p align="center">
  <img src="docs/screenshots/welcome.jpeg" width="250" alt="NavAI Welcome Screen"/>
  <img src="docs/screenshots/navigation.jpeg" width="250" alt="Camera Navigation"/>
</p>

<p align="center">
  <img src="docs/screenshots/ocr.jpeg" width="250" alt="Text Reading"/>
  <img src="docs/screenshots/interface.jpeg" width="250" alt="NavAI Interface"/>
</p>

*Replace these image paths with the filenames of your actual screenshots.*

---

## Key Features

### 1. AI-Powered Camera Navigation
- Detects common objects using an on-device AI model.
- Identifies object positions as left, centre, or right.
- Provides spoken descriptions of detected surroundings.
- Uses temporal filtering and smart narration to reduce repetitive announcements.
- Supports offline object detection.

### 2. Offline Text Recognition (OCR)
- Recognizes printed English text using Google ML Kit Text Recognition v2.
- Uses a bundled Latin recognition model.
- Processes camera frames locally.
- Reads recognized text aloud.
- Supports repeated manual scanning.

### 3. Location Assistance
- Retrieves the device's current GPS coordinates.
- Supports saving a home location.
- Calculates the distance between the current location and saved home.
- Uses the Haversine formula for distance calculation.
- Supports offline coordinate-based distance calculations when GPS data is available.

### 4. Weather Information
- Retrieves weather information using Open-Meteo.
- Provides weather descriptions and temperature.
- Stores previously retrieved weather information for offline access.
- Requires internet connectivity to retrieve fresh weather updates.

### 5. Odia and English Language Support
- Supports Odia and English voice feedback.
- Uses Android's system Text-to-Speech engine.
- Provides localized announcements and voice interaction.
- Odia is the default application language.

### 6. Accessible Interaction
- Touch gestures for navigating application features.
- Voice commands for supported operations.
- Haptic feedback for important interactions.
- Spoken instructions to improve accessibility.

---

## Technology Stack

| Technology | Purpose |
|---|---|
| Kotlin | Primary programming language |
| Jetpack Compose | Android user interface |
| Material 3 | UI design system |
| CameraX | Camera integration |
| TensorFlow Lite | On-device object detection |
| EfficientDet-Lite0 INT8 | Pre-trained object detection model |
| Google ML Kit | Text recognition |
| Android Text-to-Speech | Voice announcements |
| Android Speech Recognition | Voice command input |
| Android Location APIs | GPS-based location assistance |
| Open-Meteo API | Weather information |
| SharedPreferences | Local information storage |

---

## AI Model

NavAI uses **EfficientDet-Lite0 INT8**, a lightweight, pre-trained object detection model based on the COCO dataset.

Model configuration:

- Model: EfficientDet-Lite0 INT8
- Framework: TensorFlow Lite
- Input resolution: 320 × 320
- Object categories: 80 COCO classes
- Execution: On-device CPU inference
- CPU threads: 2

The application uses position analysis, temporal filtering, and narration filtering to convert detection results into meaningful spoken guidance.

The reported model inference time is approximately 45–65 milliseconds under tested conditions. This represents model inference time, not total camera-to-voice response time.

---

## System Architecture

NavAI follows an organized, modular Android architecture using Kotlin, Jetpack Compose, and MVVM.

The camera navigation pipeline:

```text
CameraX
   |
   v
CameraFrameManager
   |
   v
OfflineSceneManager
   |
   v
OfflineObjectDetector
   |
   v
PositionAnalyzer
   |
   v
DetectionTemporalFilter
   |
   v
SmartNarrationFilter
   |
   v
DetectionSentenceSynthesizer
   |
   v
SpeechQueueManager
   |
   v
Text-to-Speech
```

The OCR pipeline uses CameraX frames and Google ML Kit Text Recognition, followed by text stabilization and speech output.

---

## Offline Capabilities

NavAI is designed with an offline-first approach.

| Feature | Offline Support |
|---|---|
| Object detection | Yes |
| English OCR | Yes |
| GPS coordinate acquisition | Yes, when satellite reception is available |
| Distance calculation | Yes |
| Saved home location | Yes |
| Previously cached weather | Yes |
| Fresh weather updates | Requires internet |
| New place-name lookup | May require internet |

Camera frames used for object detection and OCR are processed locally on the device.

---

## Installation

### Option 1: Download the APK

Download the latest release:

**[Download NavAI v1.0.0](https://github.com/Abinash-01/NavAI/releases/latest)**

1. Download the APK file.
2. Open the downloaded file on your Android device.
3. Allow installation from the source if Android requests permission.
4. Complete installation.
5. Launch NavAI and grant the required permissions.

### Option 2: Build from Source

Clone the repository:

```bash
git clone https://github.com/Abinash-01/NavAI.git
```

Open the project in Android Studio.

Allow Gradle to synchronize the project and download the required dependencies.

Build the application:

```bash
./gradlew assembleDebug
```

On Windows PowerShell:

```powershell
.\gradlew.bat assembleDebug
```

The generated debug APK will be available at:

```text
app/build/outputs/apk/debug/
```

---

## Requirements

- Android 9.0 (API 28) or later.
- Android device with a camera.
- Location hardware for GPS-based assistance.
- Microphone for voice commands.
- Text-to-Speech support for spoken feedback.
- Internet connectivity for fresh weather information and online place-name lookup.

---

## Limitations

NavAI is an assistive application and is not a replacement for a mobility aid, guide dog, or independent safety judgement.

Current limitations include:

- Object detection performance can be affected by poor lighting, occlusion, and camera visibility.
- Object positions indicate their position in the camera view, not exact physical distance.
- Object detection does not guarantee collision avoidance.
- OCR currently supports English/Latin text, not Odia text.
- Fresh weather information requires an internet connection.
- New place-name lookups may require internet connectivity.

---

## Testing

The application has been built and tested on a physical Android smartphone.

The project also includes unit tests covering important components, including:

- Object detection.
- Position analysis.
- Detection filtering.
- OCR processing.
- Speech management.
- Language localization.
- Location calculations.
- Weather processing.
- Gesture recognition.

---

## Future Improvements

Potential future enhancements include:

- Odia text recognition.
- Improved obstacle awareness.
- Traffic signal recognition.
- More advanced navigation assistance.
- Emergency assistance features.
- Additional language support.

---

## Developer

**Created independently as a personal Android development project.**

**Project:** NavAI  
**Platform:** Android  
**Language:** Kotlin  
**Repository:** [Abinash-01/NavAI](https://github.com/Abinash-01/NavAI)

---

*NavAI — Making the world more accessible, one interaction at a time.*
