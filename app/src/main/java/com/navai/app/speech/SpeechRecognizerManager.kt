package com.navai.app.speech

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.navai.app.language.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages Android SpeechRecognizer lifecycle, audio level callbacks, and recognition events.
 * Must be created and invoked on the Android Main thread.
 */
class SpeechRecognizerManager(
    private val context: Context,
    private val onResultReceived: (String) -> Unit,
    private val onErrorReceived: (Int, String) -> Unit,
    private val onListeningStateChanged: (Boolean) -> Unit = {},
    private val onCandidatesReceived: ((List<String>) -> Unit)? = null
) {

    companion object {
        private const val TAG = "SpeechRecognizerMgr"
        const val MAX_RECOGNITION_RESULTS = 5
        val COMMAND_RECOGNITION_LOCALE: String = AppLanguage.ENGLISH.localeTag

        /**
         * Diagnostic logging switch for development troubleshooting.
         * Additionally restricted at runtime to debuggable builds.
         */
        var DIAGNOSTIC_LOGS_ENABLED = true

        private val COMMAND_BIASING_PHRASES = listOf(
            "Change language",
            "Rain today",
            "Set home",
            "Date",
            "Camera",
            "Help"
        )

        internal fun biasingStringsFor(@Suppress("UNUSED_PARAMETER") language: AppLanguage): List<String> {
            return COMMAND_BIASING_PHRASES
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null

    private var currentLanguage: AppLanguage = AppLanguage.DEFAULT

    fun setLanguage(language: AppLanguage) {
        currentLanguage = language
        logDiagnostic(
            "App response language updated to ${language.localeTag} (${language.name}); " +
                "voice command recognition stays $COMMAND_RECOGNITION_LOCALE"
        )
    }

    fun getCurrentLanguage(): AppLanguage = currentLanguage

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _rmsDb = MutableStateFlow(0f)
    val rmsDb: StateFlow<Float> = _rmsDb.asStateFlow()

    private fun isDebuggableBuild(): Boolean {
        return try {
            val appInfo = context.applicationInfo ?: return false
            (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun logDiagnostic(message: String) {
        if (!DIAGNOSTIC_LOGS_ENABLED || !isDebuggableBuild()) return
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {}
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _isListening.value = true
            onListeningStateChanged(true)
        }

        override fun onBeginningOfSpeech() {
            _isListening.value = true
        }

        override fun onRmsChanged(rmsdB: Float) {
            _rmsDb.value = rmsdB
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            _isListening.value = false
            onListeningStateChanged(false)
        }

        override fun onError(error: Int) {
            _isListening.value = false
            _rmsDb.value = 0f
            onListeningStateChanged(false)

            val message = getErrorMessage(error)
            logDiagnostic("Recognition error (recLang=$COMMAND_RECOGNITION_LOCALE, respLang=${currentLanguage.localeTag}): code=$error, msg=$message")
            onErrorReceived(error, message)
        }

        override fun onResults(results: Bundle?) {
            _isListening.value = false
            _rmsDb.value = 0f
            onListeningStateChanged(false)

            val rawMatches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val cleanedMatches = rawMatches.map { it.trim() }.filter { it.isNotBlank() }
            logDiagnostic("Final recognition results (recLang=$COMMAND_RECOGNITION_LOCALE, respLang=${currentLanguage.localeTag}): $cleanedMatches")

            if (cleanedMatches.isNotEmpty()) {
                if (onCandidatesReceived != null) {
                    onCandidatesReceived.invoke(cleanedMatches)
                } else {
                    onResultReceived(cleanedMatches.first())
                }
            } else {
                onErrorReceived(
                    SpeechRecognizer.ERROR_NO_MATCH,
                    "No speech recognized. Please try again."
                )
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            if (partials.isNotEmpty()) {
                logDiagnostic("Partial recognition results (recLang=$COMMAND_RECOGNITION_LOCALE): $partials")
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    /**
     * Checks if recognition service is available on this device.
     */
    fun isRecognitionAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(context)
    }

    /**
     * Pure-Kotlin representation of the active speech recognition configuration.
     */
    data class RecognitionConfig(
        val languageTag: String,
        val languagePreference: String,
        val maxResults: Int,
        val partialResults: Boolean,
        val onlyReturnLanguagePreference: Boolean,
        val additionalLanguages: List<String>,
        val biasingStrings: List<String>
    )

    /**
     * Builds the recognition configuration for short English voice commands regardless
     * of whether the app response language is Odia or English.
     */
    fun buildRecognitionConfig(): RecognitionConfig {
        return RecognitionConfig(
            languageTag = COMMAND_RECOGNITION_LOCALE,
            languagePreference = COMMAND_RECOGNITION_LOCALE,
            maxResults = MAX_RECOGNITION_RESULTS,
            partialResults = true,
            onlyReturnLanguagePreference = false,
            additionalLanguages = emptyList(),
            biasingStrings = biasingStringsFor(currentLanguage)
        )
    }

    /**
     * Builds the [RecognizerIntent] configured for the current [AppLanguage].
     * Requests up to [MAX_RECOGNITION_RESULTS] alternatives, enables partial results for diagnostics,
     * avoids mixing English into Odia-only recognition, and attaches language biasing hints on API 33+.
     */
    internal fun createRecognitionIntent(): Intent {
        val cfg = buildRecognitionConfig()
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, cfg.languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, cfg.languagePreference)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, cfg.maxResults)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, cfg.partialResults)
            if (cfg.onlyReturnLanguagePreference) {
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cfg.biasingStrings.isNotEmpty()) {
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_BIASING_STRINGS,
                    ArrayList(cfg.biasingStrings)
                )
            }
        }
    }

    /**
     * Starts listening for user speech on the main thread.
     */
    fun startListening() {
        mainHandler.post {
            try {
                if (speechRecognizer == null) {
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                        setRecognitionListener(recognitionListener)
                    }
                }

                val intent = createRecognitionIntent()
                logDiagnostic(
                    "Starting speech recognition with language=${currentLanguage.localeTag}, " +
                        "maxResults=$MAX_RECOGNITION_RESULTS, sdk=${Build.VERSION.SDK_INT}"
                )

                speechRecognizer?.startListening(intent)
                _isListening.value = true
                onListeningStateChanged(true)
            } catch (e: Exception) {
                _isListening.value = false
                onListeningStateChanged(false)
                onErrorReceived(
                    SpeechRecognizer.ERROR_CLIENT,
                    "Unable to start listening: ${e.localizedMessage ?: "Unknown error"}"
                )
            }
        }
    }

    /**
     * Stops listening for speech.
     */
    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {}
            _isListening.value = false
            _rmsDb.value = 0f
            onListeningStateChanged(false)
        }
    }

    /**
     * Cancels active recognition and frees SpeechRecognizer resources.
     */
    fun destroy() {
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {}
            speechRecognizer = null
            _isListening.value = false
            _rmsDb.value = 0f
            onListeningStateChanged(false)
        }
    }

    private fun getErrorMessage(errorCode: Int): String {
        return when (errorCode) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Please check your microphone."
            SpeechRecognizer.ERROR_CLIENT -> "Speech recognizer client error."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
            SpeechRecognizer.ERROR_NETWORK -> "Network error during speech recognition."
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout. Please check your connection."
            SpeechRecognizer.ERROR_NO_MATCH -> "No speech was understood. Please try again."
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice assistant is busy. Please try again in a moment."
            SpeechRecognizer.ERROR_SERVER -> "Recognition server error. Please try again."
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected. Tap the microphone when you are ready."
            else -> "Speech recognition error ($errorCode). Please try again."
        }
    }
}
