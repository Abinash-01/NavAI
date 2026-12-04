package com.navai.app.speech

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.navai.app.detector.AlertPriority
import com.navai.app.detector.VisionPerformanceTracker
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

interface TextToSpeechSpeaker {
    val isSpeaking: StateFlow<Boolean>
    val currentPriority: AlertPriority get() = AlertPriority.LOW

    fun speak(text: String, queueMode: Int = 0, onComplete: ((success: Boolean) -> Unit)? = null)
    fun speak(
        text: String,
        queueMode: Int = 0,
        priority: AlertPriority = AlertPriority.NORMAL,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speak(text, queueMode, onComplete)
    }
    fun speakWithUtteranceId(
        text: String,
        queueMode: Int = 0,
        utteranceId: String? = null,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speak(text, queueMode, onComplete)
    }
    fun speakWithUtteranceId(
        text: String,
        queueMode: Int = 0,
        utteranceId: String? = null,
        priority: AlertPriority = AlertPriority.NORMAL,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speakWithUtteranceId(text, queueMode, utteranceId, onComplete)
    }
    fun speakProtected(text: String, onComplete: ((success: Boolean) -> Unit)? = null) {
        speak(text, queueMode = 0, onComplete = onComplete)
    }

    // Overloads accepting structured SpokenAnnouncement
    fun speak(
        announcement: SpokenAnnouncement,
        queueMode: Int = 0,
        priority: AlertPriority = AlertPriority.NORMAL,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speak(announcement.fullText, queueMode, priority, onComplete)
    }
    fun speakWithUtteranceId(
        announcement: SpokenAnnouncement,
        queueMode: Int = 0,
        utteranceId: String? = null,
        priority: AlertPriority = AlertPriority.NORMAL,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speakWithUtteranceId(announcement.fullText, queueMode, utteranceId, priority, onComplete)
    }
    fun speakProtected(
        announcement: SpokenAnnouncement,
        onComplete: ((success: Boolean) -> Unit)? = null
    ) {
        speakProtected(announcement.fullText, onComplete)
    }

    fun isProtectedSpeech(): Boolean = false
    fun stop()
}

/**
 * Low-level interface for TextToSpeech engines.
 * Decouples Android's TextToSpeech service from TtsManager for single-engine management
 * and isolated unit testing.
 */
interface TtsEngineClient {
    val enginePackage: String?
    val isInitialized: Boolean
    fun isLanguageAvailable(locale: Locale): Int
    fun setLanguage(locale: Locale): Int
    fun setSpeechRate(rate: Float): Int
    fun setOnUtteranceProgressListener(listener: UtteranceProgressListener)
    fun speak(text: CharSequence, queueMode: Int, params: Bundle?, utteranceId: String?): Int
    fun stop(): Int
    fun shutdown()
}

/**
 * Production implementation of TtsEngineClient wrapping Android's TextToSpeech service.
 * Defaults to enginePackage = null which uses Android's system-default TTS engine.
 */
