package com.navai.app.ui.gesture

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Abstraction for scheduling and cancelling delayed tap-window callbacks,
 * allowing deterministic unit testing without wall-clock sleeps.
 */
interface TapDelayScheduler {
    interface Handle {
        fun cancel()
    }

    fun schedule(delayMs: Long, action: () -> Unit): Handle
}

private class CoroutineTapDelayScheduler(
    private val scope: CoroutineScope
) : TapDelayScheduler {
    override fun schedule(delayMs: Long, action: () -> Unit): TapDelayScheduler.Handle {
        val job: Job = scope.launch {
            delay(delayMs)
            action()
        }
        return object : TapDelayScheduler.Handle {
            override fun cancel() {
                job.cancel()
            }
        }
    }
}

/**
 * Central multi-tap gesture resolver for NavAI.
 *
 * Guarantees:
 * - Coordinates single, double, triple, and four-tap gestures through a single state machine.
 * - Single tap is confirmed after [SINGLE_TAP_RESET_MS] with no subsequent tap.
 * - Double tap waits [MULTI_TAP_INTER_TAP_TIMEOUT_MS] before firing so the first two taps of a
 *   triple-tap or four-tap sequence never activate Camera Navigation prematurely.
 * - Triple tap waits [MULTI_TAP_INTER_TAP_TIMEOUT_MS] before firing so a fourth tap cancels the
 *   pending triple-tap action and triggers four-tap OCR activation instead of the microphone.
 * - If no fourth tap arrives before the timeout, the triple-tap action executes normally.
 */
class MultiTapGestureTracker(
    private val scheduler: TapDelayScheduler,
    private val onDoubleTap: () -> Unit,
    private val onTripleTap: () -> Unit,
    private val onSingleTap: () -> Unit = {},
    private val onFourTap: () -> Unit = {}
) {
    companion object {
        const val MULTI_TAP_WINDOW_MS = 1_500L
        const val SINGLE_TAP_RESET_MS = 400L
        const val MULTI_TAP_INTER_TAP_TIMEOUT_MS = 380L
        const val LONG_PRESS_TIMEOUT_MS = 1_000L
    }

    private var pendingHandle: TapDelayScheduler.Handle? = null
    private var tapCount: Int = 0
    private var firstTapTimeMs: Long = 0L
    private var lastTapTimeMs: Long = 0L

    fun onTapUp(timestampMs: Long) {
        val isNewSequence = tapCount == 0 ||
            (timestampMs - firstTapTimeMs > MULTI_TAP_WINDOW_MS) ||
            (tapCount == 1 && (timestampMs - lastTapTimeMs) > SINGLE_TAP_RESET_MS) ||
            (tapCount >= 2 && (timestampMs - lastTapTimeMs) > MULTI_TAP_INTER_TAP_TIMEOUT_MS)

        if (isNewSequence) {
            firstTapTimeMs = timestampMs
            lastTapTimeMs = timestampMs
            tapCount = 1
            pendingHandle?.cancel()
            pendingHandle = scheduler.schedule(SINGLE_TAP_RESET_MS) {
                tapCount = 0
                pendingHandle = null
                onSingleTap()
            }
            return
        }

        lastTapTimeMs = timestampMs
        when (tapCount) {
            1 -> {
                tapCount = 2
                pendingHandle?.cancel()
                pendingHandle = scheduler.schedule(MULTI_TAP_INTER_TAP_TIMEOUT_MS) {
                    tapCount = 0
                    pendingHandle = null
                    onDoubleTap()
                }
            }
            2 -> {
                tapCount = 3
                pendingHandle?.cancel()
                pendingHandle = scheduler.schedule(MULTI_TAP_INTER_TAP_TIMEOUT_MS) {
                    tapCount = 0
                    pendingHandle = null
                    onTripleTap()
                }
            }
            3 -> {
                pendingHandle?.cancel()
                pendingHandle = null
                tapCount = 0
                onFourTap()
            }
        }
    }

    fun cancelPending() {
        pendingHandle?.cancel()
        pendingHandle = null
        tapCount = 0
    }
}

