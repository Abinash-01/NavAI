package com.navai.app.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.ui.gesture.navAiGestureDetector
import com.navai.app.ui.theme.AccessibleCyan
import com.navai.app.ui.theme.AccessibleGreen
import com.navai.app.ui.theme.AccessibleRed
import com.navai.app.ui.theme.AccessibleYellow
import com.navai.app.ui.theme.DarkSurface
import com.navai.app.ui.theme.DarkSurfaceVariant
import com.navai.app.ui.theme.HighContrastBorder
import com.navai.app.ui.theme.HighContrastTextPrimary
import com.navai.app.ui.theme.HighContrastTextSecondary
import com.navai.app.ui.theme.OnAccessibleYellow

/**
 * Accessible Home Screen for NavAI.
 * Designed with large high-contrast elements, screen-reader semantics, and TalkBack compatibility.
 * Gestures:
 * - Double-tap anywhere: Start Camera Navigation.
 * - Triple-tap anywhere: Activate Voice Input ("I'm listening.").
 * - Press and hold anywhere: Announce current location, distance from home, and time.
 */
@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsState()
    val scrollState = rememberScrollState()
    val context = LocalContext.current

    // Check if TalkBack touch exploration is enabled
    val accessibilityManager = remember {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    val isTouchExplorationEnabled = (accessibilityManager?.isEnabled == true) &&
            accessibilityManager.isTouchExplorationEnabled

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navAiGestureDetector(
                isTouchExplorationEnabled = isTouchExplorationEnabled,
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
                    viewModel.triggerQuickInfo()
                }
            )
            .semantics {
                contentDescription = "NavAI Home Screen. Double-tap anywhere for camera navigation, triple-tap for voice commands, tap four times to read English text, or press and hold for location, distance, and time."
                customActions = listOf(
                    CustomAccessibilityAction(label = "Start camera navigation") {
                        viewModel.handleDoubleTap()
                        true
                    },
                    CustomAccessibilityAction(label = "Voice input") {
                        viewModel.activateVoiceInput()
                        true
                    },
                    CustomAccessibilityAction(label = "Start text reading (OCR)") {
                        viewModel.handleFourTap()
                        true
                    },
                    CustomAccessibilityAction(label = "Check location, distance, and time") {
                        viewModel.triggerQuickInfo()
                        true
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Section 1: Header / Branding
            HeaderSection()

            Spacer(modifier = Modifier.height(16.dp))

            // Section 2: Assistant Status and Active Mode Indicators
            StatusIndicatorSection(
                status = uiState.assistantStatus,
                isListening = uiState.isListening,
                isSpeaking = uiState.isSpeaking,
                errorMessage = uiState.errorMessage
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Section 3: High-contrast Text Area Displaying Responses and Recognized Text
            ResponseDisplaySection(
                recognizedText = uiState.recognizedText,
                assistantResponse = uiState.assistantResponse
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Additional localized usage instructions from the shared source
            UsageInstructionsSection(
                language = uiState.selectedLanguage
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Section 4: Main Controls (Large Microphone Indicator - Display Only)
            MicrophoneButton(
                isListening = uiState.isListening
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Section 5: Accessible Quick Action Indicators (Display Only)
            ActionButtonsSection(
                isSpeaking = uiState.isSpeaking
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Accessibility hint footer
            Text(
                text = "Tip: Double-tap anywhere for camera navigation. Triple-tap for voice commands. Tap four times to read English text. Press and hold for location, distance, and time.",
                style = MaterialTheme.typography.bodyMedium,
                color = HighContrastTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            )
        }
    }
}

/**
 * Top Branding Section with accessibility heading semantics.
 */
@Composable
private fun HeaderSection() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "NavAI",
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 34.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            ),
            color = AccessibleYellow
        )
        Text(
            text = "Voice Assistant for Independence",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Medium
            ),
            color = HighContrastTextSecondary
        )
    }
}



/**
 * Live Assistant Status and Speaking/Listening Indicators.
 */
