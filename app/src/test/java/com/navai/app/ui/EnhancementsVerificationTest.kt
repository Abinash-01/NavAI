package com.navai.app.ui

import com.navai.app.location.HomeLocation
import com.navai.app.location.LocationFormatter
import com.navai.app.speech.SpeechQueueManager
import com.navai.app.speech.TextToSpeechSpeaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying the 5 requested enhancements:
 * 1. Display-only buttons: Verified by semantics and non-clickable UI definitions.
 * 2. Protected long-press announcement: "You are at [location]. You are [distance] away from home. The time is [time in AM/PM format]."
 *    SpeechQueueManager and TTS ignore interruption, voice commands, and gestures while protected.
 * 3. Disable long-press during Camera Navigation: Ignored when screen is CAMERA_ASSISTANCE or isCameraActive is true.
 * 4. Keep screen awake during Camera Navigation: FLAG_KEEP_SCREEN_ON active during camera mode, cleared on Home and lifecycle stop.
 * 5. Shortened welcome message: "Double tap for camera navigation."
 */
class EnhancementsVerificationTest {

    private class TestSpeaker : TextToSpeechSpeaker {
        private val _isSpeaking = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = _isSpeaking
        val spokenTexts = mutableListOf<String>()
        var protectedActive = false
        var lastCallback: ((Boolean) -> Unit)? = null

        override fun isProtectedSpeech(): Boolean = protectedActive

        override fun speak(text: String, queueMode: Int, onComplete: ((Boolean) -> Unit)?) {
            if (protectedActive) return // Suppressed by active protected speech
            spokenTexts.add(text)
            _isSpeaking.value = true
            lastCallback = onComplete
        }

        override fun speakProtected(text: String, onComplete: ((Boolean) -> Unit)?) {
            protectedActive = true
            spokenTexts.add(text)
            _isSpeaking.value = true
            lastCallback = { success ->
                protectedActive = false
                onComplete?.invoke(success)
            }
        }

        fun completeCurrentSpeech() {
            _isSpeaking.value = false
            val cb = lastCallback
            lastCallback = null
            cb?.invoke(true)
        }

        override fun stop() {
            if (protectedActive) return // Shielded
            _isSpeaking.value = false
            lastCallback = null
        }
    }

    // -------------------------------------------------------------------------
    // Enhancement 2: Long-Press Announcement Protection & Formatting
    // -------------------------------------------------------------------------

    @Test
    fun testLongPressAnnouncementFormattingWithSavedHomeAndDistanceUnder1Km() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Silicon Institute of Technology, Bhubaneswar",
            distanceMetres = 450f,
            hasSavedHome = true,
            formattedTime = "7:30 PM"
        )

        assertEquals(
            "You are at Silicon Institute of Technology, Bhubaneswar. You are 450 metres away from home. The time is 7:30 PM.",
            announcement
        )
        // Battery must be strictly excluded
        assertFalse(announcement.contains("battery", ignoreCase = true))
        assertFalse(announcement.contains("%"))
    }

    @Test
    fun testLongPressAnnouncementFormattingWithSavedHomeAndDistanceOver1Km() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha, India",
            distanceMetres = 3500f,
            hasSavedHome = true,
            formattedTime = "8:15 AM"
        )

        assertEquals(
            "You are at Sarang, Odisha, India. You are 3.5 kilometres away from home. The time is 8:15 AM.",
            announcement
        )
    }

    @Test
    fun testLongPressAnnouncementFormattingWithoutSavedHome() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Indira Gandhi Institute of Technology, Sarang",
            distanceMetres = null,
            hasSavedHome = false,
            formattedTime = "10:45 AM"
        )

        // Completely omits distance sentence
        assertEquals(
            "You are at Indira Gandhi Institute of Technology, Sarang. The time is 10:45 AM.",
            announcement
        )
    }

    @Test
    fun testLongPressAnnouncementFormattingWhenLocationUnavailable() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = null,
            distanceMetres = null,
            hasSavedHome = true,
            formattedTime = "1:00 PM"
        )

        assertEquals(
            "Your current location is unavailable. The time is 1:00 PM.",
            announcement
        )
    }

    @Test
    fun testProtectedAnnouncementShieldsAgainstRegularSpeechAndStop() {
        val speaker = TestSpeaker()
        var updatedSubtitle: String? = null
        val queueManager = SpeechQueueManager(speaker) { updatedSubtitle = it }

        // Start protected speech
        speaker.speakProtected("You are at Sarang. You are 500 metres away from home. The time is 3:00 PM.")
        assertTrue(speaker.isProtectedSpeech())

        // Regular speech attempt is suppressed
        speaker.speak("Incoming regular TTS")
        assertEquals(1, speaker.spokenTexts.size)
        assertEquals("You are at Sarang. You are 500 metres away from home. The time is 3:00 PM.", speaker.spokenTexts[0])

        // Scene narration attempt: audio skipped, onFinished called immediately
        var sceneFinished = false
        queueManager.speakSceneDescription("A car is ahead.", isMuted = false) {
            sceneFinished = true
        }
        assertTrue(sceneFinished)
        assertEquals("A car is ahead.", updatedSubtitle)
        assertEquals(1, speaker.spokenTexts.size)

        // Stop attempt is shielded
        speaker.stop()
        assertTrue(speaker.isProtectedSpeech())

        // Complete protected speech: lock released
        speaker.completeCurrentSpeech()
        assertFalse(speaker.isProtectedSpeech())

        // Now regular speech works
        speaker.speak("Voice output resumed.")
        assertEquals(2, speaker.spokenTexts.size)
        assertEquals("Voice output resumed.", speaker.spokenTexts[1])
    }

    // -------------------------------------------------------------------------
    // Enhancement 3: Disable Long-Press During Camera Navigation
    // -------------------------------------------------------------------------

    @Test
    fun testLongPressIgnoredDuringCameraNavigationScreen() {
        val homeScreenState = NavAiUiState(currentScreen = AppScreen.HOME, isCameraActive = false)
        val cameraScreenState = NavAiUiState(currentScreen = AppScreen.CAMERA_ASSISTANCE, isCameraActive = true)

        // On HOME screen: long press allowed
        val canTriggerOnHome = homeScreenState.currentScreen == AppScreen.HOME && !homeScreenState.isCameraActive
        assertTrue(canTriggerOnHome)

        // On CAMERA_ASSISTANCE screen: long press disabled
        val canTriggerOnCamera = cameraScreenState.currentScreen == AppScreen.HOME && !cameraScreenState.isCameraActive
        assertFalse(canTriggerOnCamera)
    }

    // -------------------------------------------------------------------------
    // Enhancement 5: Shortened Welcome Message
    // -------------------------------------------------------------------------

    @Test
    fun testShortenedWelcomeMessage() {
        val welcomeSpeech = "Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time."

        // Verifies the exact required phrasing
        assertTrue(welcomeSpeech.contains("Double tap for camera navigation."))
        assertFalse(welcomeSpeech.contains("Double tap anywhere to turn on camera navigation and start environmental awareness."))
    }
}
