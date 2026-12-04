# NavAI – System Architecture & End-to-End Workflows

> **Application Name:** NavAI  
> **Package Identifier:** `com.navai.app`  
> **Architecture Pattern:** MVVM (Model-View-ViewModel) with Unidirectional Data Flow (UDF)  
> **Documentation Scope:** Complete internal structural workflows, component relationships, and execution lifecycles.

---

## 1. Overall System Architecture

The overall NavAI application is partitioned into clear, decoupled layers:
- **Presentation Layer (Jetpack Compose):** Renders high-contrast UI, collects reactive `StateFlow` state, and registers touch gestures.
- **State & Orchestration Layer (`MainViewModel`):** Maintains the single source of truth (`NavAiUiState`), handles permissions, coordinates subsystems, and enforces accessibility rules.
- **Perception Layer (CameraX + TensorFlow Lite):** Continuously ingests frames, executes offline neural inference, filters temporal duplicates, and generates environmental descriptions.
- **Interaction Layer (Voice & Audio):** Speech recognition, command interpretation, Text-to-Speech queuing, and tactile haptic feedback.
- **Contextual Services Layer (Location, Cryptography & Weather):** GPS acquisition, AES-256-GCM encrypted persistence, and cached meteorological queries.

```mermaid
flowchart TD
    subgraph UI_Layer ["Presentation Layer (Jetpack Compose)"]
        HS["HomeScreen\n(Display-Only Cards & Gestures)"]
        CAS["CameraAssistanceScreen\n(PreviewView & Subtitles)"]
        GD["NavAiGestureDetector\n(Double-Tap, Triple-Tap, Long-Press)"]
    end

    subgraph ViewModel_Layer ["State & Orchestration Layer"]
        MVM["MainViewModel\n(AndroidViewModel)"]
        UDF["NavAiUiState\n(MutableStateFlow)"]
    end

    subgraph Perception_Layer ["Perception & Vision Layer (100% Offline)"]
        CX["CameraX 1.4.1\n(Preview & ImageAnalysis)"]
        CFM["CameraFrameManager\n(Upright Rotation & 320x320 Scale)"]
        OSM["OfflineSceneManager\n(600ms Sampling Loop)"]
        OOD["OfflineObjectDetector\n(TFLite 2.16.1 CPU)"]
        TFL["efficientdet_lite0_int8.tflite\n(INT8 Quantized BiFPN)"]
        PA["PositionAnalyzer\n(Left, Centre, Right)"]
        DTF["DetectionTemporalFilter\n(0.45 Conf & 9s Cooldown)"]
        DSS["DetectionSentenceSynthesizer\n(Natural Speech Grouping)"]
    end

    subgraph Interaction_Layer ["Interaction Layer (Voice & Audio)"]
        SRM["SpeechRecognizerManager\n(Platform SpeechRecognizer)"]
        VCH["VoiceCommandHandler\n(Intent Parser)"]
        SQM["SpeechQueueManager\n(Scene Speech Coordinator)"]
        TTS["TtsManager\n(Platform TextToSpeech)"]
        HFH["HapticFeedbackHelper\n(VibratorManager Waveforms)"]
    end

    subgraph Services_Layer ["Contextual Services Layer"]
        LH["LocationHelper\n(LocationManager GPS/Network)"]
        LF["LocationFormatter\n(Haversine Distance Formula)"]
        HLS["HomeLocationStore\n(Android KeyStore AES-256-GCM)"]
        SIH["SystemInfoHelper\n(Local Time, Date & Battery)"]
        WS["WeatherService\n(15-min / 2km Cache)"]
        OM["Open-Meteo REST API\n(HTTP / Zero-Cost Forecast)"]
    end

    %% UI to ViewModel
    GD -->|Gestures| MVM
    MVM -->|StateFlow Updates| UDF
    UDF -->|Recomposition| HS
    UDF -->|Recomposition| CAS

    %% Camera Pipeline
    CAS -.->|Lifecycle Binding| CX
    CX -->|ImageProxy| CFM
    CFM -->|Single Upright Bitmap| OSM
    OSM -->|Inference Query| OOD
    OOD <-->|Memory Mapped| TFL
    OOD -->|Raw Detections| PA
    PA -->|Positioned Detections| DTF
    DTF -->|Filtered Detections| DSS
    DSS -->|Synthesized Sentence| OSM
    OSM -->|Scene Speech Dispatch| SQM
    SQM -->|Audio Output| TTS
    SQM -->|Subtitle Updates| UDF

    %% Voice Interaction Pipeline
    MVM -->|Activate| SRM
    SRM -->|Recognized Speech| VCH
    VCH -->|CommandResult| MVM
    MVM -->|Spoken Response| TTS
    MVM -->|Tactile Feedback| HFH

    %% Contextual Services Pipeline
    MVM -->|Query Location| LH
    LH -->|Reverse Geocoding| LF
    MVM -->|Encrypted Read/Write| HLS
    HLS -->|Saved Coordinates| LF
    MVM -->|Query Status| SIH
    MVM -->|Query Weather| WS
    WS -->|HTTP GET Request| OM
```

