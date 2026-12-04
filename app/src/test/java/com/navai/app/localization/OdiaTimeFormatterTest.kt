package com.navai.app.localization

import com.navai.app.language.AppLanguage
import com.navai.app.weather.CurrentWeather
import com.navai.app.weather.DailyWeather
import com.navai.app.weather.HourlyWeather
import com.navai.app.weather.WeatherForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class OdiaTimeFormatterTest {

    @Test
    fun testSuppliedExamples() {
        assertEquals("ମଧ୍ୟାହ୍ନ ଗୋଟେ, ଦଶ", OdiaTimeFormatter.formatTime(13, 10))
        assertEquals("ମଧ୍ୟାହ୍ନ ବାରଟା, ତେଇଶି", OdiaTimeFormatter.formatTime(12, 23))
        assertEquals("ସନ୍ଧ୍ୟା ଛଅଟା, ପନ୍ଦର", OdiaTimeFormatter.formatTime(18, 15))
    }

    @Test
    fun testAllTimeOfDayBoundaries() {
        // 05:00 – 11:59 = ସଖାଳ
        assertEquals(OdiaTimeFormatter.PERIOD_MORNING, OdiaTimeFormatter.getPeriodWord(5, 0))
        assertEquals(OdiaTimeFormatter.PERIOD_MORNING, OdiaTimeFormatter.getPeriodWord(11, 59))

        // 12:00 – 14:30 = ମଧ୍ୟାହ୍ନ
        assertEquals(OdiaTimeFormatter.PERIOD_NOON, OdiaTimeFormatter.getPeriodWord(12, 0))
        assertEquals(OdiaTimeFormatter.PERIOD_NOON, OdiaTimeFormatter.getPeriodWord(14, 30))

        // 14:31 – 16:30 = ଅପରାହ୍ନ
        assertEquals(OdiaTimeFormatter.PERIOD_AFTERNOON, OdiaTimeFormatter.getPeriodWord(14, 31))
        assertEquals(OdiaTimeFormatter.PERIOD_AFTERNOON, OdiaTimeFormatter.getPeriodWord(16, 30))

        // 16:31 – 19:30 = ସନ୍ଧ୍ୟା
        assertEquals(OdiaTimeFormatter.PERIOD_EVENING, OdiaTimeFormatter.getPeriodWord(16, 31))
        assertEquals(OdiaTimeFormatter.PERIOD_EVENING, OdiaTimeFormatter.getPeriodWord(19, 30))

        // 19:31 – 04:59 = ରାତି
        assertEquals(OdiaTimeFormatter.PERIOD_NIGHT, OdiaTimeFormatter.getPeriodWord(19, 31))
        assertEquals(OdiaTimeFormatter.PERIOD_NIGHT, OdiaTimeFormatter.getPeriodWord(23, 59))
        assertEquals(OdiaTimeFormatter.PERIOD_NIGHT, OdiaTimeFormatter.getPeriodWord(0, 0))
        assertEquals(OdiaTimeFormatter.PERIOD_NIGHT, OdiaTimeFormatter.getPeriodWord(4, 59))
    }

    @Test
    fun testAllTwelveHourPronunciations() {
        assertEquals("ଗୋଟେ", OdiaTimeFormatter.getHourWord(1))
        assertEquals("ଦିଇଟା", OdiaTimeFormatter.getHourWord(2))
        assertEquals("ତିନିଟା", OdiaTimeFormatter.getHourWord(3))
        assertEquals("ଚାରିଟା", OdiaTimeFormatter.getHourWord(4))
        assertEquals("ପାଞ୍ଚଟା", OdiaTimeFormatter.getHourWord(5))
        assertEquals("ଛଅଟା", OdiaTimeFormatter.getHourWord(6))
        assertEquals("ସାତଟା", OdiaTimeFormatter.getHourWord(7))
        assertEquals("ଆଠଅଟା", OdiaTimeFormatter.getHourWord(8))
        assertEquals("ନଅଟା", OdiaTimeFormatter.getHourWord(9))
        assertEquals("ଦଶଅଟା", OdiaTimeFormatter.getHourWord(10))
        assertEquals("ଏଗାରଟା", OdiaTimeFormatter.getHourWord(11))
        assertEquals("ବାରଟା", OdiaTimeFormatter.getHourWord(12))
    }

    @Test
    fun testMidnightAndNoonAndZeroMinutes() {
        // Midnight 00:00 and 00:05
        assertEquals("ରାତି ବାରଟା", OdiaTimeFormatter.formatTime(0, 0))
        assertEquals("ରାତି ବାରଟା, ପାଞ୍ଚ", OdiaTimeFormatter.formatTime(0, 5))

        // Noon 12:00 and 12:05
        assertEquals("ମଧ୍ୟାହ୍ନ ବାରଟା", OdiaTimeFormatter.formatTime(12, 0))
        assertEquals("ମଧ୍ୟାହ୍ନ ବାରଟା, ପାଞ୍ଚ", OdiaTimeFormatter.formatTime(12, 5))

        // Supplied minute boundaries 01..06 and 59
        assertEquals("ସଖାଳ ପାଞ୍ଚଟା, ଏକ୍", OdiaTimeFormatter.formatTime(5, 1))
        assertEquals("ସଖାଳ ଛଅଟା, ଦୁଇ", OdiaTimeFormatter.formatTime(6, 2))
        assertEquals("ସଖାଳ ସାତଟା, ତିନ୍", OdiaTimeFormatter.formatTime(7, 3))
        assertEquals("ସଖାଳ ଆଠଅଟା, ଚାରି", OdiaTimeFormatter.formatTime(8, 4))
        assertEquals("ସଖାଳ ଦଶଅଟା, ଛଅ", OdiaTimeFormatter.formatTime(10, 6))
        assertEquals("ରାତି ଚାରିଟା, ଅନସଠୀ", OdiaTimeFormatter.formatTime(4, 59))
    }

    @Test
    fun testFormattedTimeStringParsingAndNarrationLocalizerIntegration() {
        // 12-hour AM/PM strings (including narrow non-breaking spaces used by newer JDKs)
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ମଧ୍ୟାହ୍ନ ଗୋଟେ, ଦଶ।", NarrationLocalizer.formatSpokenTime("1:10 PM", AppLanguage.ODIA))
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ମଧ୍ୟାହ୍ନ ବାରଟା, ତେଇଶି।", NarrationLocalizer.formatSpokenTime("12:23\u202FPM", AppLanguage.ODIA))
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ସନ୍ଧ୍ୟା ଛଅଟା, ପନ୍ଦର।", NarrationLocalizer.formatSpokenTime("6:15 PM", AppLanguage.ODIA))
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ରାତି ବାରଟା।", NarrationLocalizer.formatSpokenTime("12:00 AM", AppLanguage.ODIA))
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ମଧ୍ୟାହ୍ନ ବାରଟା।", NarrationLocalizer.formatSpokenTime("12:00 PM", AppLanguage.ODIA))

        // LocalTime overload
        assertEquals(
            "ବର୍ତ୍ତମାନ ସମୟ ସନ୍ଧ୍ୟା ଛଅଟା, ପନ୍ଦର।",
            NarrationLocalizer.formatSpokenTime(LocalTime.of(18, 15), AppLanguage.ODIA)
        )
    }

    @Test
    fun testUnmappedMinutesUseNoEnglishDigitsAndReportMissingEntries() {
        val missing = OdiaTimeFormatter.missingMinuteEntries()
        assertFalse(missing.contains(1))
        assertFalse(missing.contains(6))
        assertFalse(missing.contains(10))
        assertFalse(missing.contains(15))
        assertFalse(missing.contains(23))
        assertFalse(missing.contains(59))
        assertTrue(missing.contains(7))
        assertTrue(missing.contains(30))
        assertTrue(missing.contains(58))

        // Ensure no ASCII digits appear for any minute 0..59
        for (m in 0..59) {
            val formatted = OdiaTimeFormatter.formatTime(10, m)
            assertFalse("Must not contain ASCII digits for minute $m: $formatted", formatted.any { it in '0'..'9' })
        }
    }

    @Test
    fun testEnglishTimeNarrationUnchangedAndLongPressUsesNaturalOdiaTime() {
        assertEquals("The time is 6:15 PM.", NarrationLocalizer.formatSpokenTime("6:15 PM", AppLanguage.ENGLISH))
        assertEquals("The time is 12:00 AM.", NarrationLocalizer.formatSpokenTime("12:00 AM", AppLanguage.ENGLISH))

        val forecast = WeatherForecast(
            latitude = 20.9320,
            longitude = 85.2530,
            timezone = "auto",
            current = CurrentWeather(
                temperature = 28.0,
                apparentTemperature = 29.0,
                precipitation = 0.0,
                weatherCode = 0
            ),
            hourly = HourlyWeather(
                times = listOf("18:00"),
                temperatures = listOf(28.0),
                precipitationProbabilities = listOf(10),
                precipitations = listOf(0.0),
                weatherCodes = listOf(0)
            ),
            daily = DailyWeather(
                dates = listOf("2026-12-01"),
                weatherCodes = listOf(0),
                temperatureMax = listOf(32.0),
                temperatureMin = listOf(22.0),
                precipitationProbabilityMax = listOf(10)
            )
        )
        val longPressOdia = NarrationLocalizer.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha",
            distanceMetres = 500f,
            hasSavedHome = true,
            formattedTime = "6:15 PM",
            language = AppLanguage.ODIA,
            weatherForecast = forecast
        )
        assertTrue(longPressOdia.startsWith("ବର୍ତ୍ତମାନ ସମୟ ସନ୍ଧ୍ୟା ଛଅଟା, ପନ୍ଦର।"))

        val longPressEnglish = NarrationLocalizer.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha",
            distanceMetres = 500f,
            hasSavedHome = true,
            formattedTime = "6:15 PM",
            language = AppLanguage.ENGLISH,
            weatherForecast = forecast
        )
        assertTrue(longPressEnglish.startsWith("The time is 6:15 PM."))
    }
}
