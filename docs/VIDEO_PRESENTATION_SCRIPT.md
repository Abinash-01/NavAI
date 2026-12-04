# NavAI – Video Presentation & Demonstration Script

> **Project Title:** NavAI – The Offline-First AI Spatial Assistant for the Visually Impaired  
> **Target Video Length:** 5 to 7 Minutes  
> **Intended Audience:** Hackathon Judges, Accessibility Evaluators, Android Developers, Assistive Technology Specialists  
> **Presenter Setup:** Android device running NavAI (handheld), live audio recording, clear desk/walking test environment with everyday obstacles (chair, person, vehicle outside/viewable through window).

---

## Production & Staging Notes

- **Video Layout Suggestion:** Picture-in-Picture (PiP) or Split Screen:
  - **Left / Main Frame:** Direct screen recording of the Android device showing NavAI's high-contrast UI and synchronized live subtitles.
  - **Right Frame / Over-the-shoulder view:** Physical camera showing the presenter holding the phone, performing touch gestures, and pointing the rear camera at objects.
- **Audio Setup:** External microphone on presenter; phone volume set to 80%+ so Text-to-Speech audio is clearly audible.
- **Safety Disclaimer on Screen:** A persistent or introductory subtitle note:  
  *“NavAI is an assistive software prototype designed for environmental awareness. It does not replace a white cane or guide dog.”*

---

## Detailed Scene-by-Scene Script

### Scene 1: Introduction & The Core Problem (0:00 – 1:00)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[VISUAL]**<br>Close-up of presenter holding a smartphone running NavAI on the Home screen. A white cane leans nearby against the desk.<br><br>**[ON-SCREEN TITLE]**<br>**NavAI**<br>*Offline-First AI Spatial Assistant for the Visually Impaired* | "Imagine walking down a busy street or through an unfamiliar hallway when you can't see what lies ahead. Over 250 million people worldwide live with visual impairments.<br><br>While white canes and guide dogs provide essential physical contact with obstacles at ground level, they cannot tell you what is happening ten feet in front of you—whether there are people walking toward you, a car approaching on the right, or an obstacle in your path.<br><br>In recent years, many cloud-based AI tools have emerged. But what happens when you lose internet connection in a subway, a rural area, or a basement? What happens when latency delays a warning by five seconds, or your private camera feed is transmitted to an external cloud server?<br><br>This is why we built **NavAI**." |

---

### Scene 2: Project Motivation & Philosophy (1:00 – 1:45)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[VISUAL]**<br>Presenter holds up the phone showing the clean, high-contrast dark theme with bold yellow branding.<br><br>**[ON-SCREEN OVERLAY]**<br>• 100% Offline AI Vision<br>• Zero Cloud Latency<br>• Hardware-Backed Security<br>• Gesture-First Accessibility | "NavAI was built on three uncompromising principles:<br><br>First: **Absolute Independence.** NavAI does not rely on cloud AI APIs, remote vision servers, or monthly subscriptions. Its neural network runs directly on the device CPU.<br><br>Second: **Gesture-First Accessibility.** Traditional mobile apps are filled with tiny buttons that blind users can easily tap by accident. In NavAI, visual buttons are strictly display-only. Everything is controlled through intuitive multi-tap gestures across the entire screen.<br><br>Third: **Privacy & Security.** Your camera feed never leaves your phone, and your personal home location is encrypted using hardware-backed AES-256 keys in the Android Keystore." |

---

### Scene 3: Startup, Branding & Welcome Experience (1:45 – 2:30)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[ACTION]**<br>Presenter launches the NavAI app.<br><br>**[AUDIO FROM PHONE]**<br>*(Clear TTS voice)*<br>“Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time.”<br><br>**[VISUAL]**<br>Zoom on the screen: Live Subtitle panel prominently displays the spoken text in 19sp bold white typography on a black card with a yellow border. | "When you launch NavAI, the app immediately announces itself. There is no confusion about whether the app is running.<br><br>Notice the visual interface: it is designed in full compliance with WCAG AAA contrast ratios. Pure black `#121212` background, vibrant yellow `#FFD600`, and vivid cyan `#00E5FF`.<br><br>For deaf or hard-of-hearing users, or sighted companions assisting a user, our **Live Subtitles** show every single spoken phrase in real time." |

---