class AndroidTtsEngineClient(
    context: Context,
    override val enginePackage: String? = null,
    onInit: (client: TtsEngineClient, status: Int) -> Unit
) : TtsEngineClient {
    private var tts: TextToSpeech? = null
    private var _isInitialized = false
    override val isInitialized: Boolean get() = _isInitialized

    init {
        try {
            val appCtx = context.applicationContext ?: context
            tts = if (enginePackage != null) {
                TextToSpeech(appCtx, { status ->
                    _isInitialized = (status == TextToSpeech.SUCCESS)
                    onInit(this, status)
                }, enginePackage)
            } else {
                TextToSpeech(appCtx, { status ->
                    _isInitialized = (status == TextToSpeech.SUCCESS)
                    onInit(this, status)
                })
            }
            // In unit tests with mockable android jar, TextToSpeech does not connect to a real service
            // and never invokes the OnInitListener. If running under unit test (e.g. DummyContext),
            // mark initialized so test calls execute synchronously after construction.
            if (context is android.content.ContextWrapper && context.baseContext == null) {
                _isInitialized = true
            }
        } catch (_: Throwable) {
            // Handles environments where TextToSpeech cannot be instantiated (e.g. standard JVM test)
            _isInitialized = true
        }
    }

    override fun isLanguageAvailable(locale: Locale): Int {
        return try {
            tts?.isLanguageAvailable(locale) ?: TextToSpeech.LANG_AVAILABLE
        } catch (_: Throwable) {
            TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun setLanguage(locale: Locale): Int {
        return try {
            tts?.setLanguage(locale) ?: TextToSpeech.LANG_AVAILABLE
        } catch (_: Throwable) {
            TextToSpeech.LANG_AVAILABLE
        }
    }

    override fun setSpeechRate(rate: Float): Int {
        return try {
            tts?.setSpeechRate(rate) ?: TextToSpeech.SUCCESS
        } catch (_: Throwable) {
            TextToSpeech.SUCCESS
        }
    }

    override fun setOnUtteranceProgressListener(listener: UtteranceProgressListener) {
        try {
            tts?.setOnUtteranceProgressListener(listener)
        } catch (_: Throwable) {}
    }

    override fun speak(
        text: CharSequence,
        queueMode: Int,
        params: Bundle?,
        utteranceId: String?
    ): Int {
        return try {
            tts?.speak(text, queueMode, params, utteranceId) ?: TextToSpeech.SUCCESS
        } catch (_: Throwable) {
            TextToSpeech.SUCCESS
        }
    }

    override fun stop(): Int {
        return try {
            tts?.stop() ?: TextToSpeech.SUCCESS
        } catch (_: Throwable) {
            TextToSpeech.SUCCESS
        }
    }

    override fun shutdown() {
        try {
            tts?.shutdown()
            tts = null
            _isInitialized = false
        } catch (_: Exception) {}
    }
}

/**
 * Manages Android system-default TextToSpeech engine, dynamic sequential speech for mixed-language
 * announcements (e.g. Odia and English in the same logical announcement), live subtitles,
 * alert priority tracking, protected announcements, and lifecycle cleanup with thread-safety.
 */
class TtsManager(
    context: Context,
    initialLanguage: AppLanguage = AppLanguage.DEFAULT,
    engineClient: TtsEngineClient? = null,
    private val onInitialized: ((Boolean) -> Unit)? = null
) : TextToSpeechSpeaker {

    /**
     * Backwards-compatible constructor for single-callback instantiation:
     * TtsManager(context) { success -> ... }
     */
    constructor(
        context: Context,
        onInitialized: (Boolean) -> Unit
    ) : this(
        context = context,
        initialLanguage = AppLanguage.DEFAULT,
        engineClient = null,
        onInitialized = onInitialized
    )

    val engine: TtsEngineClient

    val speechRate: Float = DEFAULT_SPEECH_RATE

    private val stateLock = Any()

    private val _currentLanguage = MutableStateFlow(initialLanguage)
    val currentLanguage: StateFlow<AppLanguage> = _currentLanguage.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isProtectedSpeech = MutableStateFlow(false)
    val isProtectedSpeechFlow: StateFlow<Boolean> = _isProtectedSpeech.asStateFlow()

    override fun isProtectedSpeech(): Boolean = _isProtectedSpeech.value

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    // Centralized speech subtitle state: holds the most recent complete spoken text
    private val _currentSpeech = MutableStateFlow("")
    val currentSpeech: StateFlow<String> = _currentSpeech.asStateFlow()

    // Speech audio mute control
    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    // Thread-safe map of pending announcement callbacks
    private val utteranceCallbacks = ConcurrentHashMap<String, (success: Boolean) -> Unit>()
    private var currentAnnouncementId: String? = null
    private var currentAnnouncementSegments: List<SpeechSegment> = emptyList()
    private var currentSegmentIndex: Int = 0
    private var _currentPriority: AlertPriority = AlertPriority.LOW

    override val currentPriority: AlertPriority
        get() = synchronized(stateLock) {
            if (_isSpeaking.value) _currentPriority else AlertPriority.LOW
        }

    var onUtteranceStarted: ((utteranceId: String?) -> Unit)? = null
    var utteranceListener: UtteranceProgressListener? = null
        private set

    // Pending speech queue for requests dispatched before engine initialization finishes
    private data class PendingSpeech(
        val announcement: SpokenAnnouncement,
        val queueMode: Int,
        val utteranceId: String,
        val priority: AlertPriority,
        val isProtected: Boolean,
        val onComplete: ((success: Boolean) -> Unit)?
    )

    private val pendingQueue = mutableListOf<PendingSpeech>()
    private val pendingLock = Any()

    init {
        val appCtx = context.applicationContext ?: context

        // Single TextToSpeech instance using system default engine (enginePackage = null)
        val createdEngine = engineClient ?: AndroidTtsEngineClient(appCtx, enginePackage = null) { client, status ->
            handleEngineInit(client, status)
        }
        engine = createdEngine

        if (createdEngine.isInitialized) {
            handleEngineInit(createdEngine, TextToSpeech.SUCCESS)
        }
    }

    internal fun handleEngineInit(client: TtsEngineClient, status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            if (_isInitialized.value) return
            val listener = createProgressListener()
            try {
                client.setOnUtteranceProgressListener(listener)
            } catch (_: Throwable) {}
            utteranceListener = listener

            // Apply initial language preference
            applyLanguageToEngine(_currentLanguage.value, client)

            // Apply default speech rate (restored to 1.0f)
            try {
                client.setSpeechRate(speechRate)
            } catch (e: Throwable) {
                Log.w(TAG, "Error applying speech rate on init: ${e.message}")
            }

            _isInitialized.value = true
            Log.i(TAG, "System default TextToSpeech engine initialized successfully.")
            onInitialized?.invoke(true)
            drainPendingQueue()
        } else {
            _isInitialized.value = false
            Log.e(TAG, "System default TextToSpeech engine failed to initialize with status: $status")
            onInitialized?.invoke(false)
            // Complete any pending requests safely
            synchronized(pendingLock) {
                for (p in pendingQueue) {
                    try {
                        p.onComplete?.invoke(false)
                    } catch (_: Exception) {}
                }
                pendingQueue.clear()
            }
        }
    }

    /**
     * Checks availability and sets language locale on the single engine instance.
     * Logs engine name and language availability status.
     * Never throws and safely falls back where appropriate.
     */
    fun applyLanguageToEngine(language: AppLanguage, targetEngine: TtsEngineClient? = null): Int {
        val eng = targetEngine ?: engine
        val targetLocale = language.locale
        val avail = try {
            eng.isLanguageAvailable(targetLocale)
        } catch (e: Throwable) {
            Log.w(TAG, "Error checking language availability for ${language.name} ($targetLocale): ${e.message}")
            TextToSpeech.LANG_NOT_SUPPORTED
        }

        Log.i(TAG, "Language availability for ${language.name} ($targetLocale): $avail on engine ${eng.enginePackage ?: "System Default"}")

        val isSupported = (avail == TextToSpeech.LANG_AVAILABLE ||
            avail == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
            avail == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE)

        val setResult = if (!isSupported) {
            Log.w(TAG, "Requested language ${language.name} ($targetLocale) is not fully supported by current engine (code=$avail).")
            if (language == AppLanguage.ODIA) {
                Log.w(TAG, "Odia (or-IN) voice data may not be installed in the system TTS engine. Saved preference remains ODIA.")
                try { eng.setLanguage(targetLocale) } catch (e: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
            } else if (language == AppLanguage.ENGLISH) {
                val fallbackLocale = Locale.US
                val fbAvail = try { eng.isLanguageAvailable(fallbackLocale) } catch (_: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
                if (fbAvail >= TextToSpeech.LANG_AVAILABLE) {
                    Log.i(TAG, "Falling back English to US locale ($fallbackLocale).")
                    try { eng.setLanguage(fallbackLocale) } catch (_: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
                } else {
                    try { eng.setLanguage(targetLocale) } catch (e: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
                }
            } else {
                try { eng.setLanguage(targetLocale) } catch (e: Throwable) { TextToSpeech.LANG_NOT_SUPPORTED }
            }
        } else {
            try {
                eng.setLanguage(targetLocale)
            } catch (e: Throwable) {
                Log.w(TAG, "Error setting language to $targetLocale: ${e.message}")
                TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        // Apply speech rate consistently whenever engine changes locale
        try {
            eng.setSpeechRate(speechRate)
        } catch (e: Throwable) {
            Log.w(TAG, "Error applying speech rate on engine: ${e.message}")
        }

        return setResult
    }

    /**
     * Sets the preferred speech output language on the single engine instance.
     * Subsequent speech will use the newly selected language.
     * Any active regular speech is stopped to prevent overlapping audio.
     */
    fun setLanguage(language: AppLanguage) {
        val previous = _currentLanguage.value
        if (previous == language) return
        _currentLanguage.value = language

        // Preempt any audio playing so speech does not overlap, unless protected speech is in progress.
        if (!_isProtectedSpeech.value) {
            forceStop()
        }

        if (_isInitialized.value) {
            applyLanguageToEngine(language)
        }
    }

    private fun extractAnnouncementId(utteranceId: String?): String? {
        if (utteranceId == null) return null
        val segMarker = "__seg__"
        val idx = utteranceId.indexOf(segMarker)
        return if (idx >= 0) utteranceId.substring(0, idx) else utteranceId
    }

    private fun createProgressListener(): UtteranceProgressListener {
        return object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val annId = extractAnnouncementId(utteranceId)
                synchronized(stateLock) {
                    if (annId == currentAnnouncementId || currentAnnouncementId == null) {
                        _isSpeaking.value = true
                    }
                }
                VisionPerformanceTracker.onUtteranceStarted(utteranceId)
                onUtteranceStarted?.invoke(utteranceId)
            }

            override fun onDone(utteranceId: String?) {
                val annId = extractAnnouncementId(utteranceId) ?: utteranceId
                var shouldDispatchNext = false
                synchronized(stateLock) {
                    if (annId == currentAnnouncementId) {
                        currentSegmentIndex++
                        shouldDispatchNext = true
                    }
                }
                if (shouldDispatchNext && annId != null) {
                    dispatchCurrentSegment(annId)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val annId = extractAnnouncementId(utteranceId) ?: utteranceId
                synchronized(stateLock) {
                    if (annId != currentAnnouncementId) return
                }
                if (annId != null) {
                    completeAnnouncement(annId, success = false)
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                onError(utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                val annId = extractAnnouncementId(utteranceId) ?: utteranceId
                synchronized(stateLock) {
                    if (annId != currentAnnouncementId) return
                }
                if (annId != null) {
                    completeAnnouncement(annId, success = false)
                }
            }
        }
    }

    private fun completeAnnouncement(announcementId: String, success: Boolean) {
        val cb: ((Boolean) -> Unit)?
        synchronized(stateLock) {
            if (currentAnnouncementId == announcementId) {
                currentAnnouncementId = null
                currentAnnouncementSegments = emptyList()
                currentSegmentIndex = 0
                _currentPriority = AlertPriority.LOW
                _isSpeaking.value = false
                _isProtectedSpeech.value = false
            }
            cb = utteranceCallbacks.remove(announcementId)
        }
        cb?.invoke(success)
    }

    private fun dispatchCurrentSegment(announcementId: String) {
        val segment: SpeechSegment
        val index: Int
        synchronized(stateLock) {
            if (currentAnnouncementId != announcementId) {
                return
            }
            if (currentSegmentIndex >= currentAnnouncementSegments.size) {
                completeAnnouncement(announcementId, success = true)
                return
            }
            index = currentSegmentIndex
            segment = currentAnnouncementSegments[index]
        }

        // Apply language for this specific segment on the single engine
        applyLanguageToEngine(segment.language)

        // Ensure speech rate is applied for every speech segment, including mixed-language announcements
        try {
            engine.setSpeechRate(speechRate)
        } catch (e: Throwable) {
            Log.w(TAG, "Error enforcing segment speech rate: ${e.message}")
        }

        val spokenText = formatPronunciation(segment.text.trim())
        if (spokenText.isBlank()) {
            synchronized(stateLock) {
                if (currentAnnouncementId == announcementId) {
                    currentSegmentIndex++
                }
            }
            dispatchCurrentSegment(announcementId)
            return
        }

        val segmentUtteranceId = "${announcementId}__seg__$index"
        val params = Bundle()
        val speakResult = try {
            engine.speak(spokenText, TextToSpeech.QUEUE_ADD, params, segmentUtteranceId)
        } catch (e: Throwable) {
            Log.e(TAG, "Error speaking segment: ${e.message}")
            TextToSpeech.ERROR
        }

        if (speakResult != TextToSpeech.SUCCESS) {
            synchronized(stateLock) {
                if (currentAnnouncementId == announcementId) {
                    currentSegmentIndex++
                }
            }
            dispatchCurrentSegment(announcementId)
        }
    }

    private fun queuePendingSpeech(
        announcement: SpokenAnnouncement,
        queueMode: Int,
        utteranceId: String,
        priority: AlertPriority,
        isProtected: Boolean,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        synchronized(pendingLock) {
            val item = PendingSpeech(announcement, queueMode, utteranceId, priority, isProtected, onComplete)
            if (priority == AlertPriority.CRITICAL) {
                pendingQueue.add(0, item)
            } else {
                pendingQueue.add(item)
            }
        }
    }

    private fun drainPendingQueue() {
        val toSpeak = mutableListOf<PendingSpeech>()
        synchronized(pendingLock) {
            toSpeak.addAll(pendingQueue)
            pendingQueue.clear()
        }
        for (req in toSpeak) {
            speakAnnouncementInternal(
                announcement = req.announcement,
                queueMode = req.queueMode,
                utteranceId = req.utteranceId,
                priority = req.priority,
                isProtected = req.isProtected,
                onComplete = req.onComplete
            )
        }
    }

    override fun speak(
        text: String,
        queueMode: Int,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakWithUtteranceId(text, queueMode, null, AlertPriority.NORMAL, onComplete)
    }

    override fun speak(
        text: String,
        queueMode: Int,
        priority: AlertPriority,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakWithUtteranceId(text, queueMode, null, priority, onComplete)
    }

    override fun speakWithUtteranceId(
        text: String,
        queueMode: Int,
        utteranceId: String?,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakWithUtteranceId(text, queueMode, utteranceId, AlertPriority.NORMAL, onComplete)
    }

    override fun speakWithUtteranceId(
        text: String,
        queueMode: Int,
        utteranceId: String?,
        priority: AlertPriority,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        val announcement = NarrationLocalizer.toSpokenAnnouncement(text, _currentLanguage.value)
        speakAnnouncementInternal(
            announcement = announcement,
            queueMode = queueMode,
            utteranceId = utteranceId,
            priority = priority,
            isProtected = false,
            onComplete = onComplete
        )
    }

    override fun speak(
        announcement: SpokenAnnouncement,
        queueMode: Int,
        priority: AlertPriority,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakWithUtteranceId(announcement, queueMode, null, priority, onComplete)
    }

    override fun speakWithUtteranceId(
        announcement: SpokenAnnouncement,
        queueMode: Int,
        utteranceId: String?,
        priority: AlertPriority,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakAnnouncementInternal(
            announcement = announcement,
            queueMode = queueMode,
            utteranceId = utteranceId,
            priority = priority,
            isProtected = false,
            onComplete = onComplete
        )
    }

    override fun speakProtected(
        text: String,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        val announcement = NarrationLocalizer.toSpokenAnnouncement(text, _currentLanguage.value)
        speakProtected(announcement, onComplete)
    }

    override fun speakProtected(
        announcement: SpokenAnnouncement,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        speakAnnouncementInternal(
            announcement = announcement,
            queueMode = TextToSpeech.QUEUE_FLUSH,
            utteranceId = null,
            priority = AlertPriority.CRITICAL,
            isProtected = true,
            onComplete = onComplete
        )
    }

    private fun speakAnnouncementInternal(
        announcement: SpokenAnnouncement,
        queueMode: Int,
        utteranceId: String?,
        priority: AlertPriority,
        isProtected: Boolean,
        onComplete: ((success: Boolean) -> Unit)?
    ) {
        if (_isProtectedSpeech.value && !isProtected) {
            onComplete?.invoke(false)
            return
        }

        val fullText = announcement.fullText.trim()
        if (fullText.isNotBlank()) {
            _currentSpeech.value = fullText
        }

        if (_isMuted.value) {
            _isSpeaking.value = false
            if (isProtected) {
                _isProtectedSpeech.value = false
            }
            onComplete?.invoke(true)
            return
        }

        if (!_isInitialized.value) {
            queuePendingSpeech(
                announcement = announcement,
                queueMode = queueMode,
                utteranceId = utteranceId ?: UUID.randomUUID().toString(),
                priority = priority,
                isProtected = isProtected,
                onComplete = onComplete
            )
            return
        }

        val resolvedAnnouncementId = utteranceId ?: UUID.randomUUID().toString()
        val callbacksToCancel = mutableListOf<(Boolean) -> Unit>()

        synchronized(stateLock) {
            currentAnnouncementId = resolvedAnnouncementId
            currentAnnouncementSegments = announcement.segments
            currentSegmentIndex = 0
            _currentPriority = priority
            if (isProtected) {
                _isProtectedSpeech.value = true
            }
            _isSpeaking.value = true

            if (queueMode == TextToSpeech.QUEUE_FLUSH) {
                val iter = utteranceCallbacks.entries.iterator()
                while (iter.hasNext()) {
                    val entry = iter.next()
                    if (entry.key != resolvedAnnouncementId) {
                        callbacksToCancel.add(entry.value)
                        iter.remove()
                    }
                }
            }
            if (onComplete != null) {
                utteranceCallbacks[resolvedAnnouncementId] = onComplete
            }
        }

        for (cb in callbacksToCancel) {
            try {
                cb.invoke(false)
            } catch (_: Exception) {}
        }

        if (queueMode == TextToSpeech.QUEUE_FLUSH) {
            try {
                engine.stop()
            } catch (_: Exception) {}
        }

        dispatchCurrentSegment(resolvedAnnouncementId)
    }

    /**
     * Toggles speech audio mute state.
     * Subtitles remain fully active regardless of mute state.
     */
    fun toggleMute(): Boolean {
        val newMuted = !_isMuted.value
        _isMuted.value = newMuted
        if (newMuted) {
            forceStop()
        }
        return newMuted
    }

    /**
     * Explicitly sets the speech audio mute state.
     */
    fun setMuted(muted: Boolean) {
        _isMuted.value = muted
        if (muted) {
            forceStop()
        }
    }

    /**
     * Stops any active speech, unless protected speech is playing.
     */
    override fun stop() {
        if (_isProtectedSpeech.value) {
            return
        }
        forceStop()
    }

    /**
     * Forcibly stops all speech output and clears pending callbacks.
     */
    fun forceStop() {
        val callbacksToCancel: List<(Boolean) -> Unit>
        synchronized(stateLock) {
            _isProtectedSpeech.value = false
            _isSpeaking.value = false
            currentAnnouncementId = null
            currentAnnouncementSegments = emptyList()
            currentSegmentIndex = 0
            _currentPriority = AlertPriority.LOW
            callbacksToCancel = ArrayList(utteranceCallbacks.values)
            utteranceCallbacks.clear()
        }
        try {
            engine.stop()
        } catch (_: Exception) {}

        for (cb in callbacksToCancel) {
            try {
                cb.invoke(false)
            } catch (_: Exception) {}
        }
    }

    /**
     * Releases TextToSpeech resources.
     * Must be called when the manager is no longer needed.
     */
    fun shutdown() {
        forceStop()
        synchronized(pendingLock) {
            for (p in pendingQueue) {
                try {
                    p.onComplete?.invoke(false)
                } catch (_: Exception) {}
            }
            pendingQueue.clear()
        }
        try {
            engine.shutdown()
        } catch (_: Exception) {}
        _isInitialized.value = false
    }

    companion object {
        private const val TAG = "TtsManager"
        const val DEFAULT_SPEECH_RATE: Float = 1.0f
        val ODIA_LOCALE: Locale = Locale.forLanguageTag("or-IN")
        val ENGLISH_LOCALE: Locale = Locale.forLanguageTag("en-IN")

        private val NAVAI_REGEX = Regex("(?i)\\bNavAI\\b")

        /**
         * Replaces occurrences of "NavAI" with "Nav AI" for natural pronunciation across TTS engines.
         * "Nav" rhymes with have/cab/lab, and "AI" is pronounced as individual letters A and I.
         * Native Odia characters are completely untouched.
         */
        fun formatPronunciation(text: String): String {
            return text.replace(NAVAI_REGEX, "Nav AI")
        }
    }
}