@Composable
private fun StatusIndicatorSection(
    status: String,
    isListening: Boolean,
    isSpeaking: Boolean,
    errorMessage: String?
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Assistant status: $status"
            },
        colors = CardDefaults.cardColors(
            containerColor = DarkSurface
        ),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(2.dp, HighContrastBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "STATUS",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    ),
                    color = HighContrastTextSecondary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = HighContrastTextPrimary
                )
                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AccessibleRed
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isListening) {
                    ListeningPillIndicator()
                }
                if (isSpeaking) {
                    SpeakingPillIndicator()
                }
            }
        }
    }
}

/**
 * Accessible pill indicator showing active listening.
 */
@Composable
private fun ListeningPillIndicator() {
    Surface(
        color = AccessibleGreen,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.semantics {
            contentDescription = "Microphone is listening"
        }
    ) {
        Text(
            text = "LISTENING",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.5.sp
            ),
            color = Color.Black,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Accessible pill indicator showing active speech output.
 */
@Composable
private fun SpeakingPillIndicator() {
    Surface(
        color = AccessibleCyan,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.semantics {
            contentDescription = "Assistant is speaking"
        }
    ) {
        Text(
            text = "SPEAKING",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.5.sp
            ),
            color = Color.Black,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Text Area Displaying Assistant Responses & Speech Recognition Transcription.
 */
@Composable
private fun ResponseDisplaySection(
    recognizedText: String,
    assistantResponse: String
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = if (recognizedText.isNotBlank()) {
                    "You said: $recognizedText. Assistant response: $assistantResponse"
                } else {
                    "Assistant response: $assistantResponse"
                }
            },
        colors = CardDefaults.cardColors(
            containerColor = DarkSurface
        ),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(2.dp, HighContrastBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            if (recognizedText.isNotBlank()) {
                Text(
                    text = "YOU SAID",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    color = AccessibleYellow
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "\"$recognizedText\"",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = HighContrastTextPrimary
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            Text(
                text = "ASSISTANT",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                ),
                color = AccessibleCyan
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = assistantResponse,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 19.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = HighContrastTextPrimary
            )
        }
    }
}

/**
 * Displays the additional gesture, OCR, and Help usage instructions from the shared
 * [NarrationLocalizer] source alongside the existing welcome message.
 */
@Composable
private fun UsageInstructionsSection(
    language: AppLanguage
) {
    val headingText = NarrationLocalizer.additionalUsageInstructionsHeading(language)
    val instructions = NarrationLocalizer.additionalUsageInstructions(language)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "$headingText: ${instructions.joinToString(" ")}"
            },
        colors = CardDefaults.cardColors(
            containerColor = DarkSurface
        ),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(2.dp, HighContrastBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = headingText,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                ),
                color = AccessibleCyan
            )
            instructions.forEach { instruction ->
                Text(
                    text = "• $instruction",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = HighContrastTextPrimary
                )
            }
        }
    }
}

/**
 * Large Microphone Indicator (Display-Only).
 * Prominently sized for partially sighted and blind users. Touch actions removed to prevent accidental activation.
 */