---

## 2. Camera Navigation Workflow

The Camera Navigation subsystem operates entirely on-device, capturing camera frames, transforming pixel buffers, running offline neural inference, filtering repetitive outputs, and dispatching speech.

### Complete Sequence Diagram:

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Screen as CameraAssistanceScreen
    participant Camera as CameraX Engine
    participant CFM as CameraFrameManager
    participant OSM as OfflineSceneManager
    participant Detector as OfflineObjectDetector (TFLite)
    participant Filter as DetectionTemporalFilter
    participant Synthesizer as DetectionSentenceSynthesizer
    participant SQM as SpeechQueueManager
    participant TTS as TtsManager

    User->>Screen: Double-Tap Gesture on Home Screen
    Screen->>Camera: Bind Lifecycle (DEFAULT_BACK_CAMERA, ImageAnalysis)
    Screen->>OSM: startNavigation(viewModelScope)
    OSM->>Detector: initialize() [mmap efficientdet_lite0_int8.tflite]
    
    loop Continuous Sampling Loop (Every 600 ms)
        Camera->>CFM: analyze(ImageProxy)
        Note over CFM: Rotate upright + Scale to 320x320 + AtomicReference slot
        OSM->>CFM: getLatestFrameAndClear()
        CFM-->>OSM: Return upright 320x320 Bitmap
        
        OSM->>Detector: detect(bitmap)
        Note over Detector: Extract RGB to ByteBuffer (307,200 bytes)<br/>runForMultipleInputsOutputs(2 CPU threads)
        Detector-->>OSM: List<DetectedObject> (Boxes, Classes, Scores)
        
        OSM->>Filter: filterByConfidence(minConfidence = 0.45)
        Filter-->>OSM: List of Confident Detections
        
        OSM->>Synthesizer: synthesize(detections)
        Note over Synthesizer: Group people + Identify vehicles + Position Analyzer (Left/Centre/Right)
        Synthesizer-->>OSM: Natural Sentence (e.g. "A few people are visible ahead and a car on the right.")
        
        OSM->>Filter: shouldAnnounce(sentence, currentTime)
        alt Identical sentence within 9-second cooldown
            Filter-->>OSM: false (Suppress duplicate)
        else Scene changed OR Cooldown expired
            Filter-->>OSM: true (Proceed)
            alt TTS is currently speaking
                Note over OSM: Store in single pendingDescription slot<br/>(Drop if older than 7 seconds)
            else TTS is idle
                OSM->>SQM: speakSceneDescription(sentence, isMuted)
                SQM->>Screen: Update Live Subtitles immediately
                alt isMuted == false
                    SQM->>TTS: speak(sentence)
                    TTS-->>User: Spoken Audio
                end
            end
        end
    end

    User->>Screen: Double-Tap Anywhere on Screen
    Screen->>OSM: stopNavigation()
    OSM->>Camera: Unbind & Release Camera
    OSM->>Detector: close()
    TTS-->>User: "Camera navigation stopped. Returning to Home."
