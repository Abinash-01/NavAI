package com.navai.app.localization

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/**
 * Formats time into natural spoken Odia using exact time-of-day periods,
 * idiomatic Odia hour names, and data-driven Odia minute words.
 */
object OdiaTimeFormatter {

    const val PERIOD_MORNING = "ସଖାଳ"      // 05:00 – 11:59
    const val PERIOD_NOON = "ମଧ୍ୟାହ୍ନ"       // 12:00 – 14:30
    const val PERIOD_AFTERNOON = "ଅପରାହ୍ନ" // 14:31 – 16:30
    const val PERIOD_EVENING = "ସନ୍ଧ୍ୟା"    // 16:31 – 19:30
    const val PERIOD_NIGHT = "ରାତି"        // 19:31 – 04:59

    val HOUR_WORDS: Map<Int, String> = mapOf(
        1 to "ଗୋଟେ",
        2 to "ଦିଇଟା",
        3 to "ତିନିଟା",
        4 to "ଚାରିଟା",
        5 to "ପାଞ୍ଚଟା",
        6 to "ଛଅଟା",
        7 to "ସାତଟା",
        8 to "ଆଠଅଟା",
        9 to "ନଅଟା",
        10 to "ଦଶଅଟା",
        11 to "ଏଗାରଟା",
        12 to "ବାରଟା"
    )

    /**
     * Data-driven map of verified Odia minute pronunciations.
     * Minutes 07–09, 11–14, 16–22, and 24–58 are not yet populated here;
     * until supplied, unmapped minutes fall back to native Odia numerals rather than
     * English digits or unverified word guesses.
     */
    val MINUTE_WORDS: Map<Int, String> = mapOf(
        1 to "ଏକ୍",
        2 to "ଦୁଇ",
        3 to "ତିନ୍",
        4 to "ଚାରି",
        5 to "ପାଞ୍ଚ",
        6 to "ଛଅ",
        10 to "ଦଶ",
        15 to "ପନ୍ଦର",
        23 to "ତେଇଶି",
        59 to "ଅନସଠୀ"
    )

    private val PARSE_12H_ENGLISH: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("h:mm a")
        .toFormatter(Locale.ENGLISH)

    private val PARSE_12H_ENGLISH_2DIGIT: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("hh:mm a")
        .toFormatter(Locale.ENGLISH)

    private val PARSE_12H_DEFAULT: DateTimeFormatter = DateTimeFormatterBuilder()
        .parseCaseInsensitive()
        .appendPattern("h:mm a")
        .toFormatter(Locale.getDefault())

    private val PARSE_24H: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.ROOT)

    /**
     * Returns the Odia time-of-day word for a 24-hour clock time.
     */
    fun getPeriodWord(hour24: Int, minute: Int): String {
        require(hour24 in 0..23) { "hour24 must be in 0..23, got $hour24" }
        require(minute in 0..59) { "minute must be in 0..59, got $minute" }

        val totalMinutes = hour24 * 60 + minute
        return when {
            totalMinutes in (5 * 60)..(11 * 60 + 59) -> PERIOD_MORNING
            totalMinutes in (12 * 60)..(14 * 60 + 30) -> PERIOD_NOON
            totalMinutes in (14 * 60 + 31)..(16 * 60 + 30) -> PERIOD_AFTERNOON
            totalMinutes in (16 * 60 + 31)..(19 * 60 + 30) -> PERIOD_EVENING
            else -> PERIOD_NIGHT
        }
    }

    /**
     * Converts a 24-hour value (0..23) to its 12-hour Odia hour word.
     */
    fun getHourWord(hour24: Int): String {
        require(hour24 in 0..23) { "hour24 must be in 0..23, got $hour24" }
        val hour12 = when (val mod = hour24 % 12) {
            0 -> 12
            else -> mod
        }
        return HOUR_WORDS.getValue(hour12)
    }

    /**
     * Returns true if an explicit Odia word pronunciation exists for [minute].
     */
    fun hasExactMinuteWord(minute: Int): Boolean {
        return minute == 0 || MINUTE_WORDS.containsKey(minute)
    }

    /**
     * Lists minute values (1..59) that do not yet have an entry in [MINUTE_WORDS].
     */
    fun missingMinuteEntries(): List<Int> {
        return (1..59).filter { !MINUTE_WORDS.containsKey(it) }
    }

    /**
     * Returns the spoken minute text for [minute] (1..59), or null when [minute] == 0.
     * Uses verified word pronunciations from [MINUTE_WORDS] when available, and native Odia
     * digits when unmapped (never English digits or invented Odia words).
     */
    fun formatMinuteText(minute: Int): String? {
        require(minute in 0..59) { "minute must be in 0..59, got $minute" }
        if (minute == 0) return null
        return MINUTE_WORDS[minute] ?: NarrationLocalizer.toOdiaDigits(minute)
    }

    /**
     * Formats [hour24]:[minute] into natural spoken Odia (without sentence wrapper).
     * Examples:
     * - 13:10 -> "ମଧ୍ୟାହ୍ନ ଗୋଟେ, ଦଶ"
     * - 12:23 -> "ମଧ୍ୟାହ୍ନ ବାରଟା, ତେଇଶି"
     * - 18:15 -> "ସନ୍ଧ୍ୟା ଛଅଟା, ପନ୍ଦର"
     * - 00:00 -> "ରାତି ବାରଟା"
     */
    fun formatTime(hour24: Int, minute: Int): String {
        val period = getPeriodWord(hour24, minute)
        val hourWord = getHourWord(hour24)
        val minuteText = formatMinuteText(minute)
        return if (minuteText == null) {
            "$period $hourWord"
        } else {
            "$period $hourWord, $minuteText"
        }
    }

    /**
     * Formats a [LocalTime] into natural spoken Odia.
     */
    fun formatTime(time: LocalTime): String {
        return formatTime(time.hour, time.minute)
    }

    /**
     * Parses a formatted time string (e.g. "7:30 PM", "13:10", "12:00 AM") into [LocalTime].
     */
    fun parseTime(formattedTime: String): LocalTime? {
        val asciiDigits = convertOdiaDigitsToAscii(formattedTime)
        val normalized = asciiDigits
            .replace('\u202F', ' ')
            .replace('\u00A0', ' ')
            .replace(Regex("(?i)\\ba\\.?m\\.?\\b"), "AM")
            .replace(Regex("(?i)\\bp\\.?m\\.?\\b"), "PM")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (normalized.isEmpty()) return null

        val formatters = listOf(
            PARSE_12H_ENGLISH,
            PARSE_12H_ENGLISH_2DIGIT,
            PARSE_12H_DEFAULT,
            PARSE_24H
        )
        for (formatter in formatters) {
            try {
                return LocalTime.parse(normalized, formatter)
            } catch (_: Exception) {
                // Try next formatter
            }
        }
        return null
    }

    /**
     * Formats a raw time string (such as "7:30 PM" or "13:10") into natural spoken Odia.
     */
    fun formatTime(formattedTime: String): String {
        val parsed = parseTime(formattedTime)
        return if (parsed != null) {
            formatTime(parsed)
        } else {
            NarrationLocalizer.toOdiaDigits(formattedTime.trim())
        }
    }

    private fun convertOdiaDigitsToAscii(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '୦'..'୯') {
                sb.append(('0'.code + (ch.code - '୦'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }
}