@Composable
private fun MicrophoneButton(
    isListening: Boolean,
    onClick: () -> Unit = {}
) {
    val buttonBackground = if (isListening) AccessibleRed else AccessibleYellow
    val buttonContentColor = if (isListening) Color.White else OnAccessibleYellow
    val talkBackLabel = if (isListening) {
        "Microphone status: listening"
    } else {
        "Microphone status: ready. Triple-tap anywhere to speak."
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.semantics(mergeDescendants = true) {}
    ) {
        Surface(
            shape = CircleShape,
            color = buttonBackground,
            border = BorderStroke(4.dp, HighContrastBorder),
            shadowElevation = 8.dp,
            modifier = Modifier
                .size(130.dp)
                .semantics {
                    contentDescription = talkBackLabel
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                MicrophoneCanvasIcon(
                    isListening = isListening,
                    tint = buttonContentColor,
                    modifier = Modifier.size(56.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = if (isListening) "Listening..." else "Triple-tap anywhere to speak",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold
            ),
            color = HighContrastTextPrimary
        )
    }
}

/**
 * Self-contained Canvas drawing for Microphone / Stop icon to avoid missing icon dependencies.
 */
@Composable
private fun MicrophoneCanvasIcon(
    isListening: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        if (isListening) {
            // Draw a stop square when listening
            val boxSize = w * 0.6f
            drawRoundRect(
                color = tint,
                topLeft = Offset((w - boxSize) / 2f, (h - boxSize) / 2f),
                size = Size(boxSize, boxSize),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
        } else {
            // Draw a high contrast microphone shape
            val strokeW = 3.5.dp.toPx()

            // 1. Mic capsule
            val capsuleWidth = w * 0.36f
            val capsuleHeight = h * 0.52f
            val capsuleLeft = (w - capsuleWidth) / 2f
            val capsuleTop = h * 0.10f
            drawRoundRect(
                color = tint,
                topLeft = Offset(capsuleLeft, capsuleTop),
                size = Size(capsuleWidth, capsuleHeight),
                cornerRadius = CornerRadius(capsuleWidth / 2f, capsuleWidth / 2f)
            )

            // 2. Arc holder below capsule
            val arcTop = capsuleTop + capsuleHeight * 0.35f
            val arcHeight = capsuleHeight * 0.85f
            val arcWidth = capsuleWidth * 1.6f
            val arcLeft = (w - arcWidth) / 2f
            drawArc(
                color = tint,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(arcLeft, arcTop),
                size = Size(arcWidth, arcHeight),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // 3. Vertical stem
            val stemStartY = arcTop + arcHeight
            val stemEndY = h * 0.88f
            drawLine(
                color = tint,
                start = Offset(w / 2f, stemStartY),
                end = Offset(w / 2f, stemEndY),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )

            // 4. Horizontal base
            val baseWidth = w * 0.44f
            drawLine(
                color = tint,
                start = Offset((w - baseWidth) / 2f, stemEndY),
                end = Offset((w + baseWidth) / 2f, stemEndY),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Accessible Action Indicators Section (Display-Only):
 * Visual status representations of available capabilities.
 * Touch activation is removed to prevent accidental taps while holding or exploring the phone.
 * Dedicated gestures (double-tap, triple-tap, press-and-hold) provide safe activation.
 */
@Composable
private fun ActionButtonsSection(
    isSpeaking: Boolean,
    onQuickInfo: () -> Unit = {},
    onStopSpeaking: () -> Unit = {},
    onOpenCamera: () -> Unit = {}
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Location, Distance & Time visual indicator (Display-Only)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .semantics {
                    contentDescription = "Location, Distance & Time indicator. Press and hold anywhere on screen to hear your current location, distance from home, and time."
                },
            shape = RoundedCornerShape(14.dp),
            color = DarkSurfaceVariant,
            border = BorderStroke(2.dp, AccessibleYellow)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Location, Distance & Time",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = AccessibleYellow
                )
            }
        }

        // Camera Navigation visual indicator (Display-Only)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .semantics {
                    contentDescription = "Camera Navigation indicator. Double-tap anywhere on screen to start camera guidance."
                },
            shape = RoundedCornerShape(14.dp),
            color = DarkSurfaceVariant,
            border = BorderStroke(2.dp, AccessibleCyan)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Open Camera Assistance",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    ),
                    color = AccessibleCyan
                )
            }
        }

        // Silence speech visual indicator (available when speaking, Display-Only)
        if (isSpeaking) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .semantics {
                        contentDescription = "Speaking indicator. Assistant is currently speaking."
                    },
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent,
                border = BorderStroke(2.dp, AccessibleRed)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Stop Speaking",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        ),
                        color = AccessibleRed
                    )
                }
            }
        }
    }
}
