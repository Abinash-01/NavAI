package com.navai.app.system

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Abstraction for haptic feedback actions, enabling unit verification without device hardware.
 */
interface HapticFeedbackController {
    fun vibrateListeningStart()
    fun vibrateQuickInfo()
    fun vibrateError()
    fun vibrateOcrEnabled()
    fun vibrateOcrDisabled()
}

/**
 * Provides subtle and accessible haptic feedback for user actions.
 */
class HapticFeedbackHelper(context: Context) : HapticFeedbackController {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vibratorManager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    /**
     * Subtle click feedback when voice listening is activated.
     */
    override fun vibrateListeningStart() {
        vibrateOneShot(durationMs = 35, amplitude = 120)
    }

    /**
     * Subtle double pulse when long-press / quick information is triggered.
     */
    override fun vibrateQuickInfo() {
        vibrateWaveform(
            timings = longArrayOf(0, 40, 70, 40),
            amplitudes = intArrayOf(0, 140, 0, 180)
        )
    }

    /**
     * Subtle error buzz when recognition or execution fails.
     */
    override fun vibrateError() {
        vibrateWaveform(
            timings = longArrayOf(0, 60, 80, 80),
            amplitudes = intArrayOf(0, 180, 0, 200)
        )
    }

    /**
     * Two short vibrations played when OCR / Text Reading mode turns ON.
     */
    override fun vibrateOcrEnabled() {
        vibrateWaveform(
            timings = longArrayOf(0, 45, 75, 45),
            amplitudes = intArrayOf(0, 170, 0, 170)
        )
    }

    /**
     * One longer vibration played when OCR / Text Reading mode turns OFF and returns to Main Menu.
     */
    override fun vibrateOcrDisabled() {
        vibrateOneShot(durationMs = 180, amplitude = 200)
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        if (vibrator?.hasVibrator() != true) return
        try {
            val effect = VibrationEffect.createOneShot(
                durationMs,
                amplitude.coerceIn(1, 255)
            )
            vibrator.vibrate(effect)
        } catch (_: Exception) {
            // Ignore if vibration fails on device
        }
    }

    private fun vibrateWaveform(timings: LongArray, amplitudes: IntArray) {
        if (vibrator?.hasVibrator() != true) return
        try {
            val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
            vibrator.vibrate(effect)
        } catch (_: Exception) {
            // Ignore if vibration fails on device
        }
    }
}
