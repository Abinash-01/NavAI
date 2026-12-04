package com.navai.app.ui

import android.app.Application
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.navai.app.camera.AppInteractionMode
import com.navai.app.camera.CameraFrameManager
import com.navai.app.camera.CameraModeController
import com.navai.app.camera.CameraModeSessionCoordinator
import com.navai.app.camera.FrameProcessingMode
import com.navai.app.command.CommandType
import com.navai.app.command.OdiaCommandRecognizer
import com.navai.app.command.VoiceCommandHandler
import com.navai.app.detector.AlertPriority
import com.navai.app.detector.OfflineObjectDetector
import com.navai.app.detector.OfflineSceneManager
import com.navai.app.language.AppLanguage
import com.navai.app.location.HomeLocation
import com.navai.app.location.HomeLocationStorage
import com.navai.app.location.HomeLocationStore
import com.navai.app.location.LocationFormatter
import com.navai.app.location.LocationHelper
import com.navai.app.location.LocationProvider
import com.navai.app.location.LocationQueryResult
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.network.NetworkMonitor
import com.navai.app.network.NetworkStatusProvider
import com.navai.app.ocr.MlKitOcrEngine
import com.navai.app.ocr.OcrReadingManager
import com.navai.app.speech.SpeechQueueManager
import com.navai.app.speech.SpeechRecognizerManager
import com.navai.app.speech.TtsManager
import com.navai.app.storage.OfflineInformationStore
import com.navai.app.storage.OfflineStorage
import com.navai.app.storage.StoredDistance
import com.navai.app.storage.StoredLocation
import com.navai.app.system.HapticFeedbackHelper
import com.navai.app.system.SystemInfoHelper
import com.navai.app.weather.WeatherIntent
import com.navai.app.weather.WeatherResult
import com.navai.app.weather.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * UI State for NavAI.
 */
data class NavAiUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val assistantStatus: String = "Starting NavAI...",
    val recognizedText: String = "",
    val assistantResponse: String = NarrationLocalizer.WELCOME_DISPLAY_ODIA,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isTtsReady: Boolean = false,
    val errorMessage: String? = null,

    // Language Preference
    val selectedLanguage: AppLanguage = AppLanguage.DEFAULT,

    // Camera Assistance & Mode state
    val interactionMode: AppInteractionMode = AppInteractionMode.MAIN_MENU,
    val isCameraActive: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val cameraStatusMessage: String = "Offline AI Ready",

    // Live Subtitles & Speech Control
    val liveSubtitle: String = "NavAI is observing your surroundings...",
    val isSpeechMuted: Boolean = false
)

enum class PendingHomeAction {
    REPLACE_HOME,
    REMOVE_HOME
}

/**
 * ViewModel orchestrating speech recognition, text-to-speech, camera assistance,
 * location queries, weather broadcasts, offline AI vision scene narration, and UI state.
 */