```

### Detailed Pipeline Stages:
1. **Frame Capture:** CameraX supplies YUV/RGB frames via `ImageAnalysis` with `STRATEGY_KEEP_ONLY_LATEST`.
2. **Upright Conversion:** `CameraFrameManager` extracts rotation degrees, rotates to zero-degree upright, scales to $320 \times 320$, and stores into an atomic slot.
3. **Tensor Extraction:** `OfflineObjectDetector` reads RGB values into a direct native `ByteBuffer` of size $320 \times 320 \times 3 = 307,200$ bytes.
4. **Local CPU Inference:** TensorFlow Lite executes EfficientDet-Lite0 across 2 CPU threads in $\approx 45\text{--}65\text{ ms}$.
5. **Spatial Calculation:** `PositionAnalyzer` inspects bounding box midpoint $X$:
   - $X < 0.333 \implies$ Left
   - $0.333 \le X \le 0.666 \implies$ Centre / Ahead
   - $X > 0.666 \implies$ Right
6. **Sentence Formulation:** `DetectionSentenceSynthesizer` builds non-robotic sentences with grouped people and classified vehicles.
7. **Temporal Cooldown:** `DetectionTemporalFilter` suppresses duplicate announcements for 9 seconds.
8. **Speech Coordination:** `SpeechQueueManager` updates live subtitles instantly and speaks audio if unmuted.

---

## 3. Voice Command Workflow

The voice interaction pipeline processes spoken queries locally using Android's platform `SpeechRecognizer` and pattern-matches natural language commands.

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Screen as HomeScreen / CameraScreen
    participant Haptics as HapticFeedbackHelper
    participant MVM as MainViewModel
    participant OSM as OfflineSceneManager
    participant SRM as SpeechRecognizerManager
    participant Handler as VoiceCommandHandler
    participant Subsystem as Target Subsystem (Location/Weather/Home)
    participant TTS as TtsManager

    User->>Screen: Triple-Tap Anywhere on Glass
    Screen->>MVM: activateVoiceInput()
    MVM->>OSM: pauseForVoiceInput() (Pauses camera narration)
    MVM->>TTS: stop() (Silences ongoing speech)
    MVM->>Haptics: vibrateListeningStart() (35ms tactile click)
    MVM->>TTS: speak("I'm listening.")
    TTS-->>User: "I'm listening."
    
    MVM->>SRM: startListening()
    User->>SRM: Speaks Query (e.g. "What is my current location?")
    SRM->>MVM: handleSpeechResult("what is my current location")
    
    MVM->>Handler: handleCommand("what is my current location")
    Handler-->>MVM: CommandResult(CommandType.LOCATION, ...)
    
    MVM->>Subsystem: requestCurrentLocation()
    Subsystem-->>MVM: Formatted Location String
    
    MVM->>TTS: speak(response)
    TTS-->>User: Spoken Response
    MVM->>Screen: Update Live Subtitles & Response Card
    
    Note over MVM,OSM: When speech completes:
    MVM->>OSM: resumeAfterVoiceInput()
```

### Supported Command Resolution:
- **Location:** Queries `LocationHelper` $\rightarrow$ reverse geocodes $\rightarrow$ computes home distance if saved.
- **Home Management:** Saves, replaces (with confirmation), queries, or deletes encrypted home coordinates.
- **Weather:** Calls `WeatherService` with coordinates $\rightarrow$ formats condition, rain chance, or tomorrow's forecast.
- **System Information:** Formats local time, calendar date, or battery percentage without cloud requests.

---

## 4. Location, Home Distance & Weather Workflow

This workflow illustrates how device coordinates are acquired, securely encrypted or queried, and converted into spatial or meteorological feedback.

