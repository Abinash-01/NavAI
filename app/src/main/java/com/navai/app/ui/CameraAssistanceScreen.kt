package com.navai.app.ui

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.navai.app.camera.AppInteractionMode
import com.navai.app.ui.gesture.navAiGestureDetector
import com.navai.app.ui.theme.AccessibleCyan
import com.navai.app.ui.theme.AccessibleGreen
import com.navai.app.ui.theme.AccessibleRed
import com.navai.app.ui.theme.AccessibleYellow
import com.navai.app.ui.theme.DarkSurfaceVariant
import com.navai.app.ui.theme.HighContrastBorder
import com.navai.app.ui.theme.HighContrastTextPrimary
import com.navai.app.ui.theme.HighContrastTextSecondary
import java.util.concurrent.Executors

/**
 * Dedicated, Immersive Full-Screen Camera Navigation Interface for NavAI.
 * Features:
 * - Edge-to-edge rear camera preview.
 * - Continuous environmental scene understanding powered by offline AI object detection.
 * - Double-tap anywhere to stop navigation and return Home.
 * - Triple-tap anywhere to activate voice input without stopping the camera.
 * - Press and hold anywhere to hear current location, distance from home, and time.
 * - Live accessibility speech subtitle panel with solid black background and large white text.
 * - Minimal controls: Stop Navigation button, vision status indicator, and audio mute toggle.
 * - Full TalkBack compatibility.
 */
@Composable
fun CameraAssistanceScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()

    // Intercept system back gestures cleanly based on active mode (OCR_READING or CAMERA_NAVIGATION)
    BackHandler {
        viewModel.handleCameraBack()
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Detect if TalkBack or another touch exploration service is enabled
    val accessibilityManager = remember {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    val isTouchExplorationEnabled = (accessibilityManager?.isEnabled == true) &&
            accessibilityManager.isTouchExplorationEnabled

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Dedicated executor for background camera frame processing
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    // Retrieve ProcessCameraProvider instance
    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
            } catch (e: Exception) {
                viewModel.onCameraError("Unable to access camera service: ${e.localizedMessage ?: "Unknown error"}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Lifecycle-aware camera binding with Preview and ImageAnalysis
    DisposableEffect(lifecycleOwner, cameraProvider, uiState.isCameraActive) {
        val provider = cameraProvider
        if (provider != null && uiState.isCameraActive) {
            try {
                provider.unbindAll()

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analysis ->
                        analysis.setAnalyzer(cameraExecutor, viewModel.cameraFrameManager)
                    }

                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                if (provider.hasCamera(cameraSelector)) {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        cameraSelector,
                        preview,
                        imageAnalysis
                    )
                } else {
                    viewModel.onCameraError("Rear camera is unavailable on this device.")
                }
            } catch (e: Exception) {
                viewModel.onCameraError("Failed to start camera: ${e.localizedMessage ?: "Unknown error"}")
            }
        } else if (provider != null) {
            provider.unbindAll()
        }

        onDispose {
            provider?.unbindAll()
        }
    }

    val activity = context as? Activity
    // Keep screen awake while Camera Navigation is active; cleared upon dispose
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val isOcrMode = uiState.interactionMode == AppInteractionMode.OCR_READING

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .navAiGestureDetector(
                isTouchExplorationEnabled = isTouchExplorationEnabled,
                onSingleTap = {
                    viewModel.handleSingleTap()
                },
                onDoubleTap = {
                    viewModel.handleDoubleTap()
                },
                onTripleTap = {
                    viewModel.activateVoiceInput()
                },
                onFourTap = {
                    viewModel.handleFourTap()
                },
                onLongPress = {
                    // Disabled during active Camera Navigation / OCR Reading
                }
            )
            .semantics {
                contentDescription = if (isOcrMode) {
                    "Full Screen Text Reading Mode. Rear camera view active. Single-tap to scan text, double-tap to exit text reading and return to Main Menu, or triple-tap for voice commands."
                } else {
                    "Full Screen Camera Navigation. Rear camera view active. Double-tap to exit camera navigation and return to Main Menu, tap four times to switch to Text Reading Mode, or triple-tap for voice commands."
                }
                customActions = buildList {
                    if (isOcrMode) {
                        add(
                            CustomAccessibilityAction(label = "Scan text now") {
                                viewModel.handleSingleTap()
                                true
                            }
                        )
                    } else {
                        add(
                            CustomAccessibilityAction(label = "Switch to Text Reading Mode") {
                                viewModel.handleFourTap()
                                true
                            }
                        )
                    }
                    add(
                        CustomAccessibilityAction(
                            label = if (isOcrMode) {
                                "Exit text reading and return to Main Menu"
                            } else {
                                "Exit camera navigation and return to Main Menu"
                            }
                        ) {
                            viewModel.handleDoubleTap()
                            true
                        }
                    )
                    add(
                        CustomAccessibilityAction(label = "Stop camera and return to Home") {
                            viewModel.handleCameraBack()
                            true
                        }
                    )
                    add(
                        CustomAccessibilityAction(label = "Voice input") {
                            viewModel.activateVoiceInput()
                            true
                        }
                    )
                }
            }
    ) {
        // LAYER 1: Full-Screen Live Camera Preview
        if (uiState.isCameraActive) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Inactive / Permission required fallback overlay
            CameraFallbackView(
                hasPermission = uiState.hasCameraPermission,
                onStartCamera = { viewModel.startCamera() },
                onBack = { viewModel.stopCameraNavigationAndReturnHome() }
            )
        }

        // LAYER 2: Minimal Overlaid Controls and Live Subtitles
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // TOP BAR: Status indicator & Speech mute control
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraActiveBadge(
                    isCameraActive = uiState.isCameraActive,
                    statusText = uiState.cameraStatusMessage
                )

                SpeechMuteButton(
                    isMuted = uiState.isSpeechMuted,
                    onToggleMute = { viewModel.toggleSpeechMute() }
                )
            }

            // BOTTOM BAR: Live Speech Subtitle Panel & Stop Navigation Button
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LiveSubtitlePanel(
                    subtitleText = uiState.liveSubtitle
                )

                StopNavigationButton(
                    isOcrMode = isOcrMode,
                    onStop = { viewModel.handleCameraBack() }
                )
            }
        }
    }
}

