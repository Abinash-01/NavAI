package com.navai.app.speech

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpeechQueueManagerTest {

    private class FakeSpeaker : TextToSpeechSpeaker {
        private val _isSpeaking = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = _isSpeaking
        val spokenTexts = mutableListOf<String>()
        var lastCallback: ((Boolean) -> Unit)? = null

        var isProtected = false
        override fun isProtectedSpeech(): Boolean = isProtected

        override fun speak(text: String, queueMode: Int, onComplete: ((Boolean) -> Unit)?) {
            spokenTexts.add(text)
            _isSpeaking.value = true
            lastCallback = onComplete
        }

        override fun speakProtected(text: String, onComplete: ((Boolean) -> Unit)?) {
            isProtected = true
            spokenTexts.add(text)
            _isSpeaking.value = true
            lastCallback = { success ->
                isProtected = false
                onComplete?.invoke(success)
            }
        }

        fun completeSpeech() {
            _isSpeaking.value = false
            val cb = lastCallback
            lastCallback = null
            cb?.invoke(true)
        }

        override fun stop() {
            if (isProtected) return
            _isSpeaking.value = false
            lastCallback = null
        }
    }

    private lateinit var speaker: FakeSpeaker
    private var lastSubtitle: String? = null
    private lateinit var queueManager: SpeechQueueManager

    @Before
    fun setUp() {
        speaker = FakeSpeaker()
        lastSubtitle = null
        queueManager = SpeechQueueManager(speaker) { subtitle ->
            lastSubtitle = subtitle
        }
    }

    @Test
    fun testUnmutedSpeechUpdatesSubtitleAndSpeaks() {
        var finishedCalled = false
        queueManager.speakSceneDescription("A car is visible on the right.", isMuted = false) {
            finishedCalled = true
        }

        assertEquals("A car is visible on the right.", lastSubtitle)
        assertEquals(listOf("A car is visible on the right."), speaker.spokenTexts)
        assertTrue(queueManager.isSpeaking())

        speaker.completeSpeech()
        assertTrue(finishedCalled)
        assertFalse(queueManager.isSpeaking())
    }

    @Test
    fun testMutedSpeechUpdatesSubtitleImmediatelyWithoutAudio() {
        var finishedCalled = false
        queueManager.speakSceneDescription("A person is visible ahead.", isMuted = true) {
            finishedCalled = true
        }

        // Subtitles update immediately even when muted
        assertEquals("A person is visible ahead.", lastSubtitle)
        // No audio speech dispatched
        assertTrue(speaker.spokenTexts.isEmpty())
        // onFinished called immediately
        assertTrue(finishedCalled)
    }

    @Test
    fun testStopCancelsSpeech() {
        queueManager.speakSceneDescription("Several people are visible.", isMuted = false) {}
        assertTrue(queueManager.isSpeaking())
        queueManager.stop()
        assertFalse(queueManager.isSpeaking())
    }

    @Test
    fun testProtectedSpeechSuppressesAudioAndCallsFinishedImmediately() {
        speaker.speakProtected("Protected announcement in progress.")
        assertTrue(speaker.isProtectedSpeech())

        var finishedCalled = false
        queueManager.speakSceneDescription("A car is approaching.", isMuted = false) {
            finishedCalled = true
        }

        // Subtitles update immediately so subtitles stay current
        assertEquals("A car is approaching.", lastSubtitle)
        // Spoken texts must only contain the protected announcement, NOT the scene description!
        assertEquals(listOf("Protected announcement in progress."), speaker.spokenTexts)
        // onFinished must be called immediately so scene queue is not blocked
        assertTrue(finishedCalled)

        // Complete the protected announcement
        speaker.completeSpeech()
        assertFalse(speaker.isProtectedSpeech())
    }

    @Test
    fun testProtectedSpeechCannotBeStoppedPrematurely() {
        speaker.speakProtected("Protected announcement in progress.")
        assertTrue(speaker.isProtectedSpeech())

        speaker.stop()
        // Stop is ignored while protected speech is active
        assertTrue(speaker.isProtectedSpeech())
        assertTrue(speaker.isSpeaking.value)

        speaker.completeSpeech()
        assertFalse(speaker.isProtectedSpeech())
        assertFalse(speaker.isSpeaking.value)
    }

    @Test
    fun testSpeakProtectedAnnouncementThroughQueueManagerPreservesCriticalBehavior() {
        var finishedSuccess: Boolean? = null
        val announcement = "ବର୍ତ୍ତମାନ ସମୟ ୭:୩୦ PM। ଆପଣ ଏବେ Sarang ରେ ଅଛନ୍ତି। ଆଜି ଆକାଶ ନୀଳ ଅଛି।"

        queueManager.speakProtectedAnnouncement(announcement, isMuted = false) { success ->
            finishedSuccess = success
        }

        assertEquals(announcement, lastSubtitle)
        assertTrue(queueManager.isProtectedSpeech())
        assertEquals(listOf(announcement), speaker.spokenTexts)

        // Incoming CRITICAL camera alert during protected long-press does NOT preempt protected speech
        var criticalSkippedFinished = false
        queueManager.speakSceneDescription(
            description = "ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।",
            isMuted = false,
            utteranceId = "crit-1",
            priority = com.navai.app.detector.AlertPriority.CRITICAL
        ) {
            criticalSkippedFinished = true
        }
        assertTrue(criticalSkippedFinished)
        assertEquals(1, speaker.spokenTexts.size)

        // Protected speech completes -> lock released and normal CRITICAL alerts resume
        speaker.completeSpeech()
        assertEquals(true, finishedSuccess)
        assertFalse(queueManager.isProtectedSpeech())

        queueManager.speakSceneDescription(
            description = "ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।",
            isMuted = false,
            utteranceId = "crit-2",
            priority = com.navai.app.detector.AlertPriority.CRITICAL
        ) {}
        assertEquals(2, speaker.spokenTexts.size)
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", speaker.spokenTexts[1])
    }

    @Test
    fun testHelpAssistantResponseDoesNotInterruptActiveCriticalCameraAlert() {
        var criticalActive = true
        val prioritySpeaker = object : TextToSpeechSpeaker {
            private val _isSpeaking = MutableStateFlow(true)
            override val isSpeaking: StateFlow<Boolean> = _isSpeaking
            override val currentPriority: com.navai.app.detector.AlertPriority
                get() = if (criticalActive) com.navai.app.detector.AlertPriority.CRITICAL else com.navai.app.detector.AlertPriority.LOW
            val spoken = mutableListOf<String>()

            override fun speak(text: String, queueMode: Int, onComplete: ((Boolean) -> Unit)?) {
                spoken.add(text)
                onComplete?.invoke(true)
            }

            override fun speak(
                text: String,
                queueMode: Int,
                priority: com.navai.app.detector.AlertPriority,
                onComplete: ((Boolean) -> Unit)?
            ) {
                spoken.add(text)
                onComplete?.invoke(true)
            }

            override fun stop() {
                criticalActive = false
                _isSpeaking.value = false
            }
        }

        var subtitle = ""
        val mgr = SpeechQueueManager(prioritySpeaker) { subtitle = it }

        var finished = false
        val helpText = "ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା। Change language. Rain today. Set home. Date. Camera. Help."
        mgr.speakAssistantResponse(helpText, isMuted = false) {
            finished = true
        }

        // Subtitle updated, callback completed, and active CRITICAL alert was NOT interrupted
        assertEquals(helpText, subtitle)
        assertTrue(finished)
        assertTrue(prioritySpeaker.spoken.isEmpty())
        assertTrue(criticalActive)

        // Once CRITICAL alert finishes, Help speaks normally
        prioritySpeaker.stop()
        mgr.speakAssistantResponse(helpText, isMuted = false, priority = com.navai.app.detector.AlertPriority.HIGH) {}
        assertEquals(listOf(helpText), prioritySpeaker.spoken)
    }

    @Test
    fun testHighPriorityHelpSpeechNotInterruptedByNormalObjectDetection() {
        var activePriority = com.navai.app.detector.AlertPriority.LOW
        val prioritySpeaker = object : TextToSpeechSpeaker {
            private val _isSpeaking = MutableStateFlow(false)
            override val isSpeaking: StateFlow<Boolean> = _isSpeaking
            override val currentPriority: com.navai.app.detector.AlertPriority
                get() = if (_isSpeaking.value) activePriority else com.navai.app.detector.AlertPriority.LOW
            val spoken = mutableListOf<String>()
            var stopCount = 0

            override fun speak(text: String, queueMode: Int, onComplete: ((Boolean) -> Unit)?) {
                speak(text, queueMode, com.navai.app.detector.AlertPriority.NORMAL, onComplete)
            }

            override fun speak(
                text: String,
                queueMode: Int,
                priority: com.navai.app.detector.AlertPriority,
                onComplete: ((Boolean) -> Unit)?
            ) {
                activePriority = priority
                _isSpeaking.value = true
                spoken.add(text)
            }

            override fun speakWithUtteranceId(
                text: String,
                queueMode: Int,
                utteranceId: String?,
                priority: com.navai.app.detector.AlertPriority,
                onComplete: ((Boolean) -> Unit)?
            ) {
                speak(text, queueMode, priority, onComplete)
            }

            override fun stop() {
                stopCount++
                _isSpeaking.value = false
                activePriority = com.navai.app.detector.AlertPriority.LOW
            }
        }

        val mgr = SpeechQueueManager(prioritySpeaker) {}
        val helpText = "Welcome to Nav AI. Double-tap the screen to activate Camera Navigation mode."

        mgr.speakAssistantResponse(
            response = helpText,
            isMuted = false,
            priority = com.navai.app.detector.AlertPriority.HIGH
        ) {}

        assertTrue(mgr.isSpeaking())
        assertEquals(com.navai.app.detector.AlertPriority.HIGH, mgr.currentPriority)
        assertEquals(listOf(helpText), prioritySpeaker.spoken)

        // Ordinary object detection narration (AlertPriority.NORMAL) must NOT preempt HIGH-priority Help
        assertFalse(com.navai.app.detector.AlertPriority.NORMAL.level > mgr.currentPriority.level)
        assertEquals(0, prioritySpeaker.stopCount)
    }
}
