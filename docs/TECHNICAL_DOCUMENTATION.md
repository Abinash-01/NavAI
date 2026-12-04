# NavAI – Technical Architecture & Implementation Documentation

> **Application Name:** NavAI  
> **Package Identifier:** `com.navai.app`  
> **Source Base:** 100% Kotlin  
> **Target SDK:** Android 15 / API Level 37  
> **Minimum Supported SDK:** Android 9.0 (Pie) / API Level 28  

---

## Table of Contents

1. [Development Environment & Build Toolchain](#1-development-environment--build-toolchain)
2. [Android SDK & Build Configuration](#2-android-sdk--build-configuration)
3. [User Interface Framework & Design System](#3-user-interface-framework--design-system)
4. [Application Architecture Pattern](#4-application-architecture-pattern)
5. [Camera Technology & Image Acquisition](#5-camera-technology--image-acquisition)
6. [Machine Learning Engine & Inference Pipeline](#6-machine-learning-engine--inference-pipeline)
7. [Spatial Positioning & Environmental Synthesis](#7-spatial-positioning--environmental-synthesis)
8. [Speech Recognition & Natural Language Processing](#8-speech-recognition--natural-language-processing)
9. [Text-to-Speech Engine & Shielding Architecture](#9-text-to-speech-engine--shielding-architecture)
10. [Haptic Feedback Engine](#10-haptic-feedback-engine)
11. [Location Services & Haversine Distance Mathematics](#11-location-services--haversine-distance-mathematics)
12. [Hardware-Backed Cryptography & Secure Persistence](#12-hardware-backed-cryptography--secure-persistence)
13. [Weather API & Local Caching Subsystem](#13-weather-api--local-caching-subsystem)
14. [Runtime Permissions & Android System Integration](#14-runtime-permissions--android-system-integration)
15. [Concurrency, Threading & Coroutine Dispatchers](#15-concurrency-threading--coroutine-dispatchers)
16. [Comprehensive Technology Verification Table](#16-comprehensive-technology-verification-table)

---

## 1. Development Environment & Build Toolchain

NavAI is developed using modern Android engineering standards with Gradle declarative build configurations.

- **Primary Language:** **Kotlin 2.2.10**  
  Selected for concise null-safety, expressive coroutine concurrency, structured lifecycle handling, and full compatibility with Jetpack Compose.
- **Java Compatibility:** **Java 11 (Bytecode target: 11)**  
  Ensures broad runtime compatibility across Android runtimes from Android 9 (API 28) to Android 15 (API 37).
- **Build System:** **Gradle 8.x** with **Android Gradle Plugin (AGP) 9.5.1**.
- **Version Catalog:** Centralized dependency management via `gradle/libs.versions.toml`. All library versions, plugins, and groups are managed declaratively in one file.
- **Compose Compiler:** Integrated Kotlin Compose Plugin (`org.jetbrains.kotlin.plugin.compose:2.2.10`).

---

## 2. Android SDK & Build Configuration

The Gradle build configuration is defined in `app/build.gradle.kts`:

```kotlin
android {
    namespace = "com.navai.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.navai.app"
        minSdk = 28
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }

    androidResources {
        noCompress += "tflite"
    }
}
```

### Key Technical Parameters:
- **`compileSdk = 37` / `targetSdk = 37`:** Complies against the latest Android 15/16 APIs, incorporating modern privacy safeguards, scoped storage rules, edge-to-edge window insets, and background execution limits.
- **`minSdk = 28`:** Supports 90%+ of active Android devices globally, starting from Android 9 (Pie).
- **`noCompress += "tflite"`:** Instructs the Android asset packaging tool (AAPT) **not to compress** the `.tflite` model file inside the APK. This allows the model binary to be memory-mapped (`mmap`) directly from disk into RAM at zero cost without memory duplication.

---

## 3. User Interface Framework & Design System

NavAI is built **100% declaratively** using **Jetpack Compose** with **Material 3** (`androidx.compose.material3`).

### Key UI Features:
1. **Material Design 3 Theme (`Theme.kt`, `Color.kt`):**
   - High-contrast color scheme optimized for low-vision and partially sighted users.
   - Contrast ratios comply with **WCAG 2.1 AAA** requirements (greater than 7:1 against dark backgrounds).
   - Core colors:
     - Background: Pure Dark `#121212`
     - Surface: Dark Gray `#1E1E1E`
     - High-Contrast Yellow: `#FFD600` (used for primary headers, microphone idle, and subtitles)
     - High-Contrast Cyan: `#00E5FF` (used for camera navigation and assistant tags)
     - Accessible Green: `#00E676` (used for active status badges)
     - Accessible Red: `#FF5252` (used for errors, listening states, and stop buttons)
2. **Display-Only Affordances:**
   - Visual cards and buttons on screen use non-clickable `Surface` containers.
   - Click actions and `Role.Button` semantics are removed from visual indicators, preventing accidental activation while blind users physically explore or grip the glass.
3. **TalkBack Semantic Enhancements:**
   - Elements are enriched using the Compose `semantics` block.
   - Exposes `CustomAccessibilityAction` entries for screen reader users to trigger actions via accessibility menus without needing physical multi-tap gestures.

---

## 4. Application Architecture Pattern

NavAI strictly follows the **Model-View-ViewModel (MVVM)** architectural pattern with **Unidirectional Data Flow (UDF)**.

```
       +---------------------------------------------+
       |                  MainActivity               |
       |  (Permission Dispatch, Window Flags, Root)  |
       +---------------------------------------------+
                              |
       +---------------------------------------------+
       |               Jetpack Compose               |
       |   (HomeScreen / CameraAssistanceScreen)     |
       +---------------------------------------------+
                   ^                     |
     StateFlow     |                     | User Gestures
    (NavAiUiState) |                     v
       +---------------------------------------------+
       |                 MainViewModel               |
       |     (State Holder, Business Logic, UDF)     |
       +---------------------------------------------+
          /           |             |             \
         v            v             v              v
   +-----------+ +-----------+ +-----------+ +------------+
   | TtsManager| |  Offline  | |  Location | |   Weather  |
   | & Speech  | |   Scene   | |  Helper & | |   Service  |
   | Recognizer| |  Manager  | | HomeStore | | (OpenMeteo)|
   +-----------+ +-----------+ +-----------+ +------------+
```

### State Management (`NavAiUiState`):
The state of the entire UI is encapsulated within a single immutable data class:
```kotlin
data class NavAiUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val assistantStatus: String = "Starting NavAI...",
    val recognizedText: String = "",
    val assistantResponse: String = "Welcome to NavAI...",
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isTtsReady: Boolean = false,
    val errorMessage: String? = null,
    val hasAudioPermission: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val isCameraActive: Boolean = false,
    val cameraStatusMessage: String = "",
    val liveSubtitle: String = "",
    val isSpeechMuted: Boolean = false
)
```
- Emitted via `MutableStateFlow<NavAiUiState>` and exposed as read-only `StateFlow<NavAiUiState>`.
- UI observes state via `collectAsState()`, ensuring atomic, thread-safe recompositions.

---

## 5. Camera Technology & Image Acquisition

Camera streaming is implemented with **Android Jetpack CameraX 1.4.1**:
- `androidx.camera:camera-core:1.4.1`
- `androidx.camera:camera-camera2:1.4.1`
- `androidx.camera:camera-lifecycle:1.4.1`
- `androidx.camera:camera-view:1.4.1`

### Camera Pipeline Implementation:
1. **Lifecycle Binding:** In `CameraAssistanceScreen`, CameraX binds to the screen's `LocalLifecycleOwner`.
2. **Camera Selector:** `CameraSelector.DEFAULT_BACK_CAMERA` (uses the device's main wide-angle rear camera).
3. **Preview Use Case:** Bound to `PreviewView` with `PreviewView.ImplementationMode.COMPATIBLE` and `PreviewView.ScaleType.FILL_CENTER`.
4. **ImageAnalysis Use Case:**
   - Configured with `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`. This non-blocking backpressure strategy guarantees that if model inference is in progress, intermediate incoming camera frames are immediately dropped to prevent buffer bloat and memory pressure.
   - Analysis executes on a dedicated background thread pool: `Executors.newSingleThreadExecutor()`.
5. **Frame Preprocessing (`CameraFrameManager`):**
   - Receives `ImageProxy` frames.
   - Extracts bitmap via `ImageProxy.toBitmap()`.
   - Inspects `imageInfo.rotationDegrees` and rotates the bitmap upright using `android.graphics.Matrix.postRotate()`.
   - Scales the image to $320 \times 320$ pixels (`Bitmap.createScaledBitmap()`) matching the neural network's input tensor.
   - Places the processed bitmap into an `AtomicReference<Bitmap?>` slot, atomically recycling the previous unanalyzed bitmap to ensure zero memory leaks.

---

## 6. Machine Learning Engine & Inference Pipeline

### Model Specification:
- **Model Name:** `efficientdet_lite0_int8.tflite`
- **Location:** `app/src/main/assets/efficientdet_lite0_int8.tflite`
- **Model Size:** 4,379,152 bytes (~4.38 MB)
- **Model Architecture:** EfficientDet-Lite0 (BiFPN feature network with compound scaling).
- **Quantization:** **Full INT8 Quantization** (weights and activations are quantized to 8-bit integers for ultra-low latency, reduced thermal footprint, and minimal battery consumption).
- **Inference Runtime:** **TensorFlow Lite (TFLite) 2.16.1** (`org.tensorflow:tensorflow-lite:2.16.1`).

### Tensor Input & Output Structure:
```
+---------------------------------------------------------------+
|                       INPUT TENSOR                            |
| Index: 0 | Name: 'serving_default_images:0'                   |
| Shape: [1, 320, 320, 3] | Type: UINT8 (byte values 0 - 255)   |
+---------------------------------------------------------------+
                               |
                   [EfficientDet-Lite0 INT8]
                  (2 CPU Threads, Local TFLite)
                               |
+---------------------------------------------------------------+
|                      OUTPUT TENSORS                           |
| Output 0: Locations  | Shape: [1, 25, 4] | Bounding Boxes     |
| Output 1: Classes    | Shape: [1, 25]    | COCO Class Indices |
| Output 2: Scores     | Shape: [1, 25]    | Confidence (0-1)   |
| Output 3: Count      | Shape: [1]        | Total Detections   |
+---------------------------------------------------------------+
```

### Execution Strategy:
- **Execution Target:** **On-Device CPU** configured with **2 worker threads** (`Interpreter.Options().setNumThreads(2)`).
- **Zero Cloud Latency:** 100% of tensor computations occur on-device.
- **Pre-Allocated Memory Buffers:** The direct `ByteBuffer` of size $1 \times 320 \times 320 \times 3 = 307,200$ bytes and all output multi-dimensional arrays are allocated once upon initialization in `OfflineObjectDetector`, completely avoiding heap allocation churn and garbage collection pauses during inference.

---

## 7. Spatial Positioning & Environmental Synthesis

### Horizontal Space Partitioning (`PositionAnalyzer`):
Bounding box normalized coordinates ($X \in [0.0, 1.0]$) are converted into spatial positions:
$$\text{center}_X = \frac{X_{\min} + X_{\max}}{2}$$
- $\text{center}_X < 0.333 \implies$ **`ObjectPosition.LEFT`**
- $0.333 \le \text{center}_X \le 0.666 \implies$ **`ObjectPosition.CENTRE`**
- $\text{center}_X > 0.666 \implies$ **`ObjectPosition.RIGHT`**

### Categorization & Mapping (`CocoLabelMap`):
- Class ID `0` $\implies$ `DetectionCategory.Person`
- Class ID `1` $\implies$ `DetectionCategory.Vehicle(VehicleType.BICYCLE)`
- Class ID `2` $\implies$ `DetectionCategory.Vehicle(VehicleType.CAR)`
- Class ID `3` $\implies$ `DetectionCategory.Vehicle(VehicleType.MOTORCYCLE)`
- Class ID `5` $\implies$ `DetectionCategory.Vehicle(VehicleType.BUS)`
- Class ID `7` $\implies$ `DetectionCategory.Vehicle(VehicleType.TRUCK)`
- Other classes $\implies$ `DetectionCategory.Other`

### Natural Language Synthesis (`DetectionSentenceSynthesizer`):
- Eliminates mechanical robotic output.
- Groups persons: 1 person $\rightarrow$ *"A person is visible [position/ahead]"*; 2–3 $\rightarrow$ *"A few people are visible [position/ahead]"*; 4+ $\rightarrow$ *"Several people are visible [position/ahead]"*.
- Identifies specific vehicles (e.g., *"A car is visible on the right"*).
- Combines clauses seamlessly (e.g., *"A few people are visible ahead and a car on the right."*).
- **Strict Accessibility Guardrail:** The synthesizer never generates walking commands (e.g., *"step left"*, *"walk forward"*), preventing hazardous reliance on automated direction.

### Temporal Filtering (`DetectionTemporalFilter`):
- Enforces a minimum confidence threshold of **$0.45$**.
- Applies a **9,000 ms duplicate suppression cooldown** to identical scene strings.
- Allows immediate announcements if the scene changes, preventing user disorientation while maintaining a silent, uncluttered channel when the view is unchanged.

---

## 8. Speech Recognition & Natural Language Processing

### Technology Stack:
- **Engine:** Android Platform `android.speech.SpeechRecognizer`.
- **Implementation:** `SpeechRecognizerManager.kt`.
- **Intent Configuration:** `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` with `EXTRA_LANGUAGE_MODEL = LANGUAGE_MODEL_FREE_FORM`.

### Audio Signal Monitoring:
Implements `RecognitionListener.onRmsChanged()` to expose real-time audio input decibels (`rmsDb: StateFlow<Float>`).

### Command Interpretation (`VoiceCommandHandler`):
A deterministic pattern-matching engine that normalizes user speech and extracts command intents into structured `CommandType` tokens:
- `LOCATION`
- `SET_HOME_LOCATION`, `CHANGE_HOME_LOCATION`, `WHAT_IS_HOME_LOCATION`, `REMOVE_HOME_LOCATION`, `HOW_FAR_FROM_HOME`
- `CONFIRM`, `CANCEL`
- `WEATHER`, `WEATHER_RAIN`, `WEATHER_TOMORROW`
- `TELL_TIME`, `TELL_DATE`, `BATTERY_STATUS`, `TIME_AND_BATTERY`
- `OPEN_CAMERA`, `STOP_SPEAKING`, `HELLO`, `HELP`

Operates completely locally with zero cloud API keys.

---

## 9. Text-to-Speech Engine & Shielding Architecture

### Technology Stack:
- **Engine:** Android Platform `android.speech.tts.TextToSpeech`.
- **Implementation:** `TtsManager.kt`.

### Utterance Lifecycle Tracking:
Implements `UtteranceProgressListener` to monitor `onStart`, `onDone`, and `onError`, maintaining synchronization between audio playback and the live subtitle user interface.

### Protected Speech Shielding:
To protect critical multi-part announcements (such as the long-press location, home distance, and time readout), `TtsManager` implements an atomic protection lock:
```kotlin
fun speakProtected(text: String, onComplete: ((success: Boolean) -> Unit)?) {
    _isProtectedSpeech.value = true
    // Dispatches speech with QUEUE_FLUSH
    // Automatically releases _isProtectedSpeech = false in onDone and onError
}
```
While protected speech is active:
- Standard `speak()` calls are rejected.
- `stop()` calls are ignored.
- Incoming scene vision audio in `SpeechQueueManager` is suppressed.
- `MainViewModel` ignores incoming voice inputs and gesture triggers.
- A 15-second safety coroutine ensures the lock is unconditionally released if the underlying TTS engine fails or hangs.

---

## 10. Haptic Feedback Engine

### Technology Stack:
- **APIs:** `android.os.Vibrator` and `android.os.VibratorManager` (Android 12+ API 31).
- **Implementation:** `HapticFeedbackHelper.kt`.

### Waveform Specifications:
1. **Listening Activation (`vibrateListeningStart`):**
   - One-shot pulse: 35 ms duration at amplitude 120 ($47\%$ intensity).
2. **Quick Information Confirmation (`vibrateQuickInfo`):**
   - Waveform timings: `[0ms, 40ms, 70ms, 40ms]`
   - Amplitudes: `[0, 140, 0, 180]` (distinctive tactile double-pulse).
3. **Error Alert (`vibrateError`):**
   - Waveform timings: `[0ms, 60ms, 80ms, 80ms]`
   - Amplitudes: `[0, 180, 0, 200]` (prominent warning vibration).

*Note on Vehicle Alert Haptics:* The project source code contains no haptic alerts for vehicle detection. Haptics are strictly reserved for tactile interaction feedback.

---

## 11. Location Services & Haversine Distance Mathematics

### Location Acquisition (`LocationHelper`):
- Uses Android `android.location.LocationManager` with `GPS_PROVIDER`, `NETWORK_PROVIDER`, and `PASSIVE_PROVIDER`.
- Employs a tiered lookup:
  1. Checks for a cached last known location that is less than 90 seconds old.
  2. If stale or absent, registers a single-shot location listener with an 8-second coroutine timeout (`withTimeoutOrNull(8000L)`).
- Performs reverse geocoding using `android.location.Geocoder.getFromLocation()` to extract street, neighborhood, city, and country details without third-party mapping SDKs.

### Spherical Distance Formula (`LocationFormatter`):
The distance between current coordinates $(\phi_1, \lambda_1)$ and saved home coordinates $(\phi_2, \lambda_2)$ is computed using the Great-Circle Haversine formula:
$$\Delta\phi = \frac{(\phi_2 - \phi_1) \cdot \pi}{180}, \quad \Delta\lambda = \frac{(\lambda_2 - \lambda_1) \cdot \pi}{180}$$
$$a = \sin^2\left(\frac{\Delta\phi}{2}\right) + \cos\left(\frac{\phi_1 \cdot \pi}{180}\right) \cdot \cos\left(\frac{\phi_2 \cdot \pi}{180}\right) \cdot \sin^2\left(\frac{\Delta\lambda}{2}\right)$$
$$c = 2 \cdot \text{atan2}\left(\sqrt{a}, \sqrt{1 - a}\right)$$
$$d = 6,371,000 \cdot c \quad (\text{metres})$$

---

## 12. Hardware-Backed Cryptography & Secure Persistence

### Technology Stack:
- **Keystore Provider:** `AndroidKeyStore`.
- **Algorithm:** **AES-256-GCM** (`AES/GCM/NoPadding`).
- **Authentication Tag:** 128-bit authentication tag.
- **Key Alias:** `NavAIHomeLocationKey`.
- **Implementation:** `HomeLocationStore.kt`.

### Security Workflow:
```
[User Coordinates]
       |
  (JSON Model)
       |
       v
+--------------------------------------------------------------+
|                    Android KeyStore                          |
|  - Alias: 'NavAIHomeLocationKey'                             |
|  - Algorithm: AES-256 in GCM Mode with No Padding            |
|  - Hardware Security Module (HSM) / Secure Element           |
+--------------------------------------------------------------+
       |
  [Cipher.doFinal()]
       |
       v
[12-byte Random IV] + [AES-GCM Ciphertext + 128-bit Tag]
       |
  (Base64 Encoding)
       |
       v
[Private SharedPreferences: 'navai_home_secure_prefs']
```
Coordinates are never written to disk in plain text. Even if a physical device backup or file extraction is attempted, the data cannot be decrypted without access to the device's hardware-backed Secure Element.

---

## 13. Weather API & Local Caching Subsystem

### Technology Stack:
- **Service Provider:** Open-Meteo Open Weather Forecast API (`https://api.open-meteo.com/v1/forecast`).
- **Connection Framework:** Standard Java `java.net.HttpURLConnection` over TLS.
- **Zero API Key Requirement:** Publicly accessible, free tier, zero billing configuration.
- **Implementation:** `WeatherService.kt`, `WeatherCodeInterpreter.kt`, `WeatherResponseSynthesizer.kt`.

### Request Parameters:
```
https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f
  &current=temperature_2m,apparent_temperature,precipitation,weather_code
  &hourly=temperature_2m,precipitation_probability,precipitation,weather_code
  &daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max
  &timezone=auto
```

### Local Caching Mechanism:
- In-memory cache stores the parsed `WeatherForecast` alongside the query timestamp.
- **TTL Window:** 15 minutes (`DEFAULT_CACHE_DURATION_MS = 15 * 60 * 1000L`).
- **Spatial Radius:** 2,000 metres (`MAX_CACHE_DISTANCE_METRES = 2_000f`).
- If a query arrives within 15 minutes and the user has moved less than 2 km, the cached forecast is returned instantly without generating a network request.

---

## 14. Runtime Permissions & Android System Integration

The application manifest (`app/src/main/AndroidManifest.xml`) requests permissions only when required:
- `android.permission.RECORD_AUDIO`: Voice command recognition.
- `android.permission.CAMERA`: Vision-based navigation.
- `android.permission.VIBRATE`: Tactile haptic pulses.
- `android.permission.ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION`: GPS location and distance queries.
- `android.permission.INTERNET`: Open-Meteo weather forecast queries.

### Modern Permission Dispatching:
Handled in `MainActivity` using AndroidX Activity Result contracts:
- `ActivityResultContracts.RequestPermission()` for Single Permissions (Audio, Camera).
- `ActivityResultContracts.RequestMultiplePermissions()` for Location permissions.

---

## 15. Concurrency, Threading & Coroutine Dispatchers

NavAI utilizes **Kotlin Coroutines** with structured lifecycle concurrency:
- **`Dispatchers.Main`:** UI state transitions, Compose recomposition, `SpeechRecognizerManager` callbacks, and Android Window flag updates.
- **`Dispatchers.Default`:** Continuous ML sampling loop in `OfflineSceneManager`, TFLite inference execution, and Haversine distance computations.
- **`Dispatchers.IO`:** Android Geocoder lookups, `SharedPreferences` disk writes, and Open-Meteo HTTP requests.
- **Dedicated Thread Pool:** CameraX frame buffer rotation and scaling run on an isolated `Executors.newSingleThreadExecutor()`, preventing frame conversion from blocking the UI thread.

---

## 16. Comprehensive Technology Verification Table

| Technology / Component | Exact Implementation in NavAI | Verification Source |
| :--- | :--- | :--- |
| **Language** | Kotlin 2.2.10 | `gradle/libs.versions.toml` |
| **Java Compatibility** | Java 11 | `app/build.gradle.kts` |
| **Android SDK** | `compileSdk 37`, `minSdk 28`, `targetSdk 37` | `app/build.gradle.kts` |
| **UI Toolkit** | Jetpack Compose (BOM 2026.02.01) + Material 3 | `gradle/libs.versions.toml` |
| **Architecture** | MVVM with Unidirectional Data Flow (UDF) | `MainViewModel.kt`, `NavAiUiState` |
| **Camera Framework** | Jetpack CameraX 1.4.1 (`camera-camera2`, `camera-lifecycle`) | `app/build.gradle.kts` |
| **ML Inference Framework** | TensorFlow Lite 2.16.1 | `gradle/libs.versions.toml` |
| **ML Model File** | `efficientdet_lite0_int8.tflite` (~4.38 MB) | `app/src/main/assets/` |
| **Model Quantization** | Full INT8 Quantization (TFL3 FlatBuffer) | `EfficientDetModelValidationTest.kt` |
| **Model Input Dimension** | $1 \times 320 \times 320 \times 3$ UINT8 (307,200 bytes) | `OfflineObjectDetector.kt` |
| **Model Output Count** | 4 Tensors: Locations `[1, 25, 4]`, Classes `[1, 25]`, Scores `[1, 25]`, Count `[1]` | `OfflineObjectDetector.kt` |
| **Execution Hardware** | On-Device CPU (2 threads via TFLite options) | `OfflineObjectDetector.kt` |
| **Speech Recognition** | Platform `SpeechRecognizer` (Free-form model) | `SpeechRecognizerManager.kt` |
| **Text-to-Speech Engine**| Platform `TextToSpeech` with protected speech lock | `TtsManager.kt` |
| **Haptic Feedback** | `Vibrator` & `VibratorManager` (OneShot & Waveform) | `HapticFeedbackHelper.kt` |
| **Location Provider** | `LocationManager` (GPS, Network, Passive) | `LocationHelper.kt` |
| **Distance Formula** | Haversine Spherical Great-Circle Formula | `LocationFormatter.kt` |
| **Local Storage** | Android `SharedPreferences` | `HomeLocationStore.kt` |
| **Encryption** | Android KeyStore AES-256-GCM (128-bit tag, 12-byte IV) | `HomeLocationStore.kt` |
| **Weather API** | Open-Meteo REST API (HTTP via `HttpURLConnection`) | `WeatherService.kt` |
| **Weather Caching** | 15-minute TTL, 2 km radius | `WeatherService.kt` |