```mermaid
flowchart TD
    subgraph Location_Trigger ["Triggers"]
        T1["Long-Press Gesture\n(Home Screen)"]
        T2["Voice: 'What is my current location?'"]
        T3["Voice: 'How far is my home?'"]
        T4["Voice: 'Set this location as my home'"]
        T5["Voice: 'What's the weather?'"]
    end

    subgraph GPS_Subsystem ["GPS & Geocoding Subsystem"]
        LH["LocationHelper"]
        CACHE{"Last Known Location\n< 90s old?"}
        REQ["Single-Shot Location Request\n(8-Second Timeout)"]
        GEO["Android Geocoder\n(On-Device Reverse Geocode)"]
    end

    subgraph Security_Subsystem ["Hardware-Backed Security Subsystem"]
        HLS["HomeLocationStore"]
        KS["AndroidKeyStore\n(AES-256-GCM)"]
        PREFS["SharedPreferences\n('navai_home_secure_prefs')"]
    end

    subgraph Processing_Subsystem ["Processing & Synthesis"]
        LF["LocationFormatter\n(Haversine Distance Formula)"]
        WService["WeatherService\n(15-min / 2km Cache)"]
        WInterp["WeatherCodeInterpreter & Synthesizer"]
        TTS["TtsManager & Live Subtitles"]
    end

    %% Trigger connections
    T1 & T2 & T3 & T4 & T5 --> LH
    LH --> CACHE
    CACHE -->|Yes| GEO
    CACHE -->|No / Stale| REQ
    REQ --> GEO

    %% Branch: Home Saving
    T4 -.->|GPS Coordinates & Accuracy <= 100m| HLS
    HLS -->|Generate SecretKey| KS
    KS -->|Encrypt with AES-GCM + IV| PREFS

    %% Branch: Location / Distance / Long-Press
    GEO -->|Current Coordinates & Place Name| LF
    PREFS -->|Encrypted Bytes + IV| KS
    KS -->|Decrypted Home Coordinates| LF
    LF -->|Haversine Formula| LF
    LF -->|Formatted Spoken String| TTS

    %% Branch: Weather
    GEO -.->|Current Coordinates| WService
    WService -->|HTTP Request / Open-Meteo| WInterp
    WInterp -->|Conversational Weather Report| TTS
```

---

## 5. Architectural Integrity & Implementation Distinction

To maintain strict reporting integrity, the table below explicitly separates **Verified Implemented Components** from **Conceptual / Non-Implemented Proposals**:

| Component / Subsystem | Current State | Architectural Reality |
| :--- | :--- | :--- |
| **EfficientDet-Lite0 Object Detection** | **Implemented** | Operates on CPU via TensorFlow Lite (`OfflineObjectDetector.kt`). |
| **Spatial Position Analyzer** | **Implemented** | Three equal horizontal divisions ($<0.333$, $0.333\text{--}0.666$, $>0.666$). |
| **Temporal Duplicate Filter** | **Implemented** | 9-second cooldown, 0.45 confidence threshold (`DetectionTemporalFilter.kt`). |
| **Protected Speech Engine** | **Implemented** | Prevents interruption of long-press announcements (`TtsManager.kt`). |
| **Encrypted Home Location** | **Implemented** | Hardware-backed AES-256-GCM via `AndroidKeyStore` (`HomeLocationStore.kt`). |
| **Great-Circle Distance Calculation** | **Implemented** | Haversine formula implemented in `LocationFormatter.kt`. |
| **Open-Meteo Weather Integration** | **Implemented** | TLS HTTP via `HttpURLConnection` with 15-minute / 2 km cache. |
| **Screen-Awake Lock** | **Implemented** | `FLAG_KEEP_SCREEN_ON` managed during camera mode and cleared on exit. |
| **Display-Only Button Affordances** | **Implemented** | Non-clickable `Surface` cards prevent accidental touch activations. |
| **Vehicle Detection Tactile Haptics** | **NOT Implemented** | **Conceptual only.** Source code confirms haptics are used only for UI feedback. |
| **GPU / NPU Acceleration (NNAPI)** | **NOT Implemented** | **Conceptual only.** Inference is explicitly pinned to 2-thread CPU execution. |
| **Cloud Vision / Gemini APIs** | **NOT Present** | **Completely Removed.** Application is 100% offline-first. |
