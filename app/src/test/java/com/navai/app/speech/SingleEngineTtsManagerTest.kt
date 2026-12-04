package com.navai.app.speech

import android.content.ContextWrapper
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.navai.app.detector.AlertPriority
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/**
 * Unit test suite verifying single-engine Google TextToSpeech mixed-language architecture:
 * 1. Odia-only announcements.
 * 2. English-only announcements.
 * 3. Odia-English-Odia mixed announcements.
 * 4. English place names inside Odia sentences.
 * 5. NavAI acronym inside Odia announcements.
 * 6. Sequential playback without overlap.
 * 7. Priority interruption of a complete mixed-language announcement.
 * 8. Protected announcements.
 * 9. Language switching during pending announcements.
 * 10. Unsupported language handling.
 * 11. TTS callback completion and cancellation.
 * 12. Confirmation that only one TTS engine instance exists.
 */
class SingleEngineTtsManagerTest {

    private class FakeTtsEngineClient(
        override val enginePackage: String? = null,
        var supportedLocales: Set<Locale> = setOf(
            Locale.forLanguageTag("or-IN"),
            Locale.forLanguageTag("en-IN"),
            Locale.US
        )
    ) : TtsEngineClient {
        override var isInitialized: Boolean = false
        var listener: UtteranceProgressListener? = null
        val spokenUtterances = mutableListOf<SpokenUtterance>()
        var currentLocale: Locale? = null
        var currentSpeechRate: Float = 1.0f
        val speechRateHistory = mutableListOf<Float>()
        var stopCount: Int = 0
        var shutdownCalled: Boolean = false

        data class SpokenUtterance(
            val text: CharSequence,
            val queueMode: Int,
            val utteranceId: String?,
            val localeAtCall: Locale?,
            val speechRateAtCall: Float = 1.0f
        )

        override fun isLanguageAvailable(locale: Locale): Int {
            return if (supportedLocales.contains(locale)) {
                TextToSpeech.LANG_AVAILABLE
            } else {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        override fun setLanguage(locale: Locale): Int {
            currentLocale = locale
            return if (supportedLocales.contains(locale)) {
                TextToSpeech.LANG_AVAILABLE
            } else {
                TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        override fun setSpeechRate(rate: Float): Int {
            currentSpeechRate = rate
            speechRateHistory.add(rate)
            return TextToSpeech.SUCCESS
        }

        override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener) {
            this.listener = listener
        }

        override fun speak(
            text: CharSequence,
            queueMode: Int,
            params: Bundle?,
            utteranceId: String?
        ): Int {
            spokenUtterances.add(SpokenUtterance(text, queueMode, utteranceId, currentLocale, currentSpeechRate))
            return TextToSpeech.SUCCESS
        }

        override fun stop(): Int {
            stopCount++
            return TextToSpeech.SUCCESS
        }

        override fun shutdown() {
            shutdownCalled = true
            isInitialized = false
        }

        fun triggerStart(utteranceId: String?) {
            listener?.onStart(utteranceId)
        }

        fun triggerDone(utteranceId: String?) {
            listener?.onDone(utteranceId)
        }

        fun triggerError(utteranceId: String?) {
            @Suppress("DEPRECATION")
            listener?.onError(utteranceId)
        }
    }

    private val dummyContext = ContextWrapper(null)
    private lateinit var fakeEngine: FakeTtsEngineClient

    @Before
    fun setUp() {
        fakeEngine = FakeTtsEngineClient()
    }

    // 1. Odia-only announcements
    @Test
    fun test1_OdiaOnlyAnnouncements() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        var completeCalled = false
        ttsManager.speak("ସାମ୍ନାରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।") { success ->
            completeCalled = true
            assertTrue(success)
        }

        // Only 1 segment is generated and dispatched
        assertEquals(1, fakeEngine.spokenUtterances.size)
        val utt = fakeEngine.spokenUtterances[0]
        assertEquals("ସାମ୍ନାରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", utt.text)
        assertEquals(Locale.forLanguageTag("or-IN"), utt.localeAtCall)

        fakeEngine.triggerStart(utt.utteranceId)
        assertTrue(ttsManager.isSpeaking.value)

        fakeEngine.triggerDone(utt.utteranceId)
        assertFalse(ttsManager.isSpeaking.value)
        assertTrue(completeCalled)
    }

    // 2. English-only announcements
    @Test
    fun test2_EnglishOnlyAnnouncements() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ENGLISH,
            engineClient = fakeEngine
        )

        var completeCalled = false
        ttsManager.speak("You are currently in Sarang, Odisha, India.") { success ->
            completeCalled = true
            assertTrue(success)
        }

        assertEquals(1, fakeEngine.spokenUtterances.size)
        val utt = fakeEngine.spokenUtterances[0]
        assertEquals("You are currently in Sarang, Odisha, India.", utt.text)
        assertEquals(Locale.forLanguageTag("en-IN"), utt.localeAtCall)

        fakeEngine.triggerDone(utt.utteranceId)
        assertTrue(completeCalled)
    }

