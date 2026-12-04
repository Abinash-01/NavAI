package com.navai.app.system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Data class holding current device time and battery status.
 */
data class SystemStatusInfo(
    val formattedTime: String,
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val spokenSummary: String,
    val displaySummary: String
)

/**
 * Interface abstracting system time, date, and battery status for testability and clean architecture.
 */
interface SystemInfoProvider {
    fun getSystemStatus(): SystemStatusInfo
    fun getFormattedTime(): String
    fun getSpokenTime(): String
    fun getSpokenBattery(): String
    fun getFormattedDate(): String
    fun getSpokenDate(): String
}

/**
 * Helper to retrieve local device time, date, and battery status without requiring unnecessary permissions.
 */
class SystemInfoHelper(private val context: Context) : SystemInfoProvider {

    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())

    /**
     * Retrieves fresh time and battery values.
     */
    override fun getSystemStatus(): SystemStatusInfo {
        val now = LocalTime.now()
        val formattedTime = now.format(timeFormatter)

        val (batteryPercent, isCharging) = getBatteryInfo()

        val spokenSummary = buildSpokenSummary(formattedTime, batteryPercent, isCharging)
        val displaySummary = buildDisplaySummary(formattedTime, batteryPercent, isCharging)

        return SystemStatusInfo(
            formattedTime = formattedTime,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            spokenSummary = spokenSummary,
            displaySummary = displaySummary
        )
    }

    /**
     * Retrieves current formatted time only.
     */
    override fun getFormattedTime(): String {
        return LocalTime.now().format(timeFormatter)
    }

    /**
     * Retrieves spoken time sentence.
     */
    override fun getSpokenTime(): String {
        val time = getFormattedTime()
        return "The current time is $time."
    }

    /**
     * Retrieves current formatted date only.
     */
    override fun getFormattedDate(): String {
        return LocalDate.now().format(dateFormatter)
    }

    /**
     * Retrieves spoken date sentence.
     */
    override fun getSpokenDate(): String {
        val date = getFormattedDate()
        return "Today is $date."
    }

    /**
     * Retrieves spoken battery sentence.
     */
    override fun getSpokenBattery(): String {
        return getSpokenBattery(com.navai.app.language.AppLanguage.ENGLISH)
    }

    fun getSpokenTime(language: com.navai.app.language.AppLanguage): String {
        return if (language == com.navai.app.language.AppLanguage.ODIA) {
            com.navai.app.localization.NarrationLocalizer.formatSpokenTime(LocalTime.now(), language)
        } else {
            com.navai.app.localization.NarrationLocalizer.formatSpokenTime(getFormattedTime(), language)
        }
    }

    fun getSpokenDate(language: com.navai.app.language.AppLanguage): String {
        return com.navai.app.localization.NarrationLocalizer.formatSpokenDate(LocalDate.now(), language)
    }

    fun getSpokenBattery(language: com.navai.app.language.AppLanguage): String {
        val (batteryPercent, isCharging) = getBatteryInfo()
        return com.navai.app.localization.NarrationLocalizer.formatSpokenBattery(batteryPercent, isCharging, language)
    }

    fun getBatteryInfoPair(): Pair<Int?, Boolean> = getBatteryInfo()

    private fun getBatteryInfo(): Pair<Int?, Boolean> {
        return try {
            val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
                context.registerReceiver(null, filter)
            }

            if (batteryStatus != null) {
                val level: Int = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale: Int = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val status: Int = batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                val percent = if (level >= 0 && scale > 0) {
                    ((level.toFloat() / scale.toFloat()) * 100).toInt()
                } else {
                    null
                }
                Pair(percent, isCharging)
            } else {
                Pair(null, false)
            }
        } catch (_: Exception) {
            Pair(null, false)
        }
    }

    private fun buildSpokenSummary(time: String, batteryPercent: Int?, isCharging: Boolean): String {
        val timePart = "The current time is $time."
        val batteryPart = if (batteryPercent != null) {
            val chargingText = if (isCharging) " and is currently charging" else ""
            "Your battery level is $batteryPercent percent$chargingText."
        } else {
            "Battery status is currently unavailable."
        }
        return "$timePart\n$batteryPart"
    }

    private fun buildDisplaySummary(time: String, batteryPercent: Int?, isCharging: Boolean): String {
        val batteryText = if (batteryPercent != null) {
            val chargingText = if (isCharging) " (Charging)" else ""
            "$batteryPercent%$chargingText"
        } else {
            "Unavailable"
        }
        return "Time: $time\nBattery: $batteryText"
    }
}