/**
 * Concise detection status indicator badge for environmental awareness.
 */
@Composable
private fun CameraActiveBadge(isCameraActive: Boolean, statusText: String) {
    val borderColor by animateColorAsState(
        targetValue = if (isCameraActive) AccessibleGreen else AccessibleRed,
        label = "activeBadgeBorder"
    )

    val displayText = if (isCameraActive) {
        statusText.ifBlank { "Offline AI Ready" }
    } else {
        "Camera Paused"
    }

    Surface(
        color = Color(0xFF000000).copy(alpha = 0.88f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(2.dp, borderColor),
        modifier = Modifier.semantics {
            contentDescription = "AI Vision status: $displayText."
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(modifier = Modifier.size(10.dp)) {
                drawCircle(color = if (isCameraActive) AccessibleGreen else AccessibleRed)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = displayText.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                ),
                color = if (isCameraActive) AccessibleGreen else AccessibleRed
            )
        }
    }
}

/**
 * Mute / Unmute Spoken Feedback Control.
 * Large touch target (>= 48dp) and clear TalkBack descriptions.
 */
@Composable
private fun SpeechMuteButton(
    isMuted: Boolean,
    onToggleMute: () -> Unit
) {
    Button(
        onClick = onToggleMute,
        modifier = Modifier
            .height(48.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (isMuted) {
                    "Unmute voice feedback. Subtitles are currently displaying silently. Double tap to unmute voice announcements."
                } else {
                    "Mute voice feedback. Double tap to silence voice announcements while keeping live subtitles."
                }
            },
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isMuted) AccessibleRed else Color(0xFF000000).copy(alpha = 0.88f),
            contentColor = Color.White
        ),
        border = BorderStroke(2.dp, if (isMuted) Color.White else AccessibleCyan)
    ) {
        Text(
            text = if (isMuted) "UNMUTE VOICE" else "MUTE VOICE",
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 0.5.sp
            ),
            color = Color.White
        )
    }
}

/**
 * Live Speech Subtitle Panel.
 * High-contrast, large text display with solid black background and yellow border.
 */
@Composable
private fun LiveSubtitlePanel(
    subtitleText: String
) {
    Surface(
        color = Color(0xFF000000).copy(alpha = 0.92f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, AccessibleYellow),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 90.dp, max = 150.dp)
            .semantics {
                contentDescription = "Live speech subtitle: $subtitleText"
            }
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "LIVE SUBTITLES",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                ),
                color = AccessibleYellow
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitleText,
                style = TextStyle(
                    fontFamily = FontFamily.Default,
                    fontWeight = FontWeight.Medium,
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                    color = Color.White
                )
            )
        }
    }
}

/**
 * Large Stop Navigation Indicator (Display-Only).
 * Visual representation of the stop navigation affordance.
 * Accidental touches while holding or exploring the phone do not abort camera navigation.
 * Double-tap anywhere on screen or system Back stops navigation and returns Home.
 */
@Composable
private fun StopNavigationButton(
    isOcrMode: Boolean = false,
    onStop: () -> Unit = {}
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .semantics {
                contentDescription = if (isOcrMode) {
                    "Text Reading Mode active. Tap once to scan text, or double-tap anywhere on screen to exit text reading and return to Main Menu."
                } else {
                    "Stop Navigation indicator. Double-tap anywhere on screen to exit camera navigation and return to Main Menu."
                }
            },
        shape = RoundedCornerShape(16.dp),
        color = if (isOcrMode) AccessibleCyan else AccessibleRed,
        border = BorderStroke(2.dp, HighContrastBorder)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isOcrMode) "TEXT READING ACTIVE" else "STOP NAVIGATION",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp
                ),
                color = if (isOcrMode) Color.Black else Color.White
            )
        }
    }
}

/**
 * Fallback view shown when camera permission has not been granted or camera is inactive.
 */
@Composable
private fun CameraFallbackView(
    hasPermission: Boolean,
    onStartCamera: () -> Unit,
    onBack: () -> Unit
) {
    Surface(
        color = Color.Black,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (!hasPermission) "Camera Permission Required" else "Camera Paused",
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = HighContrastTextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (!hasPermission) {
                    "NavAI requires camera permission to observe and describe your surroundings with offline AI vision."
                } else {
                    "Tap Start Camera to begin observing your surroundings, or Return Home to exit."
                },
                style = MaterialTheme.typography.bodyLarge,
                color = HighContrastTextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onStartCamera,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccessibleCyan,
                    contentColor = Color.Black
                )
            ) {
                Text(
                    text = if (!hasPermission) "GRANT CAMERA PERMISSION" else "START CAMERA",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DarkSurfaceVariant,
                    contentColor = HighContrastTextPrimary
                ),
                border = BorderStroke(2.dp, HighContrastBorder)
            ) {
                Text(
                    text = "RETURN HOME",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
    }
}