    // 3. Odia-English-Odia mixed announcements
    @Test
    fun test3_OdiaEnglishOdiaMixedAnnouncements() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        var completeCalled = false
        ttsManager.speak("ଆପଣ ଏବେ Sarang, Odisha, India ରେ ଅଛନ୍ତି।") { success ->
            completeCalled = true
            assertTrue(success)
        }

        // Subtitle displays full announcement immediately
        assertEquals("ଆପଣ ଏବେ Sarang, Odisha, India ରେ ଅଛନ୍ତି।", ttsManager.currentSpeech.value)

        // Only Segment 0 (Odia) is dispatched initially
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals("ଆପଣ ଏବେ", fakeEngine.spokenUtterances[0].text)
        assertEquals(Locale.forLanguageTag("or-IN"), fakeEngine.spokenUtterances[0].localeAtCall)

        // Segment 0 completes -> triggers Segment 1 (English)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)
        assertEquals(2, fakeEngine.spokenUtterances.size)
        assertEquals("Sarang, Odisha, India", fakeEngine.spokenUtterances[1].text)
        assertEquals(Locale.forLanguageTag("en-IN"), fakeEngine.spokenUtterances[1].localeAtCall)

        // Segment 1 completes -> triggers Segment 2 (Odia)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId)
        assertEquals(3, fakeEngine.spokenUtterances.size)
        assertEquals("ରେ ଅଛନ୍ତି।", fakeEngine.spokenUtterances[2].text)
        assertEquals(Locale.forLanguageTag("or-IN"), fakeEngine.spokenUtterances[2].localeAtCall)