### Scene 4: Demonstration – Gestures & Display-Only Affordances (2:30 – 3:15)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[ACTION]**<br>Presenter casually touches and taps the visual buttons on screen (*Location, Distance & Time*, *Open Camera Assistance*, *Microphone*).<br><br>**[RESULT]**<br>Nothing triggers! No accidental screen changes.<br><br>**[ACTION]**<br>Presenter now performs a clear **Press and Hold (Long-Press)** anywhere on the screen.<br><br>**[AUDIO FROM PHONE]**<br>*(Phone vibrates with a double pulse)*<br>“You are at Sarang, Odisha, India. You are 450 metres away from home. The time is 3:45 PM.” | "Watch what happens when I touch the on-screen buttons. Nothing triggers. Why? Because blind users frequently grip or explore the phone glass with their fingers. To prevent frustrating accidental clicks, NavAI makes these buttons display-only indicators.<br><br>Instead, we use dedicated full-screen gestures.<br><br>I'll press and hold anywhere on the glass.<br><br>*(Phone responds)*<br><br>Instantly, NavAI gives a unified, protected announcement of my current location, my distance from home, and the local time. Notice that battery percentage is kept out of this announcement to keep it concise, and incoming gestures cannot cut this announcement off until it finishes." |

---

### Scene 5: Demonstration – Camera Navigation & Offline AI Vision (3:15 – 4:30)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[ACTION]**<br>Presenter **Double-Taps** anywhere on the Home Screen.<br><br>**[AUDIO FROM PHONE]**<br>“Starting camera guidance... Camera guidance started.”<br><br>**[VISUAL]**<br>Camera preview fills the screen edge-to-edge. A green badge in the top-left reads: **OFFLINE AI READY**.<br><br>**[ACTION]**<br>Presenter points the rear camera across the room toward a colleague standing ahead, and a chair or car visible outside.<br><br>**[AUDIO FROM PHONE]**<br>*(Within ~600 ms)*<br>“A person is visible ahead.”<br><br>**[ACTION]**<br>Presenter pans slightly to show a vehicle parked outside on the right.<br><br>**[AUDIO FROM PHONE]**<br>“A person is visible ahead and a car on the right.”<br><br>**[ACTION]**<br>Colleague steps out of frame. Phone detects the change.<br><br>**[AUDIO FROM PHONE]**<br>“A car is visible on the right.” | "Now let's launch our core feature: **Camera Navigation**.<br><br>I simply double-tap anywhere on the screen.<br><br>The camera activates in an immersive full-screen mode. The screen is locked awake so it won't sleep while walking.<br><br>Our embedded neural network—EfficientDet-Lite0 INT8—samples frames continuously every 600 milliseconds. It identifies people, counts them naturally, and classifies vehicles like cars, buses, trucks, and bicycles.<br><br>Listen to how natural the speech is: instead of saying 'Person at 0.42 confidence, bounding box 120, 300', it announces: *'A person is visible ahead and a car on the right.'*<br><br>And thanks to our 9-second temporal filter, if nothing changes, it stays quiet so the user can listen to their surroundings." |

---

### Scene 6: Demonstration – Voice Commands & Encrypted Home (4:30 – 5:30)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[ACTION]**<br>Presenter **Triple-Taps** anywhere on the glass.<br><br>**[AUDIO FROM PHONE]**<br>*(Subtle haptic click)*<br>“I'm listening.”<br><br>**[PRESENTER SPEAKS]**<br>“How far is my home?”<br><br>**[AUDIO FROM PHONE]**<br>“Checking distance to your home... You are at Sarang, Odisha, India. You are 450 metres away from home.”<br><br>**[ACTION]**<br>Presenter triple-taps again.<br><br>**[AUDIO FROM PHONE]**<br>“I'm listening.”<br><br>**[PRESENTER SPEAKS]**<br>“Do I need an umbrella today?”<br><br>**[AUDIO FROM PHONE]**<br>“Checking rain forecast... In Sarang, there is a 10 percent chance of rain today with clear skies. You likely do not need an umbrella.” | "Need to ask a question? Just triple-tap anywhere.<br><br>NavAI instantly pauses camera narration, pulses haptics, and says 'I'm listening.'<br><br>Users can ask about their location, distance from home, or check the weather.<br><br>Our weather system connects to the free Open-Meteo API, caches results for 15 minutes, and synthesizes direct conversational advice—telling you whether you need an umbrella, not just raw millimetres of rainfall.<br><br>Furthermore, when a user says 'Set this location as my home', their coordinates are encrypted using AES-256-GCM via the hardware-backed Android Keystore. Zero plain text coordinates are stored on disk." |

