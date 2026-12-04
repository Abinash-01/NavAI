# NavAI – Comprehensive Feature Documentation

> **Application Name:** NavAI  
> **Package Name:** `com.navai.app`  
> **Platform:** Android (API Level 28 to 37)  
> **Target Audience:** Visually impaired individuals, blind users, low-vision users, orientation and mobility (O&M) specialists, and accessibility researchers.  
> **Safety Notice:** NavAI is an assistive software prototype designed for situational awareness. It **does not replace** primary mobility aids such as a white cane, guide dog, tactile paving, or auditory orientation skills.

---

## Table of Contents

1. [Welcome Screen & Branding](#1-welcome-screen--branding)
2. [Camera Navigation](#2-camera-navigation)
3. [Offline Object Detection](#3-offline-object-detection)
4. [Person Detection & Approximate People Counting](#4-person-detection--approximate-people-counting)
5. [Vehicle Detection](#5-vehicle-detection)
6. [Object Positioning (Left, Centre, Right)](#6-object-positioning-left-centre-right)
7. [Environmental Descriptions Through Voice](#7-environmental-descriptions-through-voice)
8. [Text-to-Speech (TTS) Engine](#8-text-to-speech-tts-engine)
9. [Speech Recognition & Voice Commands](#9-speech-recognition--voice-commands)
10. [Touch Gestures (Double-Tap, Triple-Tap, Long-Press)](#10-touch-gestures)
11. [Haptic Feedback System](#11-haptic-feedback-system)
12. [Live Accessibility Subtitles](#12-live-accessibility-subtitles)
13. [Voice Mute & Unmute](#13-voice-mute--unmute)
14. [Current Location Announcement](#14-current-location-announcement)
15. [Encrypted Saved Home Location](#15-encrypted-saved-home-location)
16. [Distance From Home Calculation](#16-distance-from-home-calculation)
17. [Time & Date Announcements](#17-time--date-announcements)
18. [Weather Information & Forecasts](#18-weather-information--forecasts)
19. [Screen-Awake Management During Navigation](#19-screen-awake-management-during-navigation)
20. [Accessibility, TalkBack & Display-Only Affordances](#20-accessibility-talkback--display-only-affordances)
21. [Implementation Status Matrix](#21-implementation-status-matrix)

---

## 1. Welcome Screen & Branding

### What It Does
When the application starts, it presents a high-contrast welcome interface and automatically initiates an introductory spoken audio greeting:  
*"Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time."*  
Simultaneously, the live subtitle area displays the spoken greeting while the main response card shows an accessible overview of available voice commands.

### Why It Is Useful
Visually impaired users cannot visually inspect a screen to locate buttons or read text. The automated voice announcement immediately informs the user that the app is active, functioning, and ready to accept accessible touch gestures without requiring sighted assistance.

### How The User Activates It
Automatically triggered upon application startup when `MainActivity` is created and the Text-to-Speech engine finishes initialization.

### Components & Classes
- `com.navai.app.ui.MainViewModel`: Manages `runStartupSequence()`.
- `com.navai.app.speech.TtsManager`: Executes speech output.
- `com.navai.app.ui.HomeScreen`: Renders the high-contrast branding header and instruction text.

### Internal Mechanism
1. In `MainViewModel.initSpeechServices()`, `TtsManager` is initialized with the application context.
2. Upon successful TTS engine initialization (`OnInitListener.onInit(TextToSpeech.SUCCESS)`), `runStartupSequence()` is invoked.
3. The UI state updates `assistantStatus` to `"Welcoming..."`, `liveSubtitle` to the welcome message, and dispatches the audio to `TtsManager.speak()`.
4. If microphone permissions have not yet been granted, the app prompts for permission after the welcome greeting completes.

### Connectivity
**100% Offline.** Operates entirely locally on device.

### Limitations
If the device Text-to-Speech engine is disabled, uninstalled, or volume is set to zero, the audio greeting will not be audible; however, subtitles are displayed on screen.

---

## 2. Camera Navigation

### What It Does
Camera Navigation transforms the phone into an intelligent spatial guide. When launched, NavAI opens an immersive, edge-to-edge rear camera preview. The offline vision engine continuously analyses the camera feed, identifies obstacles, persons, and vehicles, and speaks concise situational descriptions without requiring internet access.

### Why It Is Useful
Provides hands-free spatial awareness. Users holding their smartphone upright or chest-mounted can walk or explore their environment while receiving periodic verbal updates about what is ahead, on their left, or on their right.

### How The User Activates It
- **Double-tap gesture:** Double-tap anywhere on the Home Screen.
- **Voice command:** Triple-tap and say `"Open camera"`, `"Camera"`, or `"View surroundings"`.
- **System accessibility action:** Select `"Start camera navigation"` via TalkBack.
- **Deactivation:** Double-tap anywhere on the camera screen or press the device Back button to return to the Home screen.

### Components & Classes
- `com.navai.app.ui.CameraAssistanceScreen`: Immersive full-screen Jetpack Compose UI.
- `com.navai.app.camera.CameraFrameManager`: CameraX `ImageAnalysis.Analyzer` managing frame conversion and lifecycle.
- `com.navai.app.detector.OfflineSceneManager`: Continuous vision orchestration loop.
- `com.navai.app.ui.MainViewModel`: Coordinates navigation state transitions.

### Internal Mechanism
1. `MainViewModel.startCameraNavigation()` updates `currentScreen` to `AppScreen.CAMERA_ASSISTANCE`.
2. `CameraAssistanceScreen` binds CameraX `ProcessCameraProvider` to `DEFAULT_BACK_CAMERA` with `Preview` and `ImageAnalysis`.
3. `OfflineSceneManager.startNavigation()` starts a coroutine loop that samples frames every 600 ms from `CameraFrameManager`.
4. High-priority double-tap gestures or system `BackHandler` call `stopCameraNavigationAndReturnHome()`, safely releasing the camera, stopping inference, unbinding CameraX, and announcing *"Camera navigation stopped. Returning to Home."*

### Connectivity
**100% Offline.** No network packets are transmitted.

### Limitations
Requires rear camera hardware and camera permission. Performance is affected by poor lighting conditions, rapid motion blur, or obstructed camera lenses.

---

## 3. Offline Object Detection

### What It Does
Runs an embedded machine learning model directly on the device CPU to detect objects within the camera frame. It identifies bounding box coordinates, COCO class labels, and confidence scores for up to 25 simultaneous objects.

### Why It Is Useful
Guarantees absolute privacy, zero cellular data consumption, and instantaneous response with zero latency even in basements, rural areas, subways, or during network blackouts.

### How The User Activates It
Runs automatically inside Camera Navigation.

### Components & Classes
- `com.navai.app.detector.OfflineObjectDetector`: TensorFlow Lite inference wrapper.
- Model file: `app/src/main/assets/efficientdet_lite0_int8.tflite`.
- `com.navai.app.detector.CocoLabelMap`: Maps class indices to categories.

### Internal Mechanism
1. Memory-maps `efficientdet_lite0_int8.tflite` directly from the APK assets via `FileChannel.map()`.
2. Configures a 2-thread TFLite `Interpreter` (`options.setNumThreads(2)`).
3. Takes a $320 \times 320$ upright Bitmap from `CameraFrameManager`, extracts RGB pixels into a pre-allocated native `ByteBuffer` of $320 \times 320 \times 3 = 307,200$ bytes (UINT8).
4. Calls `Interpreter.runForMultipleInputsOutputs()` with 4 pre-allocated output arrays:
   - Output 0: Locations `[1, 25, 4]` (normalized bounding boxes `[ymin, xmin, ymax, xmax]`).
   - Output 1: Classes `[1, 25]` (floating-point class IDs).
   - Output 2: Scores `[1, 25]` (confidence values $0.0 - 1.0$).
   - Output 3: Number of detections `[1]` (detection count).
5. Filters out low-confidence detections below the 0.45 threshold.

### Connectivity
**100% Offline.**

### Limitations
The model detects the 80 standard COCO dataset object classes. Very small or distant objects (less than 5% of frame area) or objects in extreme darkness may not be detected.

---

## 4. Person Detection & Approximate People Counting

### What It Does
Detects human beings in the camera frame and calculates an approximate count, describing them naturally rather than reciting exact robotic numbers:
- 1 person: *"A person is visible [position/ahead]"*
- 2–3 people: *"A few people are visible [position/ahead]"*
- 4+ people: *"Several people are visible [position/ahead]"*

### Why It Is Useful
Knowing whether an area is deserted, contains a bystander, or has a crowd helps visually impaired users navigate social environments, locate doorways, avoid collisions, and assess density safely.

### How The User Activates It
Active during Camera Navigation whenever people enter the field of view.

### Components & Classes
- `com.navai.app.detector.DetectionCategory.Person`: Type indicator.
- `com.navai.app.detector.CocoLabelMap`: Class index `0` mapped to `DetectionCategory.Person`.
- `com.navai.app.detector.DetectionSentenceSynthesizer`: Formulates natural human grouping sentences.

### Internal Mechanism
1. Detections matching class `0` (`person`) with confidence $\ge 0.45$ are categorized as `Person`.
2. `DetectionSentenceSynthesizer.describePersons()` counts the detected persons.
3. It evaluates the horizontal distribution across Left, Centre, and Right to summarize the collective location.
4. Generates a fluid description such as *"A few people are visible ahead"*.

### Connectivity
**100% Offline.**

### Limitations
Overlapping individuals in deep crowds or people partially cut off by the edge of the frame might be grouped together or missed.

---

## 5. Vehicle Detection

### What It Does
Specifically identifies moving and stationary vehicles by their exact vehicular classification:
- Cars (COCO ID 2)
- Buses (COCO ID 5)
- Trucks (COCO ID 7)
- Motorcycles (COCO ID 3)
- Bicycles (COCO ID 1)

Announces them with their position: e.g., *"A car is visible on the right"*, *"Buses are visible ahead"*, *"A bicycle is visible on the left"*.

### Why It Is Useful
Vehicles pose a major safety hazard for blind pedestrians navigating intersections, driveways, sidewalks, and crosswalks. Instant verbal awareness of nearby vehicular traffic provides critical safety context.

### How The User Activates It
Active automatically in Camera Navigation.

### Components & Classes
- `com.navai.app.detector.DetectionCategory.Vehicle`: Strongly-typed class with `VehicleType` enum (`CAR`, `BUS`, `TRUCK`, `MOTORCYCLE`, `BICYCLE`).
- `com.navai.app.detector.DetectionSentenceSynthesizer`: Synthesizes vehicle clauses.

### Internal Mechanism
1. Detections matching vehicle class IDs are grouped by `(VehicleType, ObjectPosition)`.
2. The synthesizer formats counts and plurals (e.g., `"Buses are visible ahead"`, `"A car is visible on the right"`).
3. Prioritized in the spoken sentence alongside person detections.

### Connectivity
**100% Offline.**

### Limitations
Detects visible vehicles; cannot predict speed, acceleration, or trajectory. It does not replace listening for traffic sounds or using pedestrian crossing signals.

---

## 6. Object Positioning (Left, Centre, Right)

### What It Does
Calculates the spatial region of detected objects within the camera frame by dividing the horizontal frame into three balanced vertical zones:
- **Left:** Horizontal center $X < 0.333$
- **Centre (Ahead):** $0.333 \le X \le 0.666$
- **Right:** Horizontal center $X > 0.666$

### Why It Is Useful
Tells the user *where* an obstacle or person is relative to how the camera is pointed, allowing them to adjust their path or explore with their white cane in the proper direction.

### How The User Activates It
Computed automatically for all detections during Camera Navigation.

### Components & Classes
- `com.navai.app.detector.PositionAnalyzer`: Computes bounding box horizontal midpoints.
- `com.navai.app.detector.ObjectPosition`: Enum (`LEFT`, `CENTRE`, `RIGHT`).

### Internal Mechanism
```kotlin
fun getPosition(left: Float, right: Float): ObjectPosition {
    val centerX = (left + right) / 2.0f
    return when {
        centerX < 0.333f -> ObjectPosition.LEFT
        centerX > 0.666f -> ObjectPosition.RIGHT
        else -> ObjectPosition.CENTRE
    }
}
```
In synthesized speech, `CENTRE` is announced naturally as `"ahead"` for persons and vehicles (e.g., *"A person is visible ahead"*), or `"in the centre"` for generic objects.

### Connectivity
**100% Offline.**

### Limitations
Reflects orientation relative to the phone camera's field of view. If the user holds the phone at an angle or points it sideways, "ahead" refers to the phone's optical axis, not the user's torso.

---

## 7. Environmental Descriptions Through Voice

### What It Does
Combines multiple detected objects into a single, grammatical, non-robotic English sentence. For example:
- *"A few people are visible ahead and a car on the right."*
- *"A person is visible on the left and an object in the centre."*

It applies a temporal filter with a **9-second cooldown** on identical scenes so the user is not inundated with repeating speech, while immediately announcing scene changes.

### Why It Is Useful
Continuous repetitive robotic speech causes cognitive fatigue and masks ambient auditory environmental cues. NavAI speaks only when something meaningful changes or when a reasonable cooldown has passed.

### How The User Activates It
Operates continuously in Camera Navigation.

### Components & Classes
- `com.navai.app.detector.DetectionSentenceSynthesizer`: Builds combined natural sentences.
- `com.navai.app.detector.DetectionTemporalFilter`: Suppresses duplicates within 9,000 ms.
- `com.navai.app.speech.SpeechQueueManager`: Coordinates non-blocking speech playback.

### Internal Mechanism
1. `DetectionSentenceSynthesizer.synthesize()` merges person, vehicle, and other clauses using fluid conjunctions (`"and"`, comma separation).
2. `DetectionTemporalFilter.shouldAnnounce()` normalizes text (removing punctuation, lowercasing) and checks elapsed time against `DEFAULT_COOLDOWN_MS` (9,000 ms).
3. If TTS is currently speaking, new observations are held in a single `pendingDescription` slot (dropping stale frames older than 7,000 ms), ensuring that speech never accumulates a delayed backlog.

### Connectivity
**100% Offline.**

### Limitations
English language synthesis is currently implemented. Stale scene descriptions (>7s) are dropped to prevent describing past environments.

---

## 8. Text-to-Speech (TTS) Engine

### What It Does
Converts generated textual responses, navigation scene descriptions, warnings, and announcements into clear spoken audio using the Android system's TextToSpeech engine. Includes protected speech capabilities that prevent critical announcements from being cut off.

### Why It Is Useful
Voice is the primary output modality for blind and visually impaired users.

### How The User Activates It
Runs automatically whenever the application communicates information.

### Components & Classes
- `com.navai.app.speech.TtsManager`: Implements `TextToSpeech.OnInitListener` and `TextToSpeechSpeaker`.
- `com.navai.app.speech.TextToSpeechSpeaker`: Interface for testability.

### Internal Mechanism
1. Connects to `android.speech.tts.TextToSpeech` with default locale.
2. Manages an `UtteranceProgressListener` to track `onStart`, `onDone`, and `onError`.
3. Exposes `_isSpeaking` and `_currentSpeech` as reactive `StateFlow`s for real-time subtitle synchronization.
4. Provides `speakProtected(text, onComplete)`: shields the utterance from interruption by `stop()` or incoming regular speech until completion or safety timeout.

### Connectivity
**100% Offline.** Uses the on-device system speech synthesis engine.

### Limitations
Audio quality and voice timbre depend on the device's installed TTS voice engine (e.g., Google Speech Services).

---

## 9. Speech Recognition & Voice Commands

### What It Does
Listens to user voice queries and executes actions locally. Triggered by a triple-tap gesture, NavAI announces *"I'm listening."*, pulses haptics, and processes commands such as:
- Location queries: *"What is my current location?"*, *"Where am I?"*
- Home navigation: *"How far is my home?"*, *"Set this location as my home"*, *"Where is my home?"*, *"Remove my home location"*
- Weather forecasts: *"What's the weather?"*, *"Will it rain today?"*, *"Tomorrow's weather"*
- System queries: *"What time is it?"*, *"What is today's date?"*, *"Battery status"*
- Navigation: *"Open camera"*, *"Stop speaking"*, *"Hello Nav AI"*, *"Help"*

### Why It Is Useful
Enables complete eyes-free control over every major feature of the application without touching on-screen controls.

### How The User Activates It
- **Triple-tap gesture:** Triple-tap anywhere on the Home Screen or Camera Navigation screen.
- **Accessibility custom action:** Select `"Voice input"` in TalkBack.

### Components & Classes
- `com.navai.app.speech.SpeechRecognizerManager`: Manages Android `SpeechRecognizer` and `RecognitionListener`.
- `com.navai.app.command.VoiceCommandHandler`: Interprets recognized natural language.
- `com.navai.app.ui.MainViewModel`: Dispatches parsed command types.

### Internal Mechanism
1. Triple-tap pauses camera scene narration and stops active TTS.
2. Prompts *"I'm listening."* and starts `SpeechRecognizer` with `RecognizerIntent.ACTION_RECOGNIZE_SPEECH` and `EXTRA_LANGUAGE_MODEL = LANGUAGE_MODEL_FREE_FORM`.
3. `RecognitionListener.onResults` delivers the text to `VoiceCommandHandler.handleCommand()`.
4. Pattern matches against supported intents and returns a `CommandResult(commandType, spokenResponse, displayResponse)`.
5. `MainViewModel` handles the command type (e.g., location, weather, home location, battery) and speaks the answer.

### Connectivity
Speech recognition operates via Android's local speech service (supports offline on modern devices with offline speech packs installed). Command parsing and execution are **100% offline** (except weather fetching which calls the free Open-Meteo API).

### Limitations
Requires microphone permission (`RECORD_AUDIO`). Recognition accuracy depends on background noise and clarity of speech.

---

## 10. Touch Gestures

### What It Does
NavAI features a custom gesture recognition layer attached to the entire screen surface:
1. **Double-Tap:** Starts Camera Navigation from the Home Screen; stops Camera Navigation and returns Home from the Camera screen.
2. **Triple-Tap:** Activates voice input (*"I'm listening."*) from anywhere in the app.
3. **Long-Press:** On the Home Screen, announces location, distance from home, and time. During Camera Navigation, long-press is strictly disabled to prevent accidental interruption.
4. **Single-Tap:** Completely ignored to prevent accidental activation when holding the phone.

### Why It Is Useful
Standard touchscreen interfaces with small buttons are difficult and frustrating for blind users. A full-screen gesture surface allows users to tap anywhere on the glass without aiming for specific coordinates.

### How The User Activates It
Perform the gesture anywhere on the screen surface.

### Components & Classes
- `com.navai.app.ui.gesture.NavAiGestureDetector`: Custom Compose modifier extension `Modifier.navAiGestureDetector()`.
- `com.navai.app.ui.HomeScreen`: Applies the gesture detector to the root layout.
- `com.navai.app.ui.CameraAssistanceScreen`: Applies the gesture detector to the camera layout.

### Internal Mechanism
- Configured with an **850 ms multi-tap recognition window**.
- Single tap starts a 400 ms cancellation timer. If a 2nd tap occurs, it schedules double-tap execution within 250–380 ms. If a 3rd tap occurs within the window, the double-tap job is cancelled and the triple-tap executes immediately.
- Long-press is detected using `withTimeoutOrNull(longPressTimeoutMillis)`.
- When TalkBack touch exploration is active (`isTouchExplorationEnabled == true`), the custom gesture detector is automatically bypassed, delegating control to TalkBack's standard double-tap and accessibility actions.

### Connectivity
**100% Offline.**

### Limitations
Users must complete the taps within the 850 ms window. Very slow taps are treated as individual single taps and discarded.

---

## 11. Haptic Feedback System

### What It Does
Provides non-auditory physical vibration pulses to confirm user interactions:
- **Listening Start:** A crisp 35 ms click at amplitude 120 (`vibrateListeningStart()`).
- **Quick Information:** A distinctive double pulse (timings: 0ms, 40ms, 70ms, 40ms) when long-press info is triggered or home location is saved (`vibrateQuickInfo()`).
- **Error Alert:** An urgent double buzz (timings: 0ms, 60ms, 80ms, 80ms) when permissions are missing, location services are off, or an operation fails (`vibrateError()`).

### Important Implementation Status Note: Vehicle Detection Alerts
*Verification from source code:* Haptic feedback for vehicle detection is **NOT implemented** in the application codebase. Haptics are exclusively utilized for UI interaction confirmations (listening start, quick info, and errors). Vehicle alerts are delivered exclusively through spoken voice and on-screen live subtitles.

### Why It Is Useful
Provides immediate physical confirmation that the phone has registered a gesture before the speech audio begins, ensuring confidence in noisy environments.

### How The User Activates It
Fires automatically during gesture activations, errors, and confirmations.

### Components & Classes
- `com.navai.app.system.HapticFeedbackHelper`: Manages Android `Vibrator` and `VibratorManager` (Android 12+ API 31).

### Internal Mechanism
Uses `VibrationEffect.createOneShot()` and `VibrationEffect.createWaveform()` with amplitude modulation. Falls back gracefully if the device lacks a vibrator motor or vibration permissions.

### Connectivity
**100% Offline.**

### Limitations
Requires vibration hardware on the device and the `android.permission.VIBRATE` permission.

---

## 12. Live Accessibility Subtitles

### What It Does
Displays real-time, synchronized text of everything the assistant speaks inside a prominent, high-contrast visual panel with a solid black background, large bold white typography (19sp), and an accessible yellow border.

### Why It Is Useful
Ensures that deaf, hard-of-hearing, or low-vision users can read all navigation announcements, weather reports, and responses. Sighted caregivers and demonstrators can also follow along with what the assistant is communicating.

### How The User Activates It
Always visible on both the Home Screen and the Camera Navigation screen.

### Components & Classes
- `com.navai.app.ui.HomeScreen`: Includes the `ResponseDisplaySection`.
- `com.navai.app.ui.CameraAssistanceScreen`: Includes the `LiveSubtitlePanel`.
- `com.navai.app.ui.NavAiUiState.liveSubtitle`: Reactive StateFlow property.

### Internal Mechanism
`TtsManager._currentSpeech` updates whenever an utterance begins. In `MainViewModel`, changes to speech or immediate visual updates flow directly into `_uiState.update { it.copy(liveSubtitle = text) }`. Even when speech is muted, subtitles update instantaneously.

### Connectivity
**100% Offline.**

### Limitations
The panel displays up to 150dp height with internal vertical scrolling if an announcement is unusually long.

---

## 13. Voice Mute & Unmute

### What It Does
Allows the user to silence spoken speech output while keeping live visual subtitles and camera object detection fully active.

### Why It Is Useful
Essential in quiet environments (libraries, meetings, classrooms, clinics) or for deaf and hard-of-hearing users who rely solely on on-screen text.

### How The User Activates It
Tap the **MUTE VOICE / UNMUTE VOICE** button located in the top-right corner of the Camera Navigation screen.

### Components & Classes
- `com.navai.app.speech.TtsManager`: Maintains `_isMuted` StateFlow and `toggleMute()`.
- `com.navai.app.speech.SpeechQueueManager`: Checks `isMuted` before dispatching audio; if muted, bypasses audio and immediately completes the queue callback.
- `com.navai.app.ui.CameraAssistanceScreen`: Renders the `SpeechMuteButton`.

### Internal Mechanism
1. Tapping `SpeechMuteButton` calls `MainViewModel.toggleSpeechMute()`.
2. `TtsManager.toggleMute()` toggles the boolean state.
3. If muted, ongoing audio stops immediately (`stop()`), but `_currentSpeech` continues to publish to the subtitle UI.
4. When unmuted, NavAI announces *"Voice unmuted."*

### Connectivity
**100% Offline.**

### Limitations
Muting silences audio output; it does not disable camera frame processing or subtitle generation.

---

## 14. Current Location Announcement

### What It Does
Queries the device's GPS and network location to determine the user's current place name and announces:  
*"You are at [Place Name]."*  
If a home location is saved, it automatically calculates and includes the distance:  
*"You are at [Place Name]. You are [distance] away from home."*

### Why It Is Useful
Enables visually impaired individuals to independently confirm their physical whereabouts when traveling, walking, or arriving at unfamiliar destinations.

### How The User Activates It
- **Voice command:** Triple-tap and say *"What is my current location?"*, *"Where am I?"*, or *"What is my address?"*.
- **Touch gesture:** Press and hold anywhere on the Home Screen.

### Components & Classes
- `com.navai.app.location.LocationHelper`: Queries Android `LocationManager`.
- `com.navai.app.location.LocationFormatter`: Formats addresses and calculates distance.
- `com.navai.app.location.HomeLocationStore`: Retrieves saved home coordinates.

### Internal Mechanism
1. Checks for `ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION` and verifies that Location Services are enabled.
2. Checks for a cached location (<90s old) or requests a single-shot location update with an 8-second timeout.
3. Performs on-device reverse geocoding via `Geocoder.getFromLocation()`.
4. If a home location exists in `HomeLocationStore`, calculates straight-line distance via the Haversine formula and formats the combined sentence.

### Connectivity
Location querying uses on-device GPS hardware. Reverse geocoding utilizes the Android platform's Geocoder provider. Operates completely without paid APIs or cloud dependencies.

### Limitations
GPS accuracy indoors can be reduced. If GPS signal is completely blocked and Geocoder is unreachable, announces: *"Your current location is unavailable."*

---

## 15. Encrypted Saved Home Location

### What It Does
Allows users to securely save their current geographic coordinates as their permanent "Home Location". Stores the latitude, longitude, reverse-geocoded place name, accuracy, and timestamp locally on the phone using **AES-256-GCM hardware-backed encryption**.

### Why It Is Useful
Gives blind users a persistent reference point for spatial orientation, allowing them to know how far they have traveled from home and how to monitor their journey.

### How The User Activates It
- **Voice command to save:** Triple-tap and say *"Set it as my home location"*, *"Set this location as my home"*, or *"Save my home location"*.
- **Voice command to check:** *"Where is my home location?"* or *"What's my home location?"*.
- **Voice command to remove:** *"Remove my saved home location"*.
- **Confirmation dialog:** If a home is already saved, NavAI verbally asks for confirmation (*"Are you sure you want to replace it? Say yes to confirm, or no to cancel."*).

### Components & Classes
- `com.navai.app.location.HomeLocationStore`: Manages encryption and persistence.
- `com.navai.app.location.HomeLocation`: Data model (`latitude`, `longitude`, `placeName`, `accuracy`, `timestampMs`).

### Internal Mechanism
1. Verifies GPS accuracy is within 100 metres (`accuracy <= 100f`). Rejects low-accuracy readings with a spoken warning.
2. Serializes coordinates into a JSON string.
3. Generates or retrieves an AES-256 key from the **Android Keystore** (`AndroidKeyStore`).
4. Encrypts the JSON payload with `AES/GCM/NoPadding` with a 128-bit authentication tag and randomly generated 12-byte initialization vector (IV).
5. Stores Base64-encoded ciphertext and IV into private `SharedPreferences` (`navai_home_secure_prefs`).

### Connectivity
**100% Offline.** Uses hardware-backed cryptography on the device.

### Limitations
Only one home location can be stored at a time. Replacing it requires verbal confirmation (`"Yes"` / `"Confirm"`).

---

## 16. Distance From Home Calculation

### What It Does
Calculates the straight-line distance between the user's current GPS position and their encrypted saved home coordinates, formatting the result naturally:
- If distance is less than 1,000 metres: announced in metres (e.g., *"450 metres away from home"*).
- If distance is 1,000 metres or greater: announced in kilometres rounded to one decimal place (e.g., *"3.5 kilometres away from home"*).

### Why It Is Useful
Provides immediate spatial perspective without requiring mapping apps or complex turn-by-turn navigation screens.

### How The User Activates It
- **Voice command:** Triple-tap and say *"How far is my home?"*, *"How far am I from home?"*, or *"Distance to home"*.
- **Touch gesture:** Included in the Home Screen long-press announcement.

### Components & Classes
- `com.navai.app.location.LocationFormatter`: Implements `calculateDistanceMetres()` and `formatDistanceAwayFromHome()`.
- `com.navai.app.ui.MainViewModel.requestDistanceFromHome()`: Coordinates execution.

### Internal Mechanism
Uses the Haversine great-circle formula:
$$a = \sin^2\left(\frac{\Delta\phi}{2}\right) + \cos(\phi_1)\cos(\phi_2)\sin^2\left(\frac{\Delta\lambda}{2}\right)$$
$$c = 2 \cdot \text{atan2}\left(\sqrt{a}, \sqrt{1-a}\right)$$
$$d = R \cdot c \quad (R = 6,371,000\text{ m})$$
If no home is saved, NavAI explains: *"You have not saved a home location yet. Say 'Set this location as my home' to save one."*

### Connectivity
**100% Offline.** Computed mathematically on the device.

### Limitations
Measures straight-line (as-the-crow-flies) distance, not walking or driving route distance along pedestrian sidewalks.

---

## 17. Time & Date Announcements

### What It Does
Announces the current local time in conversational AM/PM format (e.g., *"The current time is 7:30 PM."*) and the full day and date (e.g., *"Today is Tuesday, November 24, 2026."*).

### Why It Is Useful
Allows visually impaired users to quickly check the time and date without needing a separate talking watch or navigating complex notification menus.

### How The User Activates It
- **Voice commands:** Triple-tap and say *"What time is it?"*, *"Tell me the time"*, *"What is today's date?"*, or *"What day is it?"*.
- **Touch gesture:** Included automatically in the Home Screen long-press announcement.

### Components & Classes
- `com.navai.app.system.SystemInfoHelper`: Implements `SystemInfoProvider`.
- Uses `java.time.LocalTime` and `java.time.LocalDate` with `DateTimeFormatter`.

### Internal Mechanism
Queries the Android system clock and formats it using pattern `"h:mm a"` for time and `"EEEE, MMMM d, yyyy"` for date. Excludes battery status from long-press announcements to keep them concise.

### Connectivity
**100% Offline.**

### Limitations
Requires the device system time and timezone to be correctly configured.

---

## 18. Weather Information & Forecasts

### What It Does
Provides conversational spoken weather reports based on the user's current GPS coordinates:
1. **General Weather:** Current temperature, apparent ("feels like") temperature, and condition description (e.g., *"In Bhubaneswar, it is currently 28 degrees Celsius with partly cloudy skies and feels like 30 degrees."*).
2. **Rain & Umbrella Advice:** Precipitation probability and direct advice (e.g., *"Yes, you should carry an umbrella. The chance of rain today is 75 percent with light rain showers expected."*).
3. **Tomorrow's Forecast:** Tomorrow's expected conditions, maximum/minimum temperatures, and rain likelihood.

### Why It Is Useful
Blind individuals cannot look out the window to check clouds or scan visual weather radar. Direct conversational weather advice helps them decide what to wear and whether to carry an umbrella or rain gear.

### How The User Activates It
- **Voice command:** Triple-tap and say:
  - *"What's the weather?"* or *"What is the temperature?"*
  - *"Will it rain today?"* or *"Do I need an umbrella?"*
  - *"What is tomorrow's weather?"*

### Components & Classes
- `com.navai.app.weather.WeatherService`: Repository managing network calls and 15-minute / 2 km cache.
- `com.navai.app.weather.DefaultWeatherApiClient`: HTTP client connecting to Open-Meteo.
- `com.navai.app.weather.WeatherCodeInterpreter`: Decodes WMO weather codes into natural English.
- `com.navai.app.weather.WeatherResponseSynthesizer`: Formulates conversational answers.

### Internal Mechanism
1. Obtains current latitude and longitude from `LocationHelper`.
2. Connects via `HttpURLConnection` to Open-Meteo's open REST API (`https://api.open-meteo.com/v1/forecast`).
3. Decodes JSON: current temperature, weather code, precipitation, hourly probability, daily max/min.
4. Caches data for 15 minutes and within 2 km.
5. `WeatherCodeInterpreter` interprets WMO codes (e.g., code `61` = "light rain", `0` = "clear skies").
6. `WeatherResponseSynthesizer` builds the conversational response.

### Connectivity
**Requires Internet.** Connects to the free, public Open-Meteo API. Operates with zero API keys and zero cost. If offline, announces: *"I couldn't retrieve the latest weather information. Please check your internet connection."*

### Limitations
Requires network access. Forecast accuracy depends on meteorological station data provided by Open-Meteo.

---

## 19. Screen-Awake Management During Navigation

### What It Does
Automatically keeps the device screen and camera awake (`FLAG_KEEP_SCREEN_ON`) for the entire duration of active Camera Navigation. When the user exits back to the Home Screen or switches to another app, the awake lock is cleared immediately, allowing the device to enter normal sleep mode.

### Why It Is Useful
Prevents the screen from timing out, dimming, or locking while the user is walking and holding the phone in Camera Navigation mode. Clears immediately upon exit to prevent battery drain.

### How The User Activates It
Engaged automatically upon entering Camera Navigation; disengaged automatically upon returning Home.

### Components & Classes
- `com.navai.app.ui.CameraAssistanceScreen`: Managed via Compose `DisposableEffect(activity)`.
- `com.navai.app.MainActivity`: Managed in `onResume()`, `onPause()`, and `onStop()`.

### Internal Mechanism
```kotlin
// Inside CameraAssistanceScreen
val activity = context as? Activity
DisposableEffect(activity) {
    activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    onDispose {
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
```
In `MainActivity`, `onPause()` and `onStop()` explicitly call `window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)`.

### Connectivity
**100% Offline.**

### Limitations
Keeping the screen and camera sensor continuously active consumes battery power; users should exit camera navigation when not in active use.

---

## 20. Accessibility, TalkBack & Display-Only Affordances

### What It Does
Provides an accessible, multi-layered design compliant with Android Accessibility Guidelines and WCAG 2.1 AAA contrast ratios:
- **Display-Only Affordances:** On-screen buttons ("Location, Distance & Time", "Open Camera Assistance", "Microphone", "Stop Navigation") are rendered with high-contrast borders and large text, but **touch activation is disabled**. This prevents accidental taps while visually impaired users explore the glass or hold the device.
- **Dedicated Touch Gestures:** All actions are triggered exclusively through full-screen double-tap, triple-tap, and press-and-hold gestures.
- **TalkBack Integration:** Semantics avoid misleading button roles (`Role.Button`) on display-only cards and expose accessible custom actions (`CustomAccessibilityAction`).
- **High-Contrast Palette:** Pure black background (`#121212`), high-contrast yellow (`#FFD600`), cyan (`#00E5FF`), green (`#00E676`), and red (`#FF5252`).

### Why It Is Useful
Blind users often accidentally trigger buttons when gripping or feeling around the edges of a phone. Removing click triggers from visual buttons while keeping dedicated multi-tap gestures and TalkBack custom actions completely eliminates accidental activation while maintaining full visual support for partially sighted users and sighted caregivers.

### How The User Activates It
Always active throughout the app.

### Components & Classes
- `com.navai.app.ui.HomeScreen`: Uses non-clickable `Surface` containers.
- `com.navai.app.ui.CameraAssistanceScreen`: Uses non-clickable stop indicator.
- `com.navai.app.ui.theme.Color`: High-contrast accessible color definitions.

### Internal Mechanism
1. Components use `androidx.compose.material3.Surface` rather than `Button` or `.clickable()`.
2. Semantics provide descriptive text (e.g., *"Location, Distance & Time indicator. Press and hold anywhere on screen to hear your current location, distance from home, and time."*).
3. The root container supplies TalkBack custom accessibility actions for users navigating with accessibility shortcuts.

### Connectivity
**100% Offline.**

### Limitations
Users accustomed to tapping standard on-screen buttons must use gestures (double-tap, triple-tap, long-press) or voice commands.

---

## 21. Implementation Status Matrix

| Feature | Implemented Status | Verification Source | Execution Mode |
| :--- | :--- | :--- | :--- |
| **Welcome Screen & Spoken Greeting** | **Fully Implemented** | `MainViewModel.runStartupSequence()`, `HomeScreen.kt` | Offline |
| **Camera Navigation (CameraX)** | **Fully Implemented** | `CameraAssistanceScreen.kt`, `CameraFrameManager.kt` | Offline |
| **Offline Object Detection (EfficientDet-Lite0)** | **Fully Implemented** | `OfflineObjectDetector.kt`, `efficientdet_lite0_int8.tflite` | Offline |
| **Person Detection & Grouping** | **Fully Implemented** | `DetectionSentenceSynthesizer.describePersons()` | Offline |
| **Vehicle Classification (5 types)** | **Fully Implemented** | `CocoLabelMap.kt`, `DetectionCategory.kt` | Offline |
| **Spatial Positioning (Left, Centre, Right)** | **Fully Implemented** | `PositionAnalyzer.kt` | Offline |
| **Natural Sentence Synthesis** | **Fully Implemented** | `DetectionSentenceSynthesizer.kt` | Offline |
| **Duplicate Speech Suppression (9s cooldown)** | **Fully Implemented** | `DetectionTemporalFilter.kt` | Offline |
| **Text-to-Speech Engine** | **Fully Implemented** | `TtsManager.kt` | Offline |
| **Speech Recognition & Voice Commands** | **Fully Implemented** | `SpeechRecognizerManager.kt`, `VoiceCommandHandler.kt` | Offline / Local Service |
| **Double-Tap Gesture** | **Fully Implemented** | `NavAiGestureDetector.kt` | Offline |
| **Triple-Tap Gesture** | **Fully Implemented** | `NavAiGestureDetector.kt` | Offline |
| **Long-Press Gesture** | **Fully Implemented** | `NavAiGestureDetector.kt`, `MainViewModel.triggerQuickInfo()` | Offline |
| **Long-Press Interruption Protection** | **Fully Implemented** | `TtsManager.speakProtected()`, `SpeechQueueManager.kt` | Offline |
| **Long-Press Disabled in Camera Mode** | **Fully Implemented** | `CameraAssistanceScreen.kt`, `MainViewModel.kt` | Offline |
| **Haptic Feedback (Click, Pulse, Error)** | **Fully Implemented** | `HapticFeedbackHelper.kt` | Offline |
| **Haptic Alert for Vehicle Detection** | **NOT Implemented** | Verified from source code: no vehicle trigger in `HapticFeedbackHelper` | N/A |
| **Live Subtitle Display** | **Fully Implemented** | `HomeScreen.kt`, `CameraAssistanceScreen.kt` | Offline |
| **Speech Mute & Unmute** | **Fully Implemented** | `TtsManager.kt`, `CameraAssistanceScreen.kt` | Offline |
| **Current Location Announcement** | **Fully Implemented** | `LocationHelper.kt`, `LocationFormatter.kt` | Offline GPS / Geocoder |
| **Encrypted Saved Home Location (AES-256-GCM)**| **Fully Implemented** | `HomeLocationStore.kt` (Android Keystore) | Offline |
| **Distance From Home Calculation** | **Fully Implemented** | `LocationFormatter.calculateDistanceMetres()` | Offline |
| **Time & Date Announcement** | **Fully Implemented** | `SystemInfoHelper.kt` | Offline |
| **Weather Information & Rain Advice** | **Fully Implemented** | `WeatherService.kt`, Open-Meteo REST API | Online (Free API) |
| **Screen-Awake Lock in Camera Mode** | **Fully Implemented** | `CameraAssistanceScreen.kt`, `MainActivity.kt` | Offline |
| **Display-Only Button Affordance** | **Fully Implemented** | `HomeScreen.kt`, `CameraAssistanceScreen.kt` | Offline |
| **TalkBack Custom Actions & WCAG Theme** | **Fully Implemented** | `HomeScreen.kt`, `Theme.kt`, `Color.kt` | Offline |