        // Segment 2 completes -> Announcement finishes
        assertFalse(completeCalled)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[2].utteranceId)
        assertTrue(completeCalled)
        assertFalse(ttsManager.isSpeaking.value)
    }

    // 4. English place names inside Odia sentences
    @Test
    fun test4_EnglishPlaceNamesInsideOdiaSentences() {
        val announcement = NarrationLocalizer.formatLocationOnlyAnnouncement("Dhenkanal, Odisha", AppLanguage.ODIA)
        assertEquals("ଆପଣ ଏବେ Dhenkanal, Odisha ରେ ଅଛନ୍ତି।", announcement.fullText)
        assertEquals(3, announcement.segments.size)

        assertEquals("ଆପଣ ଏବେ", announcement.segments[0].text)
        assertEquals(AppLanguage.ODIA, announcement.segments[0].language)

        assertEquals("Dhenkanal, Odisha", announcement.segments[1].text)
        assertEquals(AppLanguage.ENGLISH, announcement.segments[1].language)

        assertEquals("ରେ ଅଛନ୍ତି।", announcement.segments[2].text)
        assertEquals(AppLanguage.ODIA, announcement.segments[2].language)
    }

    // 5. NavAI acronym inside Odia announcements
    @Test
    fun test5_NavAiAcronymInsideOdiaAnnouncements() {
        val welcomePrompt = "NavAI କୁ ସ୍ୱାଗତ। କ୍ୟାମେରା ନେଭିଗେସନ୍ ପାଇଁ ଦୁଇଥର ଟ୍ୟାପ୍ କରନ୍ତୁ।"
        val announcement = NarrationLocalizer.toSpokenAnnouncement(welcomePrompt, AppLanguage.ODIA)

        assertTrue(announcement.segments.size >= 2)
        assertEquals("Nav AI", announcement.segments[0].text)
        assertEquals(AppLanguage.ENGLISH, announcement.segments[0].language)

        assertTrue(announcement.segments[1].text.startsWith("କୁ ସ୍ୱାଗତ"))
        assertEquals(AppLanguage.ODIA, announcement.segments[1].language)
    }

    // 6. Sequential playback without overlap
    @Test
    fun test6_SequentialPlaybackWithoutOverlap() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        ttsManager.speak("ଆପଣଙ୍କ battery ୮୦ ପ୍ରତିଶତ ଅଛି।")

        // First segment only
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals("ଆପଣଙ୍କ", fakeEngine.spokenUtterances[0].text)

        // Verify next segment is NOT dispatched until previous segment completes
        assertEquals(1, fakeEngine.spokenUtterances.size)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)
        assertEquals(2, fakeEngine.spokenUtterances.size)
        assertEquals("battery", fakeEngine.spokenUtterances[1].text)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId)
        assertEquals(3, fakeEngine.spokenUtterances.size)
        assertEquals("୮୦ ପ୍ରତିଶତ ଅଛି।", fakeEngine.spokenUtterances[2].text)
    }

    // 7. Priority interruption of a complete mixed-language announcement
    @Test
    fun test7_PriorityInterruptionOfMixedAnnouncement() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        var mixedCallbackSuccess: Boolean? = null
        ttsManager.speak(
            text = "ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି।",
            queueMode = TextToSpeech.QUEUE_FLUSH,
            priority = AlertPriority.NORMAL
        ) { success ->
            mixedCallbackSuccess = success
        }

        // Mixed announcement starts with Segment 0
        assertEquals(1, fakeEngine.spokenUtterances.size)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)

        // Segment 1 (English) is now active
        assertEquals(2, fakeEngine.spokenUtterances.size)
        val stopsBefore = fakeEngine.stopCount

        // CRITICAL Person alert preempts with QUEUE_FLUSH
        var criticalSuccess: Boolean? = null
        ttsManager.speak(
            text = "ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।",
            queueMode = TextToSpeech.QUEUE_FLUSH,
            priority = AlertPriority.CRITICAL
        ) { success ->
            criticalSuccess = success
        }

        // Engine stop was invoked to kill active speech
        assertTrue(fakeEngine.stopCount > stopsBefore)

        // Previous announcement was cancelled with false
        assertEquals(false, mixedCallbackSuccess)

        // Current active speech is now the CRITICAL alert
        val criticalUtt = fakeEngine.spokenUtterances.last()
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", criticalUtt.text)
        assertEquals(AlertPriority.CRITICAL, ttsManager.currentPriority)

        // Complete the CRITICAL alert
        fakeEngine.triggerDone(criticalUtt.utteranceId)
        assertEquals(true, criticalSuccess)
        assertEquals(AlertPriority.LOW, ttsManager.currentPriority)
    }

    // 8. Protected announcements
    @Test
    fun test8_ProtectedAnnouncements() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        var protectedDone = false
        ttsManager.speakProtected("ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି।") { success ->
            protectedDone = success
        }

        assertTrue(ttsManager.isProtectedSpeech())

        // Regular speech attempted during protected speech is rejected
        var regularRejected = false
        ttsManager.speak("Regular notice", priority = AlertPriority.NORMAL) { success ->
            regularRejected = !success
        }
        assertTrue(regularRejected)

        // Stop is ignored during protected speech
        val stopsBefore = fakeEngine.stopCount
        ttsManager.stop()
        assertEquals(stopsBefore, fakeEngine.stopCount)
        assertTrue(ttsManager.isProtectedSpeech())

        // Finish protected segments sequentially
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId) // "ଆପଣ ଏବେ"
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId) // "Sarang, Odisha"
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[2].utteranceId) // "ରେ ଅଛନ୍ତି।"

        assertTrue(protectedDone)
        assertFalse(ttsManager.isProtectedSpeech())
    }

    // 9. Language switching during pending announcements
    @Test
    fun test9_LanguageSwitchingDuringSpeech() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        ttsManager.speak("ଆପଣ ଏବେ Sarang ରେ ଅଛନ୍ତି।")
        fakeEngine.triggerStart(fakeEngine.spokenUtterances[0].utteranceId)
        assertTrue(ttsManager.isSpeaking.value)

        val stopsBefore = fakeEngine.stopCount

        // Switch language to English
        ttsManager.setLanguage(AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, ttsManager.currentLanguage.value)
        assertTrue(fakeEngine.stopCount > stopsBefore)
        assertFalse(ttsManager.isSpeaking.value)
    }

    // 10. Unsupported language handling
    @Test
    fun test10_UnsupportedLanguageHandling() {
        // Engine without Odia voice data installed
        val limitedEngine = FakeTtsEngineClient(
            supportedLocales = setOf(Locale.forLanguageTag("en-IN"), Locale.US)
        )
        limitedEngine.isInitialized = true

        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = limitedEngine
        )

        // Odia preference is retained
        assertEquals(AppLanguage.ODIA, ttsManager.currentLanguage.value)

        // Spoken announcement does not crash and is dispatched to engine safely
        ttsManager.speak(
            text = "ଆପଣ ଏବେ Sarang ରେ ଅଛନ୍ତି।",
            priority = AlertPriority.CRITICAL
        )

        assertEquals(1, limitedEngine.spokenUtterances.size)
        assertEquals("ଆପଣ ଏବେ", limitedEngine.spokenUtterances[0].text)
    }

    // 11. TTS callback completion and cancellation
    @Test
    fun test11_TtsCallbackCompletionAndCancellation() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        // 11a: Success completion on all segments
        var finishedSuccess: Boolean? = null
        ttsManager.speak("ଆପଣ ଏବେ Sarang ରେ ଅଛନ୍ତି।") { success ->
            finishedSuccess = success
        }

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[2].utteranceId)
        assertEquals(true, finishedSuccess)

        // 11b: Cancellation via forceStop
        var cancelledCallback: Boolean? = null
        ttsManager.speak("ଆପଣ ଏବେ Sarang ରେ ଅଛନ୍ତି।") { success ->
            cancelledCallback = success
        }
        ttsManager.forceStop()
        assertEquals(false, cancelledCallback)
    }

    // 12. Confirmation that only one TTS engine instance exists
    @Test
    fun test12_ConfirmationOnlyOneTtsEngineInstanceExists() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        assertSame(fakeEngine, ttsManager.engine)

        // Speak Odia-English-Odia
        ttsManager.speak("ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି।")
        assertSame(fakeEngine, ttsManager.engine)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)
        assertSame(fakeEngine, ttsManager.engine)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId)
        assertSame(fakeEngine, ttsManager.engine)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[2].utteranceId)
        assertSame(fakeEngine, ttsManager.engine)

        // Switch to English
        ttsManager.setLanguage(AppLanguage.ENGLISH)
        assertSame(fakeEngine, ttsManager.engine)

        // Speak English
        ttsManager.speak("You are currently in Sarang.")
        assertSame(fakeEngine, ttsManager.engine)

        // Switch back to Odia
        ttsManager.setLanguage(AppLanguage.ODIA)
        assertSame(fakeEngine, ttsManager.engine)
    }

    // 13. Default speech rate configuration (restored to 1.0f)
    @Test
    fun test13_DefaultSpeechRateConfiguration() {
        assertEquals(1.0f, TtsManager.DEFAULT_SPEECH_RATE, 0.001f)
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )
        assertEquals(1.0f, ttsManager.speechRate, 0.001f)
    }

    // 14. Speech rate applied on initialization
    @Test
    fun test14_SpeechRateAppliedOnInitialization() {
        fakeEngine.isInitialized = true
        // Start engine with drifted rate to verify init enforces 1.0f
        fakeEngine.currentSpeechRate = 1.1f

        TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        // Verifies speech rate was restored/enforced to 1.0f during engine init / language application
        assertEquals(1.0f, fakeEngine.currentSpeechRate, 0.001f)
        assertTrue(fakeEngine.speechRateHistory.contains(1.0f))
    }

    // 15. Speech rate applied consistently to Odia and English speech
    @Test
    fun test15_SpeechRateAppliedConsistentlyToOdiaAndEnglish() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        // Odia announcement
        ttsManager.speak("ସାମ୍ନାରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।")
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals(Locale.forLanguageTag("or-IN"), fakeEngine.spokenUtterances[0].localeAtCall)
        assertEquals(1.0f, fakeEngine.spokenUtterances[0].speechRateAtCall, 0.001f)

        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)

        // Switch to English
        ttsManager.setLanguage(AppLanguage.ENGLISH)
        ttsManager.speak("Person ahead.")
        assertEquals(2, fakeEngine.spokenUtterances.size)
        assertEquals(Locale.forLanguageTag("en-IN"), fakeEngine.spokenUtterances[1].localeAtCall)
        assertEquals(1.0f, fakeEngine.spokenUtterances[1].speechRateAtCall, 0.001f)
    }

    // 16. Speech rate applied to all segments in mixed-language announcement
    @Test
    fun test16_SpeechRateAppliedToAllSegmentsInMixedLanguageAnnouncement() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        ttsManager.speak("ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି।")
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals(1.0f, fakeEngine.spokenUtterances[0].speechRateAtCall, 0.001f)
        assertEquals("ଆପଣ ଏବେ", fakeEngine.spokenUtterances[0].text)

        // Segment 1 (English)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)
        assertEquals(2, fakeEngine.spokenUtterances.size)
        assertEquals(1.0f, fakeEngine.spokenUtterances[1].speechRateAtCall, 0.001f)
        assertEquals("Sarang, Odisha", fakeEngine.spokenUtterances[1].text)

        // Segment 2 (Odia)
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[1].utteranceId)
        assertEquals(3, fakeEngine.spokenUtterances.size)
        assertEquals(1.0f, fakeEngine.spokenUtterances[2].speechRateAtCall, 0.001f)
        assertEquals("ରେ ଅଛନ୍ତି।", fakeEngine.spokenUtterances[2].text)
    }

    // 17. Speech rate reapplied on locale change
    @Test
    fun test17_SpeechRateReappliedOnLocaleChange() {
        fakeEngine.isInitialized = true
        val ttsManager = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        // Simulate engine speech rate drift after locale change
        fakeEngine.currentSpeechRate = 1.2f

        // Switch language
        ttsManager.setLanguage(AppLanguage.ENGLISH)

        // Verifies speech rate is reapplied to 1.0f on locale change
        assertEquals(1.0f, fakeEngine.currentSpeechRate, 0.001f)

        // Switch back to Odia
        fakeEngine.currentSpeechRate = 0.85f
        ttsManager.setLanguage(AppLanguage.ODIA)
        assertEquals(1.0f, fakeEngine.currentSpeechRate, 0.001f)
    }

    // 18. Welcome announcement speaks four-tap OCR instruction in both Odia and English
    @Test
    fun test18_WelcomeAnnouncementSpeaksFourTapOcrInstructionInOdiaAndEnglish() {
        fakeEngine.isInitialized = true
        val odiaTts = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ODIA,
            engineClient = fakeEngine
        )

        val odiaWelcome = NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA)
        odiaTts.speak(odiaWelcome)
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals(Locale.forLanguageTag("or-IN"), fakeEngine.spokenUtterances[0].localeAtCall)
        assertTrue(
            fakeEngine.spokenUtterances[0].text.contains(
                "କୌଣସି ବି ଇଂଲିସ୍ ଲେଖା ପଢ଼ିବା ପାଇଁ ସ୍କ୍ରିନ୍ ରେ ଚାରି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ଓ କ୍ୟାମେରା ସାମ୍ନାରେ ଦେଖାନ୍ତୁ।"
            )
        )
        fakeEngine.triggerDone(fakeEngine.spokenUtterances[0].utteranceId)

        fakeEngine.spokenUtterances.clear()
        val englishTts = TtsManager(
            context = dummyContext,
            initialLanguage = AppLanguage.ENGLISH,
            engineClient = fakeEngine
        )
        val englishWelcome = NarrationLocalizer.welcomeSpeech(AppLanguage.ENGLISH)
        englishTts.speak(englishWelcome)
        assertEquals(1, fakeEngine.spokenUtterances.size)
        assertEquals(Locale.forLanguageTag("en-IN"), fakeEngine.spokenUtterances[0].localeAtCall)
        assertTrue(
            fakeEngine.spokenUtterances[0].text.contains(
                "To read any English text, tap the screen four times and show the text in front of the camera."
            )
        )
    }
}