/**
 * Custom accessible gesture detector for NavAI:
 * - Coordinates single, double, triple, and four-tap gestures in one centralized pointer listener.
 * - Single tap is confirmed after the 400ms multi-tap disambiguation window.
 * - Double tap and triple tap wait for the multi-tap grace window before executing.
 * - Four taps cancel pending double/triple-tap timers and activate OCR immediately on the 4th tap.
 * - Long-press detected by stationary touch continuously held for 1,000ms.
 * - Movement exceeding touch slop or scrolling cancels long-press candidate immediately.
 * - Completely bypassed when TalkBack touch exploration is active.
 */
fun Modifier.navAiGestureDetector(
    enabled: Boolean = true,
    isTouchExplorationEnabled: Boolean,
    onSingleTap: () -> Unit = {},
    onDoubleTap: () -> Unit,
    onTripleTap: () -> Unit,
    onFourTap: () -> Unit = {},
    onLongPress: () -> Unit
): Modifier = if (!enabled || isTouchExplorationEnabled) {
    this
} else {
    composed {
        val currentOnSingleTap by rememberUpdatedState(onSingleTap)
        val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
        val currentOnTripleTap by rememberUpdatedState(onTripleTap)
        val currentOnFourTap by rememberUpdatedState(onFourTap)
        val currentOnLongPress by rememberUpdatedState(onLongPress)
        val viewConfiguration = LocalViewConfiguration.current

        val coroutineScope = rememberCoroutineScope()
        val tapTracker = remember(coroutineScope) {
            MultiTapGestureTracker(
                scheduler = CoroutineTapDelayScheduler(coroutineScope),
                onDoubleTap = { currentOnDoubleTap() },
                onTripleTap = { currentOnTripleTap() },
                onSingleTap = { currentOnSingleTap() },
                onFourTap = { currentOnFourTap() }
            )
        }

        pointerInput(Unit) {
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val downTime = SystemClock.uptimeMillis()
                    val downPosition = down.position
                    val pointerId = down.id
                    val touchSlop = viewConfiguration.touchSlop
                    val longPressTimeout = MultiTapGestureTracker.LONG_PRESS_TIMEOUT_MS

                    var dragOrScrollDetected = false
                    var upChange: PointerInputChange? = null

                    // Continuously monitor pointer events until 1,000ms timeout
                    val timeoutResult = withTimeoutOrNull(longPressTimeout) {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == pointerId }

                            if (change == null || change.isConsumed) {
                                // Pointer disappeared or was consumed by a scrolling container (e.g. verticalScroll)
                                dragOrScrollDetected = true
                                return@withTimeoutOrNull null
                            }

                            if (!change.pressed && change.previousPressed) {
                                upChange = change
                                return@withTimeoutOrNull change
                            }

                            val distance = (change.position - downPosition).getDistance()
                            if (distance > touchSlop) {
                                // Moved beyond touch-slop threshold in any direction -> Dragging / scrolling
                                dragOrScrollDetected = true
                                return@withTimeoutOrNull null
                            }
                        }
                    }

                    if (timeoutResult == null && !dragOrScrollDetected && upChange == null) {
                        // Long press confirmed: stationary touch held continuously for 1,000 ms
                        tapTracker.cancelPending()
                        currentOnLongPress()
                        consumeUntilUp()
                    } else if (dragOrScrollDetected) {
                        // Cancel long-press candidate immediately upon scroll or drag
                        tapTracker.cancelPending()
                        // Wait for pointer release without consuming events so scrolling continues smoothly
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (event.changes.none { it.pressed }) break
                        }
                    } else if (upChange != null && !upChange.isConsumed && (upChange.position - downPosition).getDistance() <= touchSlop) {
                        val holdDuration = SystemClock.uptimeMillis() - downTime
                        if (holdDuration <= viewConfiguration.longPressTimeoutMillis) {
                            // Valid tap released within tap window and within touch-slop
                            tapTracker.onTapUp(SystemClock.uptimeMillis())
                        } else {
                            // Touch held too long to be a tap, but released before 1,000 ms -> Aborted press
                            tapTracker.cancelPending()
                        }
                    } else {
                        // Drag, scroll, or cancelled
                        tapTracker.cancelPending()
                    }
                }
            }
        }
    }
}

/**
 * Consumes pointer events until all pointers are released.
 */
private suspend fun AwaitPointerEventScope.consumeUntilUp() {
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}