class MainViewModel @JvmOverloads constructor(
    application: Application,
    val offlineStore: OfflineStorage = OfflineInformationStore(application.applicationContext),
    val weatherService: WeatherService = WeatherService(offlineStore = offlineStore),
    val networkMonitor: NetworkStatusProvider = NetworkMonitor(application.applicationContext),
    customLocationProvider: LocationProvider? = null,
    customHomeStore: HomeLocationStorage? = null
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val systemInfoHelper = SystemInfoHelper(appContext)
    private val locationProvider: LocationProvider = customLocationProvider ?: LocationHelper(appContext, offlineStore)
    val homeLocationStore: HomeLocationStorage = customHomeStore ?: HomeLocationStore(appContext)
    private val hapticHelper = HapticFeedbackHelper(appContext)
    private val commandHandler = VoiceCommandHandler(systemInfoHelper)

    // Offline AI Vision & OCR Components
    val offlineObjectDetector = OfflineObjectDetector(appContext)
    val mlKitOcrEngine = MlKitOcrEngine(appContext)
    val cameraFrameManager = CameraFrameManager()
    val cameraModeController = CameraModeController()

    private val _selectedLanguage = MutableStateFlow(offlineStore.getLanguage())
    val selectedLanguage: StateFlow<AppLanguage> = _selectedLanguage.asStateFlow()

    private val _uiState = MutableStateFlow(NavAiUiState(selectedLanguage = offlineStore.getLanguage()))
    val uiState: StateFlow<NavAiUiState> = _uiState.asStateFlow()

    private var hasAudioPermission: Boolean = false
    private var requestAudioPermissionAction: (() -> Unit)? = null
    private var autoStartListeningPending = false
    private var appStartupTriggered = false

    // Camera permission actions and auto-start flag
    private var hasCameraPermission: Boolean = false
    private var requestCameraPermissionAction: (() -> Unit)? = null
    private var autoStartCameraPending = false
    private var pendingCameraLaunchMode: AppInteractionMode = AppInteractionMode.CAMERA_NAVIGATION

    // Location permission actions and pending query flags
    private var hasLocationPermission: Boolean = false
    private var requestLocationPermissionAction: (() -> Unit)? = null
    private var pendingLocationQuery = false
    private var pendingSaveHomeQuery = false
    private var pendingHomeAction: PendingHomeAction? = null

    // Location caching for responsive long-press and weather queries
    private var lastKnownPlaceName: String? = null
    private var lastKnownLatitude: Double? = null
    private var lastKnownLongitude: Double? = null
    private var lastKnownLocationTimestamp: Long = 0L
    private val locationCacheTtlMs: Long = 90_000L // 90 seconds

    private val isRefreshing = AtomicBoolean(false)

    var isProtectedAnnouncementActive: Boolean = false
        private set
    private var protectedAnnouncementSafetyJob: Job? = null

    private lateinit var ttsManager: TtsManager
    private lateinit var speechManager: SpeechRecognizerManager

    lateinit var speechQueueManager: SpeechQueueManager
        private set
    lateinit var offlineSceneManager: OfflineSceneManager
        private set
    lateinit var ocrReadingManager: OcrReadingManager
        private set
    lateinit var cameraModeSessionCoordinator: CameraModeSessionCoordinator
        private set

    init {
        hydrateOfflineData()
        initSpeechServices()
        initVisionServices()
        initNetworkMonitoring()
    }

    private fun hydrateOfflineData() {
        val storedLang = offlineStore.getLanguage()
        _selectedLanguage.value = storedLang
        _uiState.update { it.copy(selectedLanguage = storedLang) }
        if (::ttsManager.isInitialized) {
            ttsManager.setLanguage(storedLang)
        }
        if (::speechManager.isInitialized) {
            speechManager.setLanguage(storedLang)
        }

        val storedLoc = offlineStore.getLocation()
        if (storedLoc != null) {
            lastKnownPlaceName = storedLoc.placeName
            lastKnownLatitude = storedLoc.latitude
            lastKnownLongitude = storedLoc.longitude
            lastKnownLocationTimestamp = storedLoc.timestampMs
        }
        weatherService.hydrateFromStorage()
    }

    /**
     * Sets and persists the user's preferred application language (ODIA or ENGLISH).
     * Updates StateFlow immediately and saves to persistent storage.
     */
    fun setLanguage(language: AppLanguage) {
        if (_selectedLanguage.value == language) return
        _selectedLanguage.value = language
        _uiState.update { it.copy(selectedLanguage = language) }
        offlineStore.saveLanguage(language)
        if (::ttsManager.isInitialized) {
            ttsManager.setLanguage(language)
        }
        if (::speechManager.isInitialized) {
            speechManager.setLanguage(language)
        }
    }

    /**
     * Toggles the user's preferred language between ODIA and ENGLISH and persists the choice.
     */
    fun toggleLanguage(): AppLanguage {
        val current = _selectedLanguage.value
        val newLang = if (current == AppLanguage.ODIA) AppLanguage.ENGLISH else AppLanguage.ODIA
        setLanguage(newLang)
        return newLang
    }

    private fun initNetworkMonitoring() {
        networkMonitor.startMonitoring()
        viewModelScope.launch {
            var wasPreviouslyOnline: Boolean? = null
            networkMonitor.isOnlineFlow.collect { isOnline ->
                if (isOnline && wasPreviouslyOnline == false) {
                    triggerBackgroundRefresh()
                } else if (isOnline && wasPreviouslyOnline == null) {
                    triggerBackgroundRefresh()
                }
                wasPreviouslyOnline = isOnline
            }
        }
    }

    /**
     * Refreshes weather, location, and distance in the background when connectivity becomes available.
     * Guarded by AtomicBoolean to prevent simultaneous duplicate refresh operations.
     */
    fun triggerBackgroundRefresh() {
        if (!isRefreshing.compareAndSet(false, true)) {
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                var currentLat = lastKnownLatitude
                var currentLon = lastKnownLongitude
                var currentPlace = lastKnownPlaceName

                if (locationProvider.hasLocationPermission() && locationProvider.isLocationEnabled()) {
                    val locResult = locationProvider.queryCurrentLocation()
                    if (locResult is LocationQueryResult.Success) {
                        if (locResult.latitude != null && locResult.longitude != null) {
                            currentLat = locResult.latitude
                            currentLon = locResult.longitude
                            currentPlace = locResult.placeName
                            withContext(Dispatchers.Main) {
                                updateLocationCache(locResult.placeName, locResult.latitude, locResult.longitude)
                            }
                        }
                    }
                }

                val home = homeLocationStore.getHomeLocation()
                if (home != null && currentLat != null && currentLon != null) {
                    val dist = LocationFormatter.calculateDistanceMetres(
                        currentLat, currentLon, home.latitude, home.longitude
                    )
                    offlineStore.saveDistance(
                        StoredDistance(dist, currentLat, currentLon, System.currentTimeMillis())
                    )
                }

                val targetLat = currentLat ?: home?.latitude
                val targetLon = currentLon ?: home?.longitude
                if (targetLat != null && targetLon != null) {
                    val weatherResult = weatherService.getWeather(targetLat, targetLon)
                    if (weatherResult is WeatherResult.Success) {
                        weatherService.saveWeatherToStorage(weatherResult.forecast, currentPlace)
                    }
                }
            } catch (_: Exception) {
                // Background refresh failed; previously stored information is preserved
            } finally {
                isRefreshing.set(false)
            }
        }
    }

    private fun initSpeechServices() {
        val initialLang = offlineStore.getLanguage()
        ttsManager = TtsManager(appContext, initialLanguage = initialLang) { success ->
            _uiState.update {
                it.copy(
                    isTtsReady = success,
                    assistantStatus = if (success) "Ready" else "Voice output unavailable"
                )
            }
            if (success && !appStartupTriggered) {
                appStartupTriggered = true
                runStartupSequence()
            }
        }

        speechManager = SpeechRecognizerManager(
            context = appContext,
            onResultReceived = { recognizedText ->
                handleSpeechCandidates(listOf(recognizedText))
            },
            onErrorReceived = { _, errorMessage ->
                handleSpeechError(errorMessage)
            },
            onListeningStateChanged = { isListening ->
                _uiState.update {
                    it.copy(
                        isListening = isListening,
                        assistantStatus = if (isListening) "Listening..." else if (it.isSpeaking) "Speaking..." else "Ready"
                    )
                }
            },
            onCandidatesReceived = { candidates ->
                handleSpeechCandidates(candidates)
            }
        ).apply {
            setLanguage(_selectedLanguage.value)
        }

        // Observe TTS speaking state
        viewModelScope.launch {
            ttsManager.isSpeaking.collect { isSpeaking ->
                _uiState.update {
                    it.copy(
                        isSpeaking = isSpeaking,
                        assistantStatus = when {
                            isSpeaking -> "Speaking..."
                            it.isListening -> "Listening..."
                            else -> "Ready"
                        }
                    )
                }
            }
        }

        // Centralized speech-to-subtitle synchronization
        viewModelScope.launch {
            ttsManager.currentSpeech.collect { spokenText ->
                if (spokenText.isNotBlank()) {
                    _uiState.update {
                        it.copy(liveSubtitle = spokenText)
                    }
                }
            }
        }

        // Observe speech mute state
        viewModelScope.launch {
            ttsManager.isMuted.collect { isMuted ->
                _uiState.update {
                    it.copy(isSpeechMuted = isMuted)
                }
            }
        }
    }

    private fun initVisionServices() {
        cameraFrameManager.setProcessingMode(FrameProcessingMode.IDLE)

        speechQueueManager = SpeechQueueManager(
            ttsSpeaker = ttsManager,
            onSubtitleChanged = { subtitle ->
                _uiState.update { it.copy(liveSubtitle = subtitle) }
            }
        )

        offlineSceneManager = OfflineSceneManager(
            cameraFrameManager = cameraFrameManager,
            detector = offlineObjectDetector,
            speechQueueManager = speechQueueManager,
            isSpeechMutedProvider = { _uiState.value.isSpeechMuted },
            onStatusChanged = { status ->
                if (cameraModeController.isObjectDetectionActive) {
                    _uiState.update { it.copy(cameraStatusMessage = status) }
                }
            },
            languageProvider = { _selectedLanguage.value }
        )

        ocrReadingManager = OcrReadingManager(
            cameraFrameManager = cameraFrameManager,
            ocrEngine = mlKitOcrEngine,
            speechQueueManager = speechQueueManager,
            isSpeechMutedProvider = { _uiState.value.isSpeechMuted },
            onStatusChanged = { status ->
                if (cameraModeController.isOcrActive) {
                    _uiState.update { it.copy(cameraStatusMessage = status) }
                }
            },
            languageProvider = { _selectedLanguage.value },
            diagnosticContext = appContext
        )

        cameraModeSessionCoordinator = CameraModeSessionCoordinator(
            modeController = cameraModeController,
            cameraFrameManager = cameraFrameManager,
            hapticController = hapticHelper,
            speechQueueManager = speechQueueManager,
            languageProvider = { _selectedLanguage.value },
            isSpeechMutedProvider = { _uiState.value.isSpeechMuted },
            onStartObjectNavigation = { offlineSceneManager.startNavigation(viewModelScope) },
            onStopObjectNavigation = { offlineSceneManager.stopNavigation() },
            onStartOcrReading = { ocrReadingManager.startReading(viewModelScope) },
            onStopOcrReading = { ocrReadingManager.stopReading() },
            onRequestManualOcrScan = { ocrReadingManager.requestManualScan() },
            onModeTransitioned = { newMode, keepCameraSessionActive, statusMessage, subtitleMessage ->
                _uiState.update {
                    it.copy(
                        interactionMode = newMode,
                        currentScreen = if (keepCameraSessionActive) AppScreen.CAMERA_ASSISTANCE else AppScreen.HOME,
                        isCameraActive = keepCameraSessionActive,
                        assistantStatus = if (newMode == AppInteractionMode.MAIN_MENU) "Ready" else it.assistantStatus,
                        cameraStatusMessage = if (keepCameraSessionActive) statusMessage else "Offline AI Ready",
                        liveSubtitle = subtitleMessage
                    )
                }
            }
        )
    }

    private fun updateLocationCache(placeName: String?, lat: Double?, lon: Double?) {
        if (lat != null && lon != null) {
            lastKnownPlaceName = placeName
            lastKnownLatitude = lat
            lastKnownLongitude = lon
            val now = System.currentTimeMillis()
            lastKnownLocationTimestamp = now
            offlineStore.saveLocation(
                StoredLocation(lat, lon, placeName, accuracy = 0f, timestampMs = now)
            )
        }
    }

    /**
     * Called by MainActivity to register audio permission request action.
     */
    fun registerPermissionLauncher(
        hasPermission: Boolean,
        requestAction: () -> Unit
    ) {
        this.hasAudioPermission = hasPermission
        this.requestAudioPermissionAction = requestAction
    }

    /**
     * Handles audio permission request results.
     */
    fun onPermissionResult(isGranted: Boolean) {
        this.hasAudioPermission = isGranted
        if (isGranted) {
            if (autoStartListeningPending) {
                autoStartListeningPending = false
                startListeningInternal()
            }
        } else {
            autoStartListeningPending = false
            val explanation = "Microphone permission was denied. Voice commands require audio permission. You can tap the microphone button to try again."
            _uiState.update {
                it.copy(
                    assistantResponse = explanation,
                    liveSubtitle = explanation,
                    errorMessage = "Microphone permission required."
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(explanation)
        }
    }

    /**
     * Called by MainActivity to register camera permission request action.
     */
    fun registerCameraPermissionLauncher(
        hasPermission: Boolean,
        requestAction: () -> Unit
    ) {
        this.hasCameraPermission = hasPermission
        this.requestCameraPermissionAction = requestAction
        _uiState.update { it.copy(hasCameraPermission = hasPermission) }
    }

    /**
     * Handles camera permission request results.
     */
    fun onCameraPermissionResult(isGranted: Boolean) {
        this.hasCameraPermission = isGranted
        _uiState.update { it.copy(hasCameraPermission = isGranted) }

        if (isGranted) {
            if (autoStartCameraPending) {
                autoStartCameraPending = false
                launchCameraGuidance()
            } else {
                _uiState.update {
                    it.copy(
                        cameraStatusMessage = "Camera permission granted. Tap Start Camera to begin."
                    )
                }
            }
        } else {
            autoStartCameraPending = false
            val explanation = "Camera permission was denied. Camera assistance requires camera access to view your surroundings."
            _uiState.update {
                it.copy(
                    isCameraActive = false,
                    cameraStatusMessage = explanation,
                    liveSubtitle = explanation
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(
                "Camera permission was denied. Camera assistance requires camera access to view your surroundings. Please grant camera permission in device settings or tap Start Camera to try again."
            )
        }
    }

    /**
     * Called by MainActivity to register location permission request action.
     */
    fun registerLocationPermissionLauncher(
        hasPermission: Boolean,
        requestAction: () -> Unit
    ) {
        this.hasLocationPermission = hasPermission
        this.requestLocationPermissionAction = requestAction
    }

    /**
     * Handles location permission request results.
     */
    fun onLocationPermissionResult(isGranted: Boolean) {
        this.hasLocationPermission = isGranted
        if (isGranted) {
            if (pendingSaveHomeQuery) {
                pendingSaveHomeQuery = false
                saveCurrentLocationAsHome()
            } else if (pendingLocationQuery) {
                pendingLocationQuery = false
                requestCurrentLocation()
            }
        } else {
            pendingLocationQuery = false
            pendingSaveHomeQuery = false
            val explanation = "Location permission was denied. You can grant location permission in device settings if you want Nav AI to tell you your location."
            _uiState.update {
                it.copy(
                    assistantResponse = explanation,
                    liveSubtitle = explanation
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(explanation)
        }
    }

    /**
     * Automated startup sequence.
     */
    private fun runStartupSequence() {
        val lang = _selectedLanguage.value
        val welcomeSpeech = NarrationLocalizer.welcomeSpeech(lang)
        val welcomeDisplay = if (lang == AppLanguage.ODIA) {
            NarrationLocalizer.WELCOME_DISPLAY_ODIA
        } else {
            "Welcome to NavAI!\n\n• Double-tap for camera navigation\n• Triple-tap anywhere to ask a question\n• Press and hold anywhere for location, distance, and time"
        }

        _uiState.update {
            it.copy(
                assistantStatus = if (lang == AppLanguage.ODIA) "ସ୍ୱାଗତ କରୁଛି..." else "Welcoming...",
                assistantResponse = welcomeDisplay,
                liveSubtitle = welcomeSpeech,
                errorMessage = null
            )
        }

        ttsManager.speak(welcomeSpeech) { success ->
            if (success) {
                if (!hasAudioPermission) {
                    requestAudioPermissionAction?.invoke()
                }
            }
        }
    }

    /**
     * Activates voice input:
     * Triggered by triple-tap gesture.
     * Pauses offline vision frame submissions, clears pending scene descriptions,
     * stops scene narration, announces "I'm listening.", and begins speech recognition.
     * Ignored if protected speech announcement is currently playing.
     */
    fun activateVoiceInput() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }

        // Pause active vision or OCR processing during voice input
        pauseActiveCameraModeForVoiceInput()

        ttsManager.stop()
        if (_uiState.value.isListening) {
            speechManager.stopListening()
        }

        hapticHelper.vibrateListeningStart()

        val lang = _selectedLanguage.value
        val prompt = NarrationLocalizer.listeningPrompt(lang)
        _uiState.update {
            it.copy(
                assistantStatus = if (lang == AppLanguage.ODIA) "ଶୁଣୁଛି..." else "Listening...",
                liveSubtitle = prompt,
                recognizedText = "",
                errorMessage = null
            )
        }

        ttsManager.speak(prompt) { success ->
            if (success) {
                if (hasAudioPermission) {
                    startListeningInternal()
                } else {
                    autoStartListeningPending = true
                    requestAudioPermissionAction?.invoke()
                }
            }
        }
    }

    /**
     * Toggles microphone listening state from UI button.
     */
    fun toggleListening() {
        if (_uiState.value.isListening) {
            speechManager.stopListening()
            _uiState.update { it.copy(assistantStatus = "Ready") }
            resumeActiveCameraModeAfterVoiceInput()
        } else {
            activateVoiceInput()
        }
    }

    private fun startListeningInternal() {
        hapticHelper.vibrateListeningStart()
        _uiState.update {
            it.copy(
                isListening = true,
                assistantStatus = "Listening...",
                errorMessage = null
            )
        }
        speechManager.startListening()
    }

    private fun handleSpeechCandidates(candidates: List<String>) {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }

        val (matchedText, result) = commandHandler.handleCommandCandidates(candidates)
        val normalizedText = OdiaCommandRecognizer.normalize(matchedText)
        val matchedOdiaCmd = OdiaCommandRecognizer.recognize(matchedText)
        try {
            val isDebuggable = (appContext.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0
            if (SpeechRecognizerManager.DIAGNOSTIC_LOGS_ENABLED && isDebuggable) {
                Log.d(
                    "NavAiVoiceDiag",
                    "lang=${_selectedLanguage.value.localeTag}, candidates=$candidates, " +
                        "chosen='$matchedText', normalized='$normalizedText', " +
                        "odiaCmd=$matchedOdiaCmd, commandType=${result.commandType}"
                )
            }
        } catch (_: Throwable) {}

        _uiState.update {
            it.copy(
                recognizedText = matchedText,
                assistantStatus = "Processing command..."
            )
        }

        when (result.commandType) {
            CommandType.CHANGE_LANGUAGE -> {
                val newLang = toggleLanguage()
                val confirmation = NarrationLocalizer.languageChangedConfirmation(newLang)
                _uiState.update {
                    it.copy(
                        assistantResponse = confirmation,
                        assistantStatus = "Ready",
                        liveSubtitle = confirmation
                    )
                }
                ttsManager.speak(confirmation) {
                    resumeActiveCameraModeAfterVoiceInput()
                }
            }
            CommandType.WEATHER_RAIN -> {
                val isUmbrella = matchedText.lowercase().contains("umbrella")
                requestWeather(WeatherIntent.RAIN_OR_UMBRELLA, isUmbrellaQuestion = isUmbrella)
            }
            CommandType.SET_HOME_LOCATION -> {
                val lang = _selectedLanguage.value
                if (homeLocationStore.hasHomeLocation()) {
                    pendingHomeAction = PendingHomeAction.REPLACE_HOME
                    val prompt = NarrationLocalizer.confirmReplaceHomePrompt(lang)
                    _uiState.update {
                        it.copy(
                            assistantResponse = prompt,
                            assistantStatus = "Confirm Replace Home",
                            liveSubtitle = prompt
                        )
                    }
                    ttsManager.speak(prompt) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                } else {
                    saveCurrentLocationAsHome()
                }
            }
            CommandType.TELL_DATE -> {
                val lang = _selectedLanguage.value
                val dateSpoken = systemInfoHelper.getSpokenDate(lang)
                val display = "Date: ${systemInfoHelper.getFormattedDate()}"
                _uiState.update {
                    it.copy(
                        assistantResponse = display,
                        assistantStatus = "Speaking...",
                        liveSubtitle = dateSpoken
                    )
                }
                ttsManager.speak(dateSpoken) {
                    _uiState.update { it.copy(assistantStatus = "Ready") }
                    resumeActiveCameraModeAfterVoiceInput()
                }
            }
            CommandType.OPEN_CAMERA -> {
                startCameraNavigation()
            }
            CommandType.HELP -> {
                val lang = _selectedLanguage.value
                val helpDisplay = NarrationLocalizer.helpPrompt(lang)
                val helpSpoken = NarrationLocalizer.helpSpeech(lang)
                _uiState.update {
                    it.copy(
                        assistantResponse = helpDisplay,
                        assistantStatus = "Speaking...",
                        liveSubtitle = helpSpoken
                    )
                }
                speechQueueManager.speakAssistantResponse(
                    response = helpSpoken,
                    isMuted = _uiState.value.isSpeechMuted,
                    priority = AlertPriority.HIGH
                ) {
                    _uiState.update { it.copy(assistantStatus = "Ready") }
                    resumeActiveCameraModeAfterVoiceInput()
                }
            }
            CommandType.CONFIRM -> {
                val lang = _selectedLanguage.value
                val action = pendingHomeAction
                pendingHomeAction = null
                when (action) {
                    PendingHomeAction.REPLACE_HOME -> {
                        saveCurrentLocationAsHome()
                    }
                    PendingHomeAction.REMOVE_HOME -> {
                        homeLocationStore.removeHomeLocation()
                        val msg = NarrationLocalizer.homeRemovedSuccess(lang)
                        _uiState.update {
                            it.copy(
                                assistantResponse = msg,
                                assistantStatus = "Ready",
                                liveSubtitle = msg
                            )
                        }
                        ttsManager.speak(msg) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    }
                    null -> {
                        val msg = NarrationLocalizer.noPendingAction(lang)
                        _uiState.update {
                            it.copy(
                                assistantResponse = msg,
                                assistantStatus = "Ready",
                                liveSubtitle = msg
                            )
                        }
                        ttsManager.speak(msg) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    }
                }
            }
            CommandType.CANCEL -> {
                val lang = _selectedLanguage.value
                if (pendingHomeAction != null) {
                    pendingHomeAction = null
                    val msg = if (lang == AppLanguage.ODIA) {
                        "କାର୍ଯ୍ୟ ବାତିଲ୍ କରାଗଲା। ଆପଣଙ୍କ ଘରର ସ୍ଥାନ ବଦଳି ନାହିଁ।"
                    } else {
                        "Action cancelled. Your saved home location was not changed."
                    }
                    _uiState.update {
                        it.copy(
                            assistantResponse = msg,
                            assistantStatus = "Ready",
                            liveSubtitle = msg
                        )
                    }
                    ttsManager.speak(msg) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                } else {
                    val msg = NarrationLocalizer.actionCancelled(lang)
                    _uiState.update {
                        it.copy(
                            assistantResponse = msg,
                            assistantStatus = "Ready",
                            liveSubtitle = msg
                        )
                    }
                    ttsManager.speak(msg) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
            }
            CommandType.UNKNOWN -> {
                val lang = _selectedLanguage.value
                val spoken = if (lang == AppLanguage.ODIA) {
                    "ମୁଁ ଏହି କମାଣ୍ଡଟି ବୁଝିପାରିଲି ନାହିଁ। ଉପଲବ୍ଧ କମାଣ୍ଡ ଜାଣିବା ପାଇଁ Help କୁହନ୍ତୁ।"
                } else {
                    result.spokenResponse
                }
                val display = if (lang == AppLanguage.ODIA) {
                    "ଅଜଣା କମାଣ୍ଡ: \"$matchedText\"\nଉପଲବ୍ଧ କମାଣ୍ଡ ପାଇଁ 'Help' କୁହନ୍ତୁ।"
                } else {
                    result.displayResponse
                }
                _uiState.update {
                    it.copy(
                        assistantResponse = display,
                        assistantStatus = "Speaking...",
                        liveSubtitle = spoken
                    )
                }
                ttsManager.speak(spoken) {
                    _uiState.update { it.copy(assistantStatus = "Ready") }
                    resumeActiveCameraModeAfterVoiceInput()
                }
            }
        }
    }

    private fun handleSpeechError(errorMessage: String) {
        hapticHelper.vibrateError()
        _uiState.update {
            it.copy(
                assistantStatus = "Ready",
                errorMessage = errorMessage,
                assistantResponse = errorMessage,
                liveSubtitle = errorMessage
            )
        }
        ttsManager.speak(errorMessage) {
            resumeActiveCameraModeAfterVoiceInput()
        }
    }

    /**
     * Executes local current-location query using free Android location services.
     */
    fun requestCurrentLocation() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        val lang = _selectedLanguage.value
        if (!locationProvider.hasLocationPermission()) {
            pendingLocationQuery = true
            val prompt = NarrationLocalizer.locationPermissionRequired(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Permission needed",
                    assistantResponse = prompt,
                    liveSubtitle = prompt
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(prompt) {
                requestLocationPermissionAction?.invoke()
            }
            return
        }

        if (!locationProvider.isLocationEnabled()) {
            val msg = NarrationLocalizer.locationDisabled(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Location disabled",
                    assistantResponse = msg,
                    liveSubtitle = msg
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(msg)
            return
        }

        hapticHelper.vibrateListeningStart()
        val queryingMessage = NarrationLocalizer.checkingLocation(lang)
        _uiState.update {
            it.copy(
                assistantStatus = "Checking location...",
                assistantResponse = queryingMessage,
                liveSubtitle = queryingMessage
            )
        }

        viewModelScope.launch {
            when (val queryResult = locationProvider.queryCurrentLocation()) {
                is LocationQueryResult.Success -> {
                    updateLocationCache(queryResult.placeName, queryResult.latitude, queryResult.longitude)
                    val home = homeLocationStore.getHomeLocation()
                    val lat = queryResult.latitude
                    val lon = queryResult.longitude
                    val spokenText: String
                    val displayText: String

                    if (home != null && lat != null && lon != null) {
                        val dist = LocationFormatter.calculateDistanceMetres(lat, lon, home.latitude, home.longitude)
                        offlineStore.saveDistance(StoredDistance(dist, lat, lon, System.currentTimeMillis()))
                        spokenText = NarrationLocalizer.formatLocationWithDistance(queryResult.placeName, dist, lang)
                        displayText = "${queryResult.displaySummary}\nHome Distance: ${NarrationLocalizer.formatApproximateDistance(dist, lang)}"
                    } else {
                        spokenText = NarrationLocalizer.formatLocationOnly(queryResult.placeName, lang)
                        displayText = queryResult.displaySummary
                    }

                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = displayText,
                            liveSubtitle = spokenText
                        )
                    }
                    ttsManager.speak(spokenText) {
                        _uiState.update { it.copy(assistantStatus = "Ready") }
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                is LocationQueryResult.PermissionRequired -> {
                    pendingLocationQuery = true
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Permission needed",
                            assistantResponse = queryResult.explanation,
                            liveSubtitle = queryResult.explanation
                        )
                    }
                    ttsManager.speak(queryResult.explanation) {
                        requestLocationPermissionAction?.invoke()
                    }
                }
                is LocationQueryResult.ServicesDisabled -> {
                    hapticHelper.vibrateError()
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = queryResult.message,
                            liveSubtitle = queryResult.message
                        )
                    }
                    ttsManager.speak(queryResult.message) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                is LocationQueryResult.Error -> {
                    val stored = offlineStore.getLocation()
                    if (stored != null) {
                        val home = homeLocationStore.getHomeLocation()
                        val dist = if (home != null) {
                            val d = LocationFormatter.calculateDistanceMetres(stored.latitude, stored.longitude, home.latitude, home.longitude)
                            offlineStore.saveDistance(StoredDistance(d, stored.latitude, stored.longitude, System.currentTimeMillis()))
                            d
                        } else offlineStore.getDistance()?.distanceMetres
                        val spokenText = NarrationLocalizer.formatLocationWithDistance(stored.placeName, dist, lang)
                        val displayText = "Location: ${stored.placeName ?: "Stored location"}" +
                                if (dist != null) "\nHome Distance: ${NarrationLocalizer.formatApproximateDistance(dist, lang)}" else ""
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = displayText,
                                liveSubtitle = spokenText
                            )
                        }
                        ttsManager.speak(spokenText) {
                            _uiState.update { it.copy(assistantStatus = "Ready") }
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    } else {
                        hapticHelper.vibrateError()
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = queryResult.message,
                                liveSubtitle = queryResult.message
                            )
                        }
                        ttsManager.speak(queryResult.message) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    }
                }
            }
        }
    }

    /**
     * Executes query to calculate straight-line distance to saved home location.
     */
    fun requestDistanceFromHome() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        val lang = _selectedLanguage.value
        val home = homeLocationStore.getHomeLocation()
        if (home == null) {
            val prompt = NarrationLocalizer.noHomeSavedPrompt(lang)
            _uiState.update {
                it.copy(
                    assistantResponse = prompt,
                    assistantStatus = "Ready",
                    liveSubtitle = prompt
                )
            }
            ttsManager.speak(prompt) {
                resumeActiveCameraModeAfterVoiceInput()
            }
            return
        }

        if (!locationProvider.hasLocationPermission()) {
            pendingLocationQuery = true
            val prompt = NarrationLocalizer.locationPermissionRequired(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Permission needed",
                    assistantResponse = prompt,
                    liveSubtitle = prompt
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(prompt) {
                requestLocationPermissionAction?.invoke()
            }
            return
        }

        if (!locationProvider.isLocationEnabled()) {
            fallbackToStoredDistance(home, null)
            return
        }

        hapticHelper.vibrateListeningStart()
        val queryingMessage = NarrationLocalizer.checkingDistance(lang)
        _uiState.update {
            it.copy(
                assistantStatus = "Checking distance...",
                assistantResponse = queryingMessage,
                liveSubtitle = queryingMessage
            )
        }

        viewModelScope.launch {
            when (val queryResult = locationProvider.queryCurrentLocation()) {
                is LocationQueryResult.Success -> {
                    updateLocationCache(queryResult.placeName, queryResult.latitude, queryResult.longitude)
                    val lat = queryResult.latitude
                    val lon = queryResult.longitude
                    if (lat != null && lon != null) {
                        val distanceMetres = LocationFormatter.calculateDistanceMetres(
                            lat, lon, home.latitude, home.longitude
                        )
                        offlineStore.saveDistance(StoredDistance(distanceMetres, lat, lon, System.currentTimeMillis()))
                        val spoken = NarrationLocalizer.formatDistanceFromHomeSentence(distanceMetres, lang)
                        val display = "Distance to Home: ${NarrationLocalizer.formatApproximateDistance(distanceMetres, lang)}"
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = display,
                                liveSubtitle = spoken
                            )
                        }
                        ttsManager.speak(spoken) {
                            _uiState.update { it.copy(assistantStatus = "Ready") }
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    } else {
                        fallbackToStoredDistance(home, queryResult.placeName)
                    }
                }
                is LocationQueryResult.PermissionRequired -> {
                    pendingLocationQuery = true
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Permission needed",
                            assistantResponse = queryResult.explanation,
                            liveSubtitle = queryResult.explanation
                        )
                    }
                    ttsManager.speak(queryResult.explanation) {
                        requestLocationPermissionAction?.invoke()
                    }
                }
                is LocationQueryResult.ServicesDisabled -> {
                    fallbackToStoredDistance(home, null)
                }
                is LocationQueryResult.Error -> {
                    fallbackToStoredDistance(home, null)
                }
            }
        }
    }

    private fun fallbackToStoredDistance(home: HomeLocation, currentPlaceName: String?) {
        val lang = _selectedLanguage.value
        val storedDist = offlineStore.getDistance()
        val storedLoc = offlineStore.getLocation()
        val place = currentPlaceName ?: storedLoc?.placeName
        if (storedDist != null) {
            val spoken = NarrationLocalizer.formatDistanceFromHomeSentence(storedDist.distanceMetres, lang)
            val display = "Distance to Home: ${NarrationLocalizer.formatApproximateDistance(storedDist.distanceMetres, lang)}"
            _uiState.update {
                it.copy(
                    assistantStatus = "Ready",
                    assistantResponse = display,
                    liveSubtitle = spoken
                )
            }
            ttsManager.speak(spoken) {
                _uiState.update { it.copy(assistantStatus = "Ready") }
                resumeActiveCameraModeAfterVoiceInput()
            }
        } else if (storedLoc != null) {
            val dist = LocationFormatter.calculateDistanceMetres(storedLoc.latitude, storedLoc.longitude, home.latitude, home.longitude)
            offlineStore.saveDistance(StoredDistance(dist, storedLoc.latitude, storedLoc.longitude, System.currentTimeMillis()))
            val spoken = NarrationLocalizer.formatDistanceFromHomeSentence(dist, lang)
            val display = "Distance to Home: ${NarrationLocalizer.formatApproximateDistance(dist, lang)}"
            _uiState.update {
                it.copy(
                    assistantStatus = "Ready",
                    assistantResponse = display,
                    liveSubtitle = spoken
                )
            }
            ttsManager.speak(spoken) {
                _uiState.update { it.copy(assistantStatus = "Ready") }
                resumeActiveCameraModeAfterVoiceInput()
            }
        } else {
            val err = if (lang == AppLanguage.ODIA) "ଦୂରତା ଗଣନା ପାଇଁ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଜଣାପଡ଼ିଲା ନାହିଁ।" else "Unable to determine current coordinates for distance calculation."
            _uiState.update {
                it.copy(
                    assistantStatus = "Ready",
                    assistantResponse = err,
                    liveSubtitle = err
                )
            }
            ttsManager.speak(err) {
                resumeActiveCameraModeAfterVoiceInput()
            }
        }
    }

    /**
     * Determines current device coordinates, validates accuracy, and securely saves them as home location.
     */
    fun saveCurrentLocationAsHome() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        val lang = _selectedLanguage.value
        if (!locationProvider.hasLocationPermission()) {
            pendingSaveHomeQuery = true
            val prompt = NarrationLocalizer.locationPermissionRequired(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Permission needed",
                    assistantResponse = prompt,
                    liveSubtitle = prompt
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(prompt) {
                requestLocationPermissionAction?.invoke()
            }
            return
        }

        if (!locationProvider.isLocationEnabled()) {
            val msg = NarrationLocalizer.locationDisabled(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Location disabled",
                    assistantResponse = msg,
                    liveSubtitle = msg
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(msg) {
                resumeActiveCameraModeAfterVoiceInput()
            }
            return
        }

        hapticHelper.vibrateListeningStart()
        val queryingMessage = if (lang == AppLanguage.ODIA) "ଘର ସେଭ୍ କରିବା ପାଇଁ ସ୍ଥାନ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Determining your current location to save as home..."
        _uiState.update {
            it.copy(
                assistantStatus = "Determining home...",
                assistantResponse = queryingMessage,
                liveSubtitle = queryingMessage
            )
        }

        viewModelScope.launch {
            when (val queryResult = locationProvider.queryCurrentLocation()) {
                is LocationQueryResult.Success -> {
                    updateLocationCache(queryResult.placeName, queryResult.latitude, queryResult.longitude)
                    val lat = queryResult.latitude
                    val lon = queryResult.longitude
                    val accuracy = queryResult.accuracy ?: 0f

                    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0 || (lat == 0.0 && lon == 0.0)) {
                        val errMsg = if (lang == AppLanguage.ODIA) "ଘର ସେଭ୍ କରିବା ପାଇଁ ସଠିକ୍ ସ୍ଥାନ ମିଳିଲା ନାହିଁ। ଦୟାକରି ପୁଣି ଚେଷ୍ଟା କରନ୍ତୁ।" else "Unable to determine a valid location to save as home. Please try again."
                        hapticHelper.vibrateError()
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = errMsg,
                                liveSubtitle = errMsg
                            )
                        }
                        ttsManager.speak(errMsg) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                        return@launch
                    }

                    // Check accuracy: reject poor accuracy (> 100 metres) or invalid (<= 0)
                    if (accuracy > 100f || accuracy <= 0f) {
                        val accInt = accuracy.toInt()
                        val errMsg = if (accuracy > 100f) {
                            if (lang == AppLanguage.ODIA) {
                                "ସ୍ଥାନର ସଠିକତା ବହୁତ କମ୍ ଅଛି (ପ୍ରାୟ ${NarrationLocalizer.toOdiaDigits(accInt)} ମିଟର)। ଦୟାକରି ବାହାରକୁ ଯାଆନ୍ତୁ ଏବଂ ପୁଣି ଚେଷ୍ଟା କରନ୍ତୁ।"
                            } else {
                                "Your current location accuracy is too low (approximately $accInt metres). Please move outdoors or wait for a clearer GPS signal and try again."
                            }
                        } else {
                            if (lang == AppLanguage.ODIA) "ସ୍ଥାନର ସଠିକତା ଯାଞ୍ଚ ହୋଇପାରିଲା ନାହିଁ। ଦୟାକରି ପୁଣି ଚେଷ୍ଟା କରନ୍ତୁ।" else "Location accuracy could not be verified. Please try again."
                        }
                        hapticHelper.vibrateError()
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = errMsg,
                                liveSubtitle = errMsg
                            )
                        }
                        ttsManager.speak(errMsg) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                        return@launch
                    }

                    val home = HomeLocation(
                        latitude = lat,
                        longitude = lon,
                        placeName = queryResult.placeName,
                        accuracy = accuracy,
                        timestampMs = System.currentTimeMillis()
                    )

                    val saved = homeLocationStore.saveHomeLocation(home)
                    if (saved) {
                        val successSpeech = NarrationLocalizer.homeSavedSuccess(lang)
                        val displaySummary = "Home Location Saved:\n${queryResult.placeName ?: "Coordinates: %.4f, %.4f".format(lat, lon)}"
                        hapticHelper.vibrateListeningStart()
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = displaySummary,
                                liveSubtitle = successSpeech
                            )
                        }
                        ttsManager.speak(successSpeech) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    } else {
                        val err = if (lang == AppLanguage.ODIA) "ଘରର ସ୍ଥାନ ସେଭ୍ କରିବାରେ ବିଫଳ ହେଲା।" else "Failed to save your home location to local storage."
                        hapticHelper.vibrateError()
                        _uiState.update {
                            it.copy(
                                assistantStatus = "Ready",
                                assistantResponse = err,
                                liveSubtitle = err
                            )
                        }
                        ttsManager.speak(err) {
                            resumeActiveCameraModeAfterVoiceInput()
                        }
                    }
                }
                is LocationQueryResult.PermissionRequired -> {
                    pendingSaveHomeQuery = true
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Permission needed",
                            assistantResponse = queryResult.explanation,
                            liveSubtitle = queryResult.explanation
                        )
                    }
                    ttsManager.speak(queryResult.explanation) {
                        requestLocationPermissionAction?.invoke()
                    }
                }
                is LocationQueryResult.ServicesDisabled -> {
                    hapticHelper.vibrateError()
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = queryResult.message,
                            liveSubtitle = queryResult.message
                        )
                    }
                    ttsManager.speak(queryResult.message) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                is LocationQueryResult.Error -> {
                    hapticHelper.vibrateError()
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = queryResult.message,
                            liveSubtitle = queryResult.message
                        )
                    }
                    ttsManager.speak(queryResult.message) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
            }
        }
    }

    private fun handleWhatIsHomeLocation() {
        val lang = _selectedLanguage.value
        val home = homeLocationStore.getHomeLocation()
        if (home == null) {
            val prompt = NarrationLocalizer.noHomeSavedPrompt(lang)
            _uiState.update {
                it.copy(
                    assistantResponse = prompt,
                    assistantStatus = "Ready",
                    liveSubtitle = prompt
                )
            }
            ttsManager.speak(prompt) {
                resumeActiveCameraModeAfterVoiceInput()
            }
        } else {
            val speech = NarrationLocalizer.whatIsHomeLocation(home.placeName, lang)
            val display = "Saved Home Location:\n${home.placeName ?: "Saved Coordinates"}"
            _uiState.update {
                it.copy(
                    assistantResponse = display,
                    assistantStatus = "Ready",
                    liveSubtitle = speech
                )
            }
            ttsManager.speak(speech) {
                resumeActiveCameraModeAfterVoiceInput()
            }
        }
    }

    /**
     * Triggered by long-press gesture on screen or accessible button.
     * Announces in order:
     * 1. Current time.
     * 2. Current location.
     * 3. Distance from home (if saved).
     * 4. Current weather at the user's current location (fresh if quickly available, else cached, else unavailable).
     *
     * Rules:
     * - Disabled during Camera Navigation.
     * - Protected against interruption: ignores gestures, voice commands, and speech queue replacement.
     * - Submitted through SpeechQueueManager as one logical protected announcement.
     * - Safety timeout (15s) releases lock if speech engine crashes or hangs.
     * - Battery percentage: STRICTLY EXCLUDED from long-press announcements.
     */
    fun triggerQuickInfo() {
        if (_uiState.value.currentScreen == AppScreen.CAMERA_ASSISTANCE || _uiState.value.isCameraActive) {
            return
        }
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }

        hapticHelper.vibrateQuickInfo()
        val lang = _selectedLanguage.value
        val formattedTime = systemInfoHelper.getFormattedTime()
        val home = homeLocationStore.getHomeLocation()
        val isOnline = networkMonitor.isOnlineFlow.value

        val now = System.currentTimeMillis()
        if (lastKnownPlaceName != null && (now - lastKnownLocationTimestamp < locationCacheTtlMs)) {
            val cachedLat = lastKnownLatitude
            val cachedLon = lastKnownLongitude
            val cachedPlace = lastKnownPlaceName
            val dist = if (home != null && cachedLat != null && cachedLon != null) {
                val d = LocationFormatter.calculateDistanceMetres(
                    cachedLat, cachedLon, home.latitude, home.longitude
                )
                offlineStore.saveDistance(StoredDistance(d, cachedLat, cachedLon, now))
                d
            } else offlineStore.getDistance()?.distanceMetres

            val canRespondSynchronously = (cachedLat == null || cachedLon == null ||
                weatherService.hasFreshCache(cachedLat, cachedLon, now) || !isOnline)

            if (canRespondSynchronously) {
                val weatherForecast = weatherService.getLatestAvailableWeather()
                val announcement = NarrationLocalizer.formatLongPressAnnouncement(
                    placeName = cachedPlace,
                    distanceMetres = dist,
                    hasSavedHome = home != null,
                    formattedTime = formattedTime,
                    language = lang,
                    weatherForecast = weatherForecast
                )
                val weatherDisplay = NarrationLocalizer.formatLongPressWeather(weatherForecast, lang)
                val display = "Time: $formattedTime\nLocation: $cachedPlace" +
                    (if (dist != null) "\nHome Distance: ${NarrationLocalizer.formatDistanceValue(dist, lang)}" else "") +
                    "\nWeather: $weatherDisplay"

                speakProtectedAnnouncement(announcement, display)
                return
            }

            isProtectedAnnouncementActive = true
            protectedAnnouncementSafetyJob?.cancel()
            protectedAnnouncementSafetyJob = viewModelScope.launch {
                delay(15_000)
                isProtectedAnnouncementActive = false
            }

            _uiState.update {
                it.copy(
                    assistantStatus = if (lang == AppLanguage.ODIA) "ପାଣିପାଗ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking weather...",
                    liveSubtitle = if (lang == AppLanguage.ODIA) "ପାଣିପାଗ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking weather..."
                )
            }

            viewModelScope.launch {
                try {
                    val weatherForecast = withContext(Dispatchers.IO) {
                        weatherService.getQuickWeatherForAnnouncement(
                            latitude = cachedLat,
                            longitude = cachedLon,
                            placeName = cachedPlace,
                            isOnline = isOnline
                        )
                    }
                    val freshTime = systemInfoHelper.getFormattedTime()
                    val announcement = NarrationLocalizer.formatLongPressAnnouncement(
                        placeName = cachedPlace,
                        distanceMetres = dist,
                        hasSavedHome = home != null,
                        formattedTime = freshTime,
                        language = lang,
                        weatherForecast = weatherForecast
                    )
                    val weatherDisplay = NarrationLocalizer.formatLongPressWeather(weatherForecast, lang)
                    val display = "Time: $freshTime\nLocation: $cachedPlace" +
                        (if (dist != null) "\nHome Distance: ${NarrationLocalizer.formatDistanceValue(dist, lang)}" else "") +
                        "\nWeather: $weatherDisplay"

                    speakProtectedAnnouncement(announcement, display)
                } catch (_: Exception) {
                    protectedAnnouncementSafetyJob?.cancel()
                    isProtectedAnnouncementActive = false
                    _uiState.update { it.copy(assistantStatus = "Ready") }
                }
            }
            return
        }

        if (!locationProvider.hasLocationPermission() || !locationProvider.isLocationEnabled()) {
            val storedLoc = offlineStore.getLocation()
            val storedDist = offlineStore.getDistance()
            val dist = if (home != null && storedLoc != null) {
                LocationFormatter.calculateDistanceMetres(storedLoc.latitude, storedLoc.longitude, home.latitude, home.longitude)
            } else storedDist?.distanceMetres

            val weatherForecast = weatherService.getLatestAvailableWeather()
            val announcement = NarrationLocalizer.formatLongPressAnnouncement(
                placeName = storedLoc?.placeName,
                distanceMetres = dist,
                hasSavedHome = home != null,
                formattedTime = formattedTime,
                language = lang,
                weatherForecast = weatherForecast
            )
            val weatherDisplay = NarrationLocalizer.formatLongPressWeather(weatherForecast, lang)
            val display = "Time: $formattedTime\nLocation: ${storedLoc?.placeName ?: "Unavailable"}" +
                (if (dist != null) "\nHome Distance: ${NarrationLocalizer.formatDistanceValue(dist, lang)}" else "") +
                "\nWeather: $weatherDisplay"
            speakProtectedAnnouncement(announcement, display)
            return
        }

        isProtectedAnnouncementActive = true
        protectedAnnouncementSafetyJob?.cancel()
        protectedAnnouncementSafetyJob = viewModelScope.launch {
            delay(15_000)
            isProtectedAnnouncementActive = false
        }

        _uiState.update {
            it.copy(
                assistantStatus = if (lang == AppLanguage.ODIA) "ସ୍ଥାନ ଏବଂ ସମୟ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking location & time...",
                liveSubtitle = if (lang == AppLanguage.ODIA) "ସ୍ଥାନ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking location..."
            )
        }

        viewModelScope.launch {
            try {
                val queryResult = locationProvider.queryCurrentLocation()
                val freshTime = systemInfoHelper.getFormattedTime()
                val freshHome = homeLocationStore.getHomeLocation()

                val resolvedLat: Double?
                val resolvedLon: Double?
                val placeName: String?
                val distanceMetres: Float?

                when (queryResult) {
                    is LocationQueryResult.Success -> {
                        updateLocationCache(queryResult.placeName, queryResult.latitude, queryResult.longitude)
                        resolvedLat = queryResult.latitude
                        resolvedLon = queryResult.longitude
                        placeName = queryResult.placeName
                        distanceMetres = if (freshHome != null && resolvedLat != null && resolvedLon != null) {
                            val d = LocationFormatter.calculateDistanceMetres(
                                resolvedLat, resolvedLon, freshHome.latitude, freshHome.longitude
                            )
                            offlineStore.saveDistance(StoredDistance(d, resolvedLat, resolvedLon, System.currentTimeMillis()))
                            d
                        } else offlineStore.getDistance()?.distanceMetres
                    }
                    else -> {
                        val storedLoc = offlineStore.getLocation()
                        resolvedLat = storedLoc?.latitude
                        resolvedLon = storedLoc?.longitude
                        placeName = storedLoc?.placeName
                        distanceMetres = if (freshHome != null && storedLoc != null) {
                            val d = LocationFormatter.calculateDistanceMetres(
                                storedLoc.latitude, storedLoc.longitude, freshHome.latitude, freshHome.longitude
                            )
                            offlineStore.saveDistance(StoredDistance(d, storedLoc.latitude, storedLoc.longitude, System.currentTimeMillis()))
                            d
                        } else offlineStore.getDistance()?.distanceMetres
                    }
                }

                val weatherForecast = withContext(Dispatchers.IO) {
                    weatherService.getQuickWeatherForAnnouncement(
                        latitude = resolvedLat,
                        longitude = resolvedLon,
                        placeName = placeName,
                        isOnline = networkMonitor.isOnlineFlow.value
                    )
                }

                val announcement = NarrationLocalizer.formatLongPressAnnouncement(
                    placeName = placeName,
                    distanceMetres = distanceMetres,
                    hasSavedHome = freshHome != null,
                    formattedTime = freshTime,
                    language = lang,
                    weatherForecast = weatherForecast
                )

                val weatherDisplay = NarrationLocalizer.formatLongPressWeather(weatherForecast, lang)
                val display = "Time: $freshTime\nLocation: ${placeName ?: "Unavailable"}" +
                    (if (distanceMetres != null) "\nHome Distance: ${NarrationLocalizer.formatDistanceValue(distanceMetres, lang)}" else "") +
                    "\nWeather: $weatherDisplay"

                speakProtectedAnnouncement(announcement, display)
            } catch (_: Exception) {
                protectedAnnouncementSafetyJob?.cancel()
                isProtectedAnnouncementActive = false
                _uiState.update { it.copy(assistantStatus = "Ready") }
            }
        }
    }

    private fun speakProtectedAnnouncement(announcement: String, display: String) {
        isProtectedAnnouncementActive = true
        protectedAnnouncementSafetyJob?.cancel()
        protectedAnnouncementSafetyJob = viewModelScope.launch {
            delay(15_000)
            isProtectedAnnouncementActive = false
        }

        _uiState.update {
            it.copy(
                assistantResponse = display,
                assistantStatus = "Speaking...",
                liveSubtitle = announcement
            )
        }

        speechQueueManager.speakProtectedAnnouncement(
            announcement = announcement,
            isMuted = _uiState.value.isSpeechMuted
        ) {
            protectedAnnouncementSafetyJob?.cancel()
            isProtectedAnnouncementActive = false
            _uiState.update { it.copy(assistantStatus = "Ready") }
        }
    }

    /**
     * Queries weather forecast for current location using Open-Meteo API.
     */
    fun requestWeather(intent: WeatherIntent, isUmbrellaQuestion: Boolean = false) {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        val lang = _selectedLanguage.value
        if (!locationProvider.hasLocationPermission()) {
            val prompt = NarrationLocalizer.locationPermissionRequired(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Permission needed",
                    assistantResponse = prompt,
                    liveSubtitle = prompt
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(prompt) {
                requestLocationPermissionAction?.invoke()
            }
            return
        }

        if (!locationProvider.isLocationEnabled()) {
            val msg = NarrationLocalizer.locationDisabled(lang)
            _uiState.update {
                it.copy(
                    assistantStatus = "Location disabled",
                    assistantResponse = msg,
                    liveSubtitle = msg
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(msg) {
                resumeActiveCameraModeAfterVoiceInput()
            }
            return
        }

        val promptMessage = when (intent) {
            WeatherIntent.TOMORROW -> if (lang == AppLanguage.ODIA) "ଆସନ୍ତାକାଲିର ପାଣିପାଗ ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking tomorrow's weather forecast..."
            WeatherIntent.RAIN_OR_UMBRELLA -> if (lang == AppLanguage.ODIA) "ବର୍ଷା ସମ୍ଭାବନା ଯାଞ୍ଚ କରାଯାଉଛି..." else "Checking rain forecast..."
            WeatherIntent.GENERAL -> NarrationLocalizer.checkingWeather(lang)
        }

        _uiState.update {
            it.copy(
                assistantStatus = "Checking weather...",
                assistantResponse = promptMessage,
                liveSubtitle = promptMessage
            )
        }
        hapticHelper.vibrateListeningStart()

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            var (lat, lon, place) = if (lastKnownLatitude != null && lastKnownLongitude != null &&
                (now - lastKnownLocationTimestamp < locationCacheTtlMs)) {
                Triple(lastKnownLatitude!!, lastKnownLongitude!!, lastKnownPlaceName)
            } else {
                when (val locResult = locationProvider.queryCurrentLocation()) {
                    is LocationQueryResult.Success -> {
                        updateLocationCache(locResult.placeName, locResult.latitude, locResult.longitude)
                        if (locResult.latitude != null && locResult.longitude != null) {
                            Triple(locResult.latitude, locResult.longitude, locResult.placeName)
                        } else {
                            Triple(null, null, null)
                        }
                    }
                    else -> Triple(null, null, null)
                }
            }

            if (lat == null || lon == null) {
                val storedLoc = offlineStore.getLocation()
                if (storedLoc != null) {
                    lat = storedLoc.latitude
                    lon = storedLoc.longitude
                    place = storedLoc.placeName
                } else {
                    val storedW = offlineStore.getWeather()
                    if (storedW != null) {
                        lat = storedW.forecast.latitude
                        lon = storedW.forecast.longitude
                        place = storedW.placeName
                    }
                }
            }

            if (lat == null || lon == null) {
                val errMsg = if (lang == AppLanguage.ODIA) "ପାଣିପାଗ ପାଇଁ ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଜଣାପଡ଼ିଲା ନାହିଁ। ଦୟାକରି ପୁଣି ଚେଷ୍ଟା କରନ୍ତୁ।" else "I couldn't determine your current location for the weather forecast. Please try again."
                _uiState.update {
                    it.copy(
                        assistantStatus = "Ready",
                        assistantResponse = errMsg,
                        liveSubtitle = errMsg
                    )
                }
                ttsManager.speak(errMsg) {
                    resumeActiveCameraModeAfterVoiceInput()
                }
                return@launch
            }

            when (val weatherResult = weatherService.getWeather(lat, lon)) {
                is WeatherResult.Success -> {
                    if (place != null) {
                        weatherService.saveWeatherToStorage(weatherResult.forecast, place)
                    }
                    val spoken = when (intent) {
                        WeatherIntent.GENERAL -> NarrationLocalizer.synthesizeGeneralWeather(weatherResult.forecast, place, lang)
                        WeatherIntent.RAIN_OR_UMBRELLA -> NarrationLocalizer.synthesizeRainOrUmbrella(weatherResult.forecast, place, isUmbrellaQuestion, lang)
                        WeatherIntent.TOMORROW -> NarrationLocalizer.synthesizeTomorrowWeather(weatherResult.forecast, place, lang)
                    }
                    val display = spoken
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = display,
                            liveSubtitle = spoken
                        )
                    }
                    ttsManager.speak(spoken) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                is WeatherResult.NetworkError -> {
                    val errMsg = if (lang == AppLanguage.ODIA) "ପାଣିପାଗ ତଥ୍ୟ ମିଳିପାରିଲା ନାହିଁ। ଦୟାକରି ଆପଣଙ୍କ ଇଣ୍ଟରନେଟ୍ ସଂଯୋଗ ଯାଞ୍ଚ କରନ୍ତୁ।" else "I couldn't retrieve the latest weather information. Please check your internet connection."
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = errMsg,
                            liveSubtitle = errMsg
                        )
                    }
                    ttsManager.speak(errMsg) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                is WeatherResult.ApiError -> {
                    val errMsg = if (lang == AppLanguage.ODIA) "ଏହି ସମୟରେ ପାଣିପାଗ ତଥ୍ୟ ମିଳିପାରିଲା ନାହିଁ। ଦୟାକରି ପରେ ଚେଷ୍ଟା କରନ୍ତୁ।" else "I couldn't retrieve the weather forecast at this time. Please try again later."
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = errMsg,
                            liveSubtitle = errMsg
                        )
                    }
                    ttsManager.speak(errMsg) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
                WeatherResult.LocationUnavailable -> {
                    val errMsg = if (lang == AppLanguage.ODIA) "ପାଣିପାଗ ପାଇଁ ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଜଣାପଡ଼ିଲା ନାହିଁ। ଦୟାକରି ପୁଣି ଚେଷ୍ଟା କରନ୍ତୁ।" else "I couldn't determine your current location for the weather forecast. Please try again."
                    _uiState.update {
                        it.copy(
                            assistantStatus = "Ready",
                            assistantResponse = errMsg,
                            liveSubtitle = errMsg
                        )
                    }
                    ttsManager.speak(errMsg) {
                        resumeActiveCameraModeAfterVoiceInput()
                    }
                }
            }
        }
    }

    private fun pauseActiveCameraModeForVoiceInput() {
        when (cameraModeController.currentMode) {
            AppInteractionMode.CAMERA_NAVIGATION -> offlineSceneManager.pauseForVoiceInput()
            AppInteractionMode.OCR_READING -> ocrReadingManager.pauseForVoiceInput()
            AppInteractionMode.MAIN_MENU -> offlineSceneManager.pauseForVoiceInput()
        }
    }

    private fun resumeActiveCameraModeAfterVoiceInput() {
        when (cameraModeController.currentMode) {
            AppInteractionMode.CAMERA_NAVIGATION -> offlineSceneManager.resumeAfterVoiceInput()
            AppInteractionMode.OCR_READING -> ocrReadingManager.resumeAfterVoiceInput()
            AppInteractionMode.MAIN_MENU -> Unit
        }
    }

    /**
     * Silences any ongoing assistant speech immediately.
     */
    fun stopSpeaking() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        ttsManager.stop()
        pauseActiveCameraModeForVoiceInput()
        _uiState.update {
            it.copy(assistantStatus = "Ready")
        }
    }

    // =========================================================================
    // Camera Navigation, OCR Reading & Mode Cycle Methods
    // =========================================================================

    /**
     * Single-tap handler:
     * Triggers a fresh manual OCR scan only when [AppInteractionMode.OCR_READING] is active.
     */
    fun handleSingleTap() {
        cameraModeSessionCoordinator.handleSingleTap(
            isCameraSessionOpen = _uiState.value.isCameraActive,
            isProtectedAnnouncementActive = isProtectedAnnouncementActive
        )
    }

    /**
     * Central double-tap mode handler:
     * MAIN_MENU -> CAMERA_NAVIGATION
     * CAMERA_NAVIGATION -> MAIN_MENU
     * OCR_READING -> MAIN_MENU
     */
    fun handleDoubleTap() {
        cameraModeSessionCoordinator.handleDoubleTap(
            isCameraSessionOpen = _uiState.value.isCameraActive,
            isProtectedAnnouncementActive = isProtectedAnnouncementActive,
            onEnterCameraNavigationFromMenu = { startCameraNavigation() }
        )
    }

    /**
     * Central four-tap mode handler:
     * MAIN_MENU -> OCR_READING (opens camera directly in OCR mode and triggers first scan)
     * CAMERA_NAVIGATION -> OCR_READING (switches open camera session to OCR mode)
     * OCR_READING -> no-op
     */
    fun handleFourTap() {
        cameraModeSessionCoordinator.handleFourTap(
            isCameraSessionOpen = _uiState.value.isCameraActive,
            isProtectedAnnouncementActive = isProtectedAnnouncementActive,
            onEnterOcrFromMenu = { startOcrReading() }
        )
    }

    /**
     * Handles system Back while on the camera screen.
     * In OCR_READING, closes both OCR and Camera Navigation and returns to Main Menu.
     */
    fun handleCameraBack() {
        when (cameraModeController.currentMode) {
            AppInteractionMode.OCR_READING -> stopOcrAndReturnToMainMenu()
            AppInteractionMode.CAMERA_NAVIGATION -> stopCameraNavigationAndReturnHome()
            AppInteractionMode.MAIN_MENU -> {
                if (_uiState.value.currentScreen == AppScreen.CAMERA_ASSISTANCE) {
                    stopCameraNavigationAndReturnHome()
                }
            }
        }
    }

    /**
     * Starts Camera Navigation directly (e.g. from global double-tap on Home screen or voice command).
     * Opens Camera Assistance in immersive full-screen.
     */
    fun startCameraNavigation() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        if ((_uiState.value.currentScreen != AppScreen.HOME) || _uiState.value.isCameraActive) {
            return
        }

        if (_uiState.value.isListening) {
            speechManager.stopListening()
        }
        if (_uiState.value.isSpeaking) {
            ttsManager.stop()
        }

        pendingCameraLaunchMode = AppInteractionMode.CAMERA_NAVIGATION
        hapticHelper.vibrateListeningStart()
        cameraModeController.enterCameraNavigation()

        val lang = _selectedLanguage.value
        val startingMsg = if (lang == AppLanguage.ODIA) "କ୍ୟାମେରା ନେଭିଗେସନ୍ ଆରମ୍ଭ ହେଉଛି..." else "Starting camera guidance..."
        _uiState.update {
            it.copy(
                interactionMode = AppInteractionMode.CAMERA_NAVIGATION,
                currentScreen = AppScreen.CAMERA_ASSISTANCE,
                cameraStatusMessage = startingMsg,
                liveSubtitle = startingMsg
            )
        }

        if (!hasCameraPermission) {
            autoStartCameraPending = true
            requestCameraPermissionAction?.invoke()
        } else {
            autoStartCameraPending = false
            launchCameraGuidance()
        }
    }

    /**
     * Starts OCR Reading directly from Main Menu (triggered by four-tap gesture).
     * Opens Camera Assistance in immersive full-screen in OCR mode and performs immediate initial scan.
     */
    fun startOcrReading() {
        if (isProtectedAnnouncementActive || ttsManager.isProtectedSpeech()) {
            return
        }
        if ((_uiState.value.currentScreen != AppScreen.HOME) || _uiState.value.isCameraActive) {
            return
        }

        if (_uiState.value.isListening) {
            speechManager.stopListening()
        }
        if (_uiState.value.isSpeaking) {
            ttsManager.stop()
        }

        pendingCameraLaunchMode = AppInteractionMode.OCR_READING
        cameraModeController.enterOcrReading()

        val lang = _selectedLanguage.value
        val startingMsg = if (lang == AppLanguage.ODIA) "ଟେକ୍ସଟ୍ ପଢ଼ିବା ମୋଡ୍ ଆରମ୍ଭ ହେଉଛି..." else "Starting text reading mode..."
        _uiState.update {
            it.copy(
                interactionMode = AppInteractionMode.OCR_READING,
                currentScreen = AppScreen.CAMERA_ASSISTANCE,
                cameraStatusMessage = startingMsg,
                liveSubtitle = startingMsg
            )
        }

        if (!hasCameraPermission) {
            autoStartCameraPending = true
            requestCameraPermissionAction?.invoke()
        } else {
            autoStartCameraPending = false
            launchCameraGuidance()
        }
    }

    private fun launchCameraGuidance() {
        if (pendingCameraLaunchMode == AppInteractionMode.OCR_READING ||
            cameraModeController.currentMode == AppInteractionMode.OCR_READING
        ) {
            cameraModeSessionCoordinator.startOcrReadingSession()
        } else {
            cameraModeSessionCoordinator.startCameraNavigationSession()
        }
    }

    /**
     * Transitions CAMERA_NAVIGATION -> OCR_READING while keeping the CameraX session open.
     */
    fun switchToOcrReading() {
        if (_uiState.value.isListening) {
            speechManager.stopListening()
        }
        cameraModeSessionCoordinator.switchToOcrReading()
    }

    /**
     * Exits OCR_READING and closes both OCR and Camera Navigation, returning to MAIN_MENU.
     */
    fun stopOcrAndReturnToMainMenu() {
        if (_uiState.value.isListening) {
            speechManager.stopListening()
        }
        autoStartCameraPending = false
        cameraModeSessionCoordinator.stopOcrAndReturnToMainMenu()
    }

    /**
     * Toggles speech audio muting while preserving live subtitles.
     */
    fun toggleSpeechMute() {
        val isMuted = ttsManager.toggleMute()
        hapticHelper.vibrateListeningStart()
        _uiState.update {
            it.copy(isSpeechMuted = isMuted)
        }
        if (!isMuted) {
            ttsManager.speak(NarrationLocalizer.voiceUnmuted(_selectedLanguage.value))
        }
    }

    /**
     * Starts the camera preview manually when on the Camera Assistance screen.
     */
    fun startCamera() {
        if (!hasCameraPermission) {
            val msg = "Camera permission is required to start the camera. Please grant permission."
            _uiState.update {
                it.copy(
                    cameraStatusMessage = msg,
                    liveSubtitle = msg
                )
            }
            hapticHelper.vibrateError()
            ttsManager.speak(msg)
            requestCameraPermissionAction?.invoke()
            return
        }

        hapticHelper.vibrateListeningStart()
        launchCameraGuidance()
    }

    /**
     * Stops Camera Navigation (and OCR if active) and returns to the Home screen.
     */
    fun stopCameraNavigationAndReturnHome(
        spokenMessage: String? = null
    ) {
        if (_uiState.value.currentScreen != AppScreen.CAMERA_ASSISTANCE) {
            return
        }

        autoStartCameraPending = false
        cameraModeSessionCoordinator.stopCameraNavigationAndReturnHome(spokenMessage)
    }

    /**
     * Called when CameraX reports an error during initialization or binding.
     */
    fun onCameraError(errorMessage: String) {
        hapticHelper.vibrateError()
        ocrReadingManager.stopReading()
        offlineSceneManager.stopNavigation()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.IDLE)
        cameraModeController.returnToMainMenu()
        _uiState.update {
            it.copy(
                interactionMode = AppInteractionMode.MAIN_MENU,
                isCameraActive = false,
                cameraStatusMessage = errorMessage,
                liveSubtitle = errorMessage
            )
        }
        ttsManager.speak(errorMessage)
    }

    override fun onCleared() {
        super.onCleared()
        networkMonitor.stopMonitoring()
        ocrReadingManager.stopReading()
        offlineSceneManager.stopNavigation()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.IDLE)
        cameraFrameManager.clear()
        offlineObjectDetector.close()
        mlKitOcrEngine.close()
        speechManager.destroy()
        ttsManager.shutdown()
    }
}