---

### Scene 7: Technical Architecture Overview (5:30 – 6:15)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[VISUAL]**<br>Display a clear architectural graphic highlighting:<br>1. CameraX 1.4.1<br>2. EfficientDet-Lite0 INT8 (320x320 UINT8, 2 CPU threads)<br>3. Spatial Position Analyzer<br>4. Android KeyStore AES-256-GCM<br>5. Jetpack Compose Material 3 | "Under the hood, NavAI is engineered for high reliability:<br><br>• Built in 100% Kotlin with Jetpack Compose Material 3.<br>• Vision is powered by an INT8-quantized EfficientDet-Lite0 model running on TensorFlow Lite. We pinned inference to 2 CPU threads, achieving consistent 50-millisecond execution without requiring internet access or high-end GPU hardware.<br>• A custom gesture detector balances multi-tap timing within an 850-millisecond window, prioritizing triple-taps over double-taps.<br>• And when active in camera mode, our lifecycle listener holds the screen awake, automatically releasing the awake lock the moment you return home to preserve battery life." |

---

### Scene 8: Limitations, Roadmap & Conclusion (6:15 – 7:00)

| Visual / Demonstration | Spoken Narration (Presenter) |
| :--- | :--- |
| **[VISUAL]**<br>Presenter returns to Home screen with a quick double-tap.<br>Camera zooms out to show the presenter holding the phone in front of them.<br><br>**[ON-SCREEN BULLETS]**<br>• Assistive Spatial Awareness Tool<br>• Fully Functional Working Prototype<br>• Designed with and for Accessibility | "As an honest technical team, we want to highlight our current boundaries:<br><br>First, NavAI is a spatial assistant, not an automated steering aid. It does not replace a white cane or guide dog.<br><br>Second, while our 80-class COCO model detects persons and vehicles reliably, smaller objects or extreme low-light environments remain a challenge.<br><br>Our future roadmap includes adding on-device depth estimation, expanded offline multi-lingual voice packages, and cross-platform accessibility integrations.<br><br>NavAI brings fast, private, intelligent environmental awareness into the hands of those who need it most—completely offline, secure, and accessible to everyone.<br><br>Thank you!" |

---

## Technical Q&A Cheat Sheet for Judges

When judges or reviewers ask technical questions after your presentation, use these verified answers:

1. **Q: Does NavAI send camera images to Google Gemini, OpenAI, or any cloud API?**  
   *Answer:* **No.** NavAI is 100% offline-first. All camera frames are processed directly on the smartphone CPU using TensorFlow Lite and our embedded `efficientdet_lite0_int8.tflite` model. Zero images or video streams ever leave the device.

2. **Q: What happens if an object is in the centre?**  
   *Answer:* The screen is divided into 3 equal horizontal zones: Left ($X < 0.333$), Centre ($0.333 \le X \le 0.666$), and Right ($X > 0.666$). For persons and vehicles, objects in the centre are announced naturally as being *"ahead"* (e.g., *"A person is visible ahead"*).

3. **Q: Why are buttons non-clickable on the Home screen?**  
   *Answer:* Blind and partially sighted users frequently touch the screen while holding the device or feeling its edges. Making visual buttons display-only prevents accidental touches from launching screens or interrupting speech, while full-screen multi-tap gestures and TalkBack custom actions provide intentional control.

4. **Q: How is the home location protected?**  
   *Answer:* Coordinates are encrypted with AES-256-GCM using a cryptographic key generated and stored inside the hardware-backed **Android KeyStore**. The ciphertext and 12-byte initialization vector are saved in private `SharedPreferences`. Decryption requires on-device hardware authentication.

5. **Q: Does weather forecasting work offline?**  
   *Answer:* Weather forecasting connects to the free, public Open-Meteo API using standard HTTP. It caches results for 15 minutes and within a 2 km radius. If offline, NavAI informs the user that an internet connection is needed for weather queries. All other features (Vision, Location, Distance, Time, Gestures, Speech) work offline.
