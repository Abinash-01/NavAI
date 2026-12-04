package com.navai.app.ui.gesture

import com.navai.app.camera.AppInteractionMode
import com.navai.app.camera.CameraModeController
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class NavAiGestureDetectorTest {

    private class FakeTapDelayScheduler : TapDelayScheduler {
        private data class ScheduledTask(
            val triggerAtMs: Long,
            val action: () -> Unit,
            var cancelled: Boolean = false
        )

        var currentTimeMs: Long = 0L
        private val tasks = mutableListOf<ScheduledTask>()

        override fun schedule(delayMs: Long, action: () -> Unit): TapDelayScheduler.Handle {
            val task = ScheduledTask(triggerAtMs = currentTimeMs + delayMs, action = action)
            tasks.add(task)
            return object : TapDelayScheduler.Handle {
                override fun cancel() {
                    task.cancelled = true
                }
            }
        }

        fun advanceTimeBy(deltaMs: Long) {
            currentTimeMs += deltaMs
            while (true) {
                val next = tasks
                    .filter { !it.cancelled && it.triggerAtMs <= currentTimeMs }
                    .minByOrNull { it.triggerAtMs }
                    ?: break
                tasks.remove(next)
                next.action()
            }
        }
    }

    private lateinit var scheduler: FakeTapDelayScheduler
    private lateinit var modeController: CameraModeController
    private var singleTapCount = 0
    private var doubleTapCount = 0
    private var tripleTapCount = 0
    private var fourTapCount = 0
    private lateinit var tracker: MultiTapGestureTracker

    @Before
    fun setUp() {
        scheduler = FakeTapDelayScheduler()
        modeController = CameraModeController()
        singleTapCount = 0
        doubleTapCount = 0
        tripleTapCount = 0
        fourTapCount = 0
        tracker = MultiTapGestureTracker(
            scheduler = scheduler,
            onDoubleTap = {
                doubleTapCount++
                modeController.advanceOnDoubleTap()
            },
            onTripleTap = {
                tripleTapCount++
            },
            onSingleTap = {
                singleTapCount++
            },
            onFourTap = {
                fourTapCount++
                modeController.enterOcrReading()
            }
        )
    }

    @Test
    fun singleTapConfirmedOnlyAfterDisambiguationWindow() {
        tracker.onTapUp(0L)

        // Still inside 400ms window -> must NOT fire yet
        scheduler.advanceTimeBy(399L)
        assertEquals(0, singleTapCount)

        // Window elapses -> confirmed single tap
        scheduler.advanceTimeBy(1L)
        assertEquals(1, singleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, tripleTapCount)
        assertEquals(0, fourTapCount)
    }

    @Test
    fun tripleTapWaitsForFourTapWindowAndDoesNotTriggerSingleDoubleOrFourTap() {
        // Tap 1 at t=0, Tap 2 at t=150, Tap 3 at t=300
        tracker.onTapUp(0L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(150L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(300L)

        // Must NOT execute triple-tap immediately upon 3rd tap
        assertEquals(0, tripleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, singleTapCount)
        assertEquals(0, fourTapCount)

        // Still inside four-tap grace window -> still pending
        scheduler.advanceTimeBy(MultiTapGestureTracker.MULTI_TAP_INTER_TAP_TIMEOUT_MS - 1L)
        assertEquals(0, tripleTapCount)

        // Grace window expires -> executes triple-tap once, never becomes four-tap
        scheduler.advanceTimeBy(1L)
        assertEquals(1, tripleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, singleTapCount)
        assertEquals(0, fourTapCount)
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)

        // A later tap after window expires starts a new sequence, not a four-tap
        tracker.onTapUp(1000L)
        scheduler.advanceTimeBy(500L)
        assertEquals(1, tripleTapCount)
        assertEquals(0, fourTapCount)
        assertEquals(1, singleTapCount)
    }

    @Test
    fun fourTapsActivateOcrWithoutTriggeringMicrophoneOrDoubleTap() {
        // Tap sequence spaced comfortably inside multi-tap window (t=0, 250, 500, 750)
        tracker.onTapUp(0L)
        scheduler.advanceTimeBy(250L)
        tracker.onTapUp(250L)
        scheduler.advanceTimeBy(250L)
        tracker.onTapUp(500L)
        // Before 4th tap: neither double nor triple has fired
        assertEquals(0, doubleTapCount)
        assertEquals(0, tripleTapCount)

        scheduler.advanceTimeBy(250L)
        tracker.onTapUp(750L)

        // Advance well past all windows
        scheduler.advanceTimeBy(1500L)

        assertEquals(1, fourTapCount)
        assertEquals(0, tripleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, singleTapCount)
        assertEquals(AppInteractionMode.OCR_READING, modeController.currentMode)
    }

    @Test
    fun doubleTapActivatesAndDeactivatesCameraNavigationAndExitsOcrWithoutInterference() {
        // 1. MAIN_MENU -> Double tap activates CAMERA_NAVIGATION (only after multi-tap grace window)
        tracker.onTapUp(0L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(150L)

        scheduler.advanceTimeBy(100L)
        assertEquals(0, singleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)

        scheduler.advanceTimeBy(350L)
        assertEquals(0, singleTapCount)
        assertEquals(1, doubleTapCount)
        assertEquals(0, tripleTapCount)
        assertEquals(0, fourTapCount)
        assertEquals(AppInteractionMode.CAMERA_NAVIGATION, modeController.currentMode)

        // 2. Triple-tap inside CAMERA_NAVIGATION activates microphone without exiting or entering OCR
        tracker.onTapUp(1000L)
        scheduler.advanceTimeBy(140L)
        tracker.onTapUp(1140L)
        scheduler.advanceTimeBy(140L)
        tracker.onTapUp(1280L)
        scheduler.advanceTimeBy(1000L)

        assertEquals(0, singleTapCount)
        assertEquals(1, tripleTapCount)
        assertEquals(1, doubleTapCount)
        assertEquals(0, fourTapCount)
        assertEquals(AppInteractionMode.CAMERA_NAVIGATION, modeController.currentMode)

        // 3. Double-tap inside CAMERA_NAVIGATION deactivates Camera Navigation -> MAIN_MENU
        tracker.onTapUp(2500L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(2650L)
        scheduler.advanceTimeBy(500L)
        assertEquals(0, singleTapCount)
        assertEquals(2, doubleTapCount)
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)

        // 4. Four taps from MAIN_MENU -> OCR_READING (without activating microphone)
        tracker.onTapUp(3500L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(3650L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(3800L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(3950L)
        scheduler.advanceTimeBy(500L)
        assertEquals(1, fourTapCount)
        assertEquals(1, tripleTapCount) // unchanged!
        assertEquals(AppInteractionMode.OCR_READING, modeController.currentMode)

        // 5. Single tap in OCR_READING triggers scan without exiting OCR
        tracker.onTapUp(4800L)
        scheduler.advanceTimeBy(500L)
        assertEquals(1, singleTapCount)
        assertEquals(AppInteractionMode.OCR_READING, modeController.currentMode)

        // 6. Double tap in OCR_READING exits OCR -> MAIN_MENU
        tracker.onTapUp(5600L)
        scheduler.advanceTimeBy(150L)
        tracker.onTapUp(5750L)
        scheduler.advanceTimeBy(500L)
        assertEquals(3, doubleTapCount)
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)
    }

    @Test
    fun cancelledGestureTriggersNeitherSingleDoubleTripleNorFourTap() {
        // Single tap followed by cancellation (e.g. scroll/long-press)
        tracker.onTapUp(0L)
        scheduler.advanceTimeBy(100L)
        tracker.cancelPending()
        scheduler.advanceTimeBy(500L)
        assertEquals(0, singleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, tripleTapCount)
        assertEquals(0, fourTapCount)

        // Three taps followed by cancellation (e.g. scroll/long-press)
        tracker.onTapUp(600L)
        scheduler.advanceTimeBy(120L)
        tracker.onTapUp(720L)
        scheduler.advanceTimeBy(120L)
        tracker.onTapUp(840L)
        tracker.cancelPending()
        scheduler.advanceTimeBy(500L)

        assertEquals(0, singleTapCount)
        assertEquals(0, doubleTapCount)
        assertEquals(0, tripleTapCount)
        assertEquals(0, fourTapCount)
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)
    }
}
