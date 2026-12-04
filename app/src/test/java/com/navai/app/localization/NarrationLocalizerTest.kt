package com.navai.app.localization

import com.navai.app.detector.AlertPriority
import com.navai.app.detector.BoundingBox
import com.navai.app.detector.DetectedObject
import com.navai.app.detector.DetectionCategory
import com.navai.app.detector.DetectionSentenceSynthesizer
import com.navai.app.detector.ObjectPosition
import com.navai.app.detector.VehicleType
import com.navai.app.language.AppLanguage
import com.navai.app.weather.CurrentWeather
import com.navai.app.weather.DailyWeather
import com.navai.app.weather.HourlyWeather
import com.navai.app.weather.WeatherForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class NarrationLocalizerTest {

    private val dummyBox = BoundingBox(0.4f, 0.2f, 0.6f, 0.8f)

    private fun sampleForecast(
        temp: Double = 28.0,
        apparent: Double = 30.0,
        code: Int = 0,
        rainProb: Int = 20,
        isRainingNow: Boolean = false
    ): WeatherForecast {
        return WeatherForecast(
            latitude = 20.9320,
            longitude = 85.2530,
            timezone = "auto",
            current = CurrentWeather(
                temperature = temp,
                apparentTemperature = apparent,
                precipitation = if (isRainingNow) 2.5 else 0.0,
                weatherCode = if (isRainingNow) 61 else code
            ),
            hourly = HourlyWeather(
                times = listOf("10:00", "11:00"),
                temperatures = listOf(temp, temp),
                precipitationProbabilities = listOf(rainProb, rainProb),
                precipitations = listOf(0.0, 0.0),
                weatherCodes = listOf(code, code)
            ),
            daily = DailyWeather(
                dates = listOf("2026-11-29", "2026-11-30"),
                weatherCodes = listOf(code, 2),
                temperatureMax = listOf(30.0, 32.0),
                temperatureMin = listOf(20.0, 22.0),
                precipitationProbabilityMax = listOf(rainProb, 15)
            )
        )
    }

    // 1. Odia person narration returns native Odia script with exact singular directional & plural forms
    @Test
    fun test1_odiaPersonNarration_returnsNativeOdiaScript() {
        val singlePersonAhead = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultAhead = NarrationLocalizer.synthesizeVisionNarration(singlePersonAhead, AppLanguage.ODIA)
        assertNotNull(resultAhead)
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", resultAhead)
        assertTrue(resultAhead!!.any { it in '\u0B00'..'\u0B7F' })
        assertFalse(resultAhead.contains("person"))

        val singlePersonRight = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.RIGHT, dummyBox)
        )
        assertEquals(
            "ଡାହାଣ ପଟେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।",
            NarrationLocalizer.synthesizeVisionNarration(singlePersonRight, AppLanguage.ODIA)
        )

        val singlePersonLeft = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.LEFT, dummyBox)
        )
        assertEquals(
            "ବାମ ପଟେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।",
            NarrationLocalizer.synthesizeVisionNarration(singlePersonLeft, AppLanguage.ODIA)
        )

        val twoPersonsLeft = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.85f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.LEFT, dummyBox)
        )
        val resultTwo = NarrationLocalizer.synthesizeVisionNarration(twoPersonsLeft, AppLanguage.ODIA)
        assertNotNull(resultTwo)
        assertEquals("ସାମ୍ନା ରେ କିଛି ଜଣ ବ୍ୟକ୍ତି ଅଛନ୍ତି ।", resultTwo)

        val twoPersonsSplitAcrossPositions = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.85f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.RIGHT, dummyBox)
        )
        assertEquals(
            "ସାମ୍ନା ରେ କିଛି ଜଣ ବ୍ୟକ୍ତି ଅଛନ୍ତି ।",
            NarrationLocalizer.synthesizeVisionNarration(twoPersonsSplitAcrossPositions, AppLanguage.ODIA)
        )
    }

    // 2. English person narration returns English
    @Test
    fun test2_englishPersonNarration_returnsEnglish() {
        val singlePersonAhead = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultSingle = NarrationLocalizer.synthesizeVisionNarration(singlePersonAhead, AppLanguage.ENGLISH)
        assertEquals("There is one person ahead.", resultSingle)

        val twoPersonsLeft = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.85f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.LEFT, dummyBox)
        )
        val resultTwo = NarrationLocalizer.synthesizeVisionNarration(twoPersonsLeft, AppLanguage.ENGLISH)
        assertEquals("There are two people on your left.", resultTwo)
    }

    // 3. Odia vehicle narration
    @Test
    fun test3_odiaVehicleNarration() {
        val singleVehicleRight = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.RIGHT, dummyBox)
        )
        val resultSingle = NarrationLocalizer.synthesizeVisionNarration(singleVehicleRight, AppLanguage.ODIA)
        assertNotNull(resultSingle)
        assertEquals("ଆପଣଙ୍କ ଡାହାଣ ପାଖରେ ଗୋଟିଏ କାର୍ ଅଛି।", resultSingle)

        val twoVehiclesAhead = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.MOTORCYCLE), "motorcycle", 0.85f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultTwo = NarrationLocalizer.synthesizeVisionNarration(twoVehiclesAhead, AppLanguage.ODIA)
        assertNotNull(resultTwo)
        assertEquals("ଆଗରେ ଦୁଇଟି ଗାଡ଼ି ଅଛି।", resultTwo)
    }

    // 4. English vehicle narration
    @Test
    fun test4_englishVehicleNarration() {
        val singleVehicleRight = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.RIGHT, dummyBox)
        )
        val resultSingle = NarrationLocalizer.synthesizeVisionNarration(singleVehicleRight, AppLanguage.ENGLISH)
        assertEquals("There is one car on your right.", resultSingle)

        val mixedVehiclesAhead = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.BUS), "bus", 0.85f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultMixed = NarrationLocalizer.synthesizeVisionNarration(mixedVehiclesAhead, AppLanguage.ENGLISH)
        assertEquals("There are two vehicles ahead.", resultMixed)
    }

    // 5. Odia directional narration
    @Test
    fun test5_odiaDirectionalNarration() {
        assertEquals("ଆଗରେ", NarrationLocalizer.formatDirection(ObjectPosition.CENTRE, AppLanguage.ODIA))
        assertEquals("ଆପଣଙ୍କ ବାମ ପାଖରେ", NarrationLocalizer.formatDirection(ObjectPosition.LEFT, AppLanguage.ODIA))
        assertEquals("ଆପଣଙ୍କ ଡାହାଣ ପାଖରେ", NarrationLocalizer.formatDirection(ObjectPosition.RIGHT, AppLanguage.ODIA))

        assertEquals("ahead", NarrationLocalizer.formatDirection(ObjectPosition.CENTRE, AppLanguage.ENGLISH))
        assertEquals("on your left", NarrationLocalizer.formatDirection(ObjectPosition.LEFT, AppLanguage.ENGLISH))
        assertEquals("on your right", NarrationLocalizer.formatDirection(ObjectPosition.RIGHT, AppLanguage.ENGLISH))
    }

    // 6. Odia obstacle narration
    @Test
    fun test6_odiaObstacleNarration() {
        val chairAhead = listOf(
            DetectedObject(DetectionCategory.Other, "chair", 0.9f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultChair = NarrationLocalizer.synthesizeVisionNarration(chairAhead, AppLanguage.ODIA)
        assertEquals("ଆଗରେ ଗୋଟିଏ ଚେୟାର୍ ଅଛି।", resultChair)

        val genericObstacle = listOf(
            DetectedObject(DetectionCategory.HazardousObstacle, "obstacle", 0.85f, ObjectPosition.CENTRE, dummyBox)
        )
        val resultGeneric = NarrationLocalizer.synthesizeVisionNarration(genericObstacle, AppLanguage.ODIA)
        assertEquals("ଆଗରେ ଏକ ବାଧା ଅଛି।", resultGeneric)
    }

    // 7. Odia location narration
    @Test
    fun test7_odiaLocationNarration() {
        val locWithPlace = NarrationLocalizer.formatLocationOnly("Sarang, Odisha", AppLanguage.ODIA)
        assertEquals("ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି।", locWithPlace)

        val locUnavailable = NarrationLocalizer.formatLocationOnly(null, AppLanguage.ODIA)
        assertEquals("ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଉପଲବ୍ଧ ନାହିଁ।", locUnavailable)
    }

    // 8. Odia distance narration
    @Test
    fun test8_odiaDistanceNarration() {
        // Distance < 50m
        val atHome = NarrationLocalizer.formatDistanceFromHomeSentence(30f, AppLanguage.ODIA)
        assertEquals("ଆପଣ ଏବେ ଆପଣଙ୍କ ଘରେ ଅଛନ୍ତି।", atHome)

        // Distance < 1000m (e.g. 500m)
        val metres500 = NarrationLocalizer.formatDistanceFromHomeSentence(500f, AppLanguage.ODIA)
        assertEquals("ଆପଣଙ୍କ ଘର ଏଠାରୁ ୫୦୦ ମିଟର ଦୂରରେ ଅଛି।", metres500)

        // Distance >= 1000m (e.g. 12000m -> 12 km)
        val km12 = NarrationLocalizer.formatDistanceFromHomeSentence(12000f, AppLanguage.ODIA)
        assertEquals("ଆପଣଙ୍କ ଘର ଏଠାରୁ ପ୍ରାୟ ୧୨ କିଲୋମିଟର ଦୂରରେ ଅଛି।", km12)

        // Combined with place name:
        val combined = NarrationLocalizer.formatLocationWithDistance("Sarang, Odisha", 500f, AppLanguage.ODIA)
        assertEquals("ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି, ଏବଂ ଆପଣଙ୍କ ଘର ଏଠାରୁ ୫୦୦ ମିଟର ଦୂରରେ ଅଛି।", combined)
    }

    // 9. Odia weather narration
    @Test
    fun test9_odiaWeatherNarration() {
        val forecast = sampleForecast(temp = 28.0, code = 0)
        val general = NarrationLocalizer.synthesizeGeneralWeather(forecast, "Sarang", AppLanguage.ODIA)
        assertTrue(general.contains("Sarang ରେ ବର୍ତ୍ତମାନ ତାପମାତ୍ରା ୨୮ ଡିଗ୍ରୀ ସେଲସିୟସ୍ ଏବଂ ପରିଷ୍କାର ଆକାଶ ଅଛି।"))

        val rainForecast = sampleForecast(isRainingNow = true)
        val rainSpeech = NarrationLocalizer.synthesizeRainOrUmbrella(rainForecast, "Sarang", isUmbrellaQuestion = true, language = AppLanguage.ODIA)
        assertEquals("ହଁ, ବର୍ତ୍ତମାନ Sarang ରେ ବର୍ଷା ହେଉଛି। ଆପଣଙ୍କୁ ନିଶ୍ଚିତ ଭାବରେ ଛତା ଦରକାର ହେବ।", rainSpeech)
    }

    // 10. Odia temperature narration
    @Test
    fun test10_odiaTemperatureNarration() {
        assertEquals("୨୮", NarrationLocalizer.toOdiaDigits(28))
        assertEquals("୩୫", NarrationLocalizer.toOdiaDigits(35))
        assertEquals("୧୦୦", NarrationLocalizer.toOdiaDigits(100))

        val forecastHot = sampleForecast(temp = 36.0, apparent = 40.0)
        val speechHot = NarrationLocalizer.synthesizeGeneralWeather(forecastHot, null, AppLanguage.ODIA)
        assertTrue(speechHot.contains("୩୬ ଡିଗ୍ରୀ ସେଲସିୟସ୍"))
        assertTrue(speechHot.contains("ବାହାରେ ବହୁତ ଗରମ ଅଛି"))
    }

    // 11. Odia battery narration
    @Test
    fun test11_odiaBatteryNarration() {
        val batt80 = NarrationLocalizer.formatSpokenBattery(80, isCharging = false, language = AppLanguage.ODIA)
        assertEquals("ଆପଣଙ୍କ ଫୋନରେ ୮୦ ପ୍ରତିଶତ ବ୍ୟାଟେରୀ ଅଛି।", batt80)

        val batt80Charging = NarrationLocalizer.formatSpokenBattery(80, isCharging = true, language = AppLanguage.ODIA)
        assertEquals("ଆପଣଙ୍କ ଫୋନରେ ୮୦ ପ୍ରତିଶତ ବ୍ୟାଟେରୀ ଅଛି ଏବଂ ଏହା ଚାର୍ଜ ହେଉଛି।", batt80Charging)

        val battNull = NarrationLocalizer.formatSpokenBattery(null, isCharging = false, language = AppLanguage.ODIA)
        assertEquals("ବ୍ୟାଟେରୀ ସ୍ଥିତି ବର୍ତ୍ତମାନ ଉପଲବ୍ଧ ନାହିଁ।", battNull)
    }

    // 12. Odia time narration
    @Test
    fun test12_odiaTimeNarration() {
        val timeSpeech = NarrationLocalizer.formatSpokenTime("7:30 PM", AppLanguage.ODIA)
        assertEquals("ବର୍ତ୍ତମାନ ସମୟ ସନ୍ଧ୍ୟା ସାତଟା, ୩୦।", timeSpeech)

        val dateSpeech = NarrationLocalizer.formatSpokenDate(LocalDate.of(2026, 11, 29), AppLanguage.ODIA)
        assertTrue(dateSpeech.startsWith("ଆଜି ରବିବାର, ନଭେମ୍ବର ୨୯, ୨୦୨୬।"))
    }

    // 13. English equivalents
    @Test
    fun test13_englishEquivalents() {
        assertEquals("You are currently in Sarang.", NarrationLocalizer.formatLocationOnly("Sarang", AppLanguage.ENGLISH))
        assertEquals("Your home is approximately 500 metres away.", NarrationLocalizer.formatDistanceFromHomeSentence(500f, AppLanguage.ENGLISH))
        assertEquals("Your home is approximately 12 kilometres away.", NarrationLocalizer.formatDistanceFromHomeSentence(12000f, AppLanguage.ENGLISH))
        assertEquals("Your phone battery is at 80 percent.", NarrationLocalizer.formatSpokenBattery(80, isCharging = false, AppLanguage.ENGLISH))
        assertEquals("The time is 7:30 PM.", NarrationLocalizer.formatSpokenTime("7:30 PM", AppLanguage.ENGLISH))
    }

    // 14. Language switching changes subsequent generated sentences
    @Test
    fun test14_languageSwitching_changesSubsequentGeneratedSentences() {
        val detections = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.CENTRE, dummyBox)
        )
        // ODIA
        val odiaResult = DetectionSentenceSynthesizer.synthesize(detections, AppLanguage.ODIA)
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", odiaResult)

        // Switch to ENGLISH
        val englishResult = DetectionSentenceSynthesizer.synthesize(detections, AppLanguage.ENGLISH)
        assertEquals("There is one person ahead.", englishResult)

        // Switch back to ODIA
        val odiaResult2 = DetectionSentenceSynthesizer.synthesize(detections, AppLanguage.ODIA)
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", odiaResult2)
    }

    // 15. Existing speech priority and preemption preserved
    @Test
    fun test15_speechPriorityAndPreemptionPreserved() {
        val person = DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.CENTRE, dummyBox)
        val obstacle = DetectedObject(DetectionCategory.Other, "chair", 0.85f, ObjectPosition.CENTRE, dummyBox)

        val priorityPerson = AlertPriority.fromDetections(listOf(person))
        assertEquals(AlertPriority.CRITICAL, priorityPerson)

        val priorityObstacle = AlertPriority.fromDetections(listOf(obstacle))
        assertEquals(AlertPriority.HIGH, priorityObstacle)

        // CRITICAL level (4) > HIGH level (3)
        assertTrue(AlertPriority.CRITICAL.level > AlertPriority.HIGH.level)
    }

    // 16. Existing Smart Narration Filter tests still pass
    @Test
    fun test16_smartNarrationFilterIntegration() {
        // Everyday objects are filtered out (produce null narration) in both languages
        val silentObjects = listOf(
            DetectedObject(DetectionCategory.Other, "bottle", 0.9f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "cup", 0.9f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "laptop", 0.9f, ObjectPosition.CENTRE, dummyBox)
        )
        assertNull(DetectionSentenceSynthesizer.synthesize(silentObjects, AppLanguage.ODIA))
        assertNull(DetectionSentenceSynthesizer.synthesize(silentObjects, AppLanguage.ENGLISH))

        // Side obstacles (chair on left or right) are ignored
        val sideObstacles = listOf(
            DetectedObject(DetectionCategory.Other, "chair", 0.9f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "chair", 0.9f, ObjectPosition.RIGHT, dummyBox)
        )
        assertNull(DetectionSentenceSynthesizer.synthesize(sideObstacles, AppLanguage.ODIA))
        assertNull(DetectionSentenceSynthesizer.synthesize(sideObstacles, AppLanguage.ENGLISH))
    }

    // 17. Long-press announcement order and Odia weather phrases
    @Test
    fun test17_longPressAnnouncementIncludesWeatherInExactOrder() {
        val clearForecast = sampleForecast(temp = 28.0, code = 0)
        val odiaAnnouncement = NarrationLocalizer.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha",
            distanceMetres = 500f,
            hasSavedHome = true,
            formattedTime = "7:30 PM",
            language = AppLanguage.ODIA,
            weatherForecast = clearForecast
        )

        val expectedOdia = "ବର୍ତ୍ତମାନ ସମୟ ସନ୍ଧ୍ୟା ସାତଟା, ୩୦। ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି। ଆପଣଙ୍କ ଘର ଏଠାରୁ ୫୦୦ ମିଟର ଦୂରରେ ଅଛି। ଆଜି ଆକାଶ ନୀଳ ଅଛି। ବର୍ତ୍ତମାନ ତାପମାତ୍ରା ୨୮ ଡିଗ୍ରୀ ସେଲସିୟସ୍ ଅଛି।"
        assertEquals(expectedOdia, odiaAnnouncement)

        // Verify order: Time -> Location -> Distance -> Weather
        val timeIdx = odiaAnnouncement.indexOf("ବର୍ତ୍ତମାନ ସମୟ")
        val locIdx = odiaAnnouncement.indexOf("ଆପଣ ଏବେ Sarang, Odisha")
        val distIdx = odiaAnnouncement.indexOf("ଆପଣଙ୍କ ଘର ଏଠାରୁ")
        val weatherIdx = odiaAnnouncement.indexOf("ଆଜି ଆକାଶ ନୀଳ ଅଛି।")
        assertTrue(timeIdx in 0 until locIdx)
        assertTrue(locIdx < distIdx)
        assertTrue(distIdx < weatherIdx)

        // English equivalent order
        val enAnnouncement = NarrationLocalizer.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha",
            distanceMetres = 500f,
            hasSavedHome = true,
            formattedTime = "7:30 PM",
            language = AppLanguage.ENGLISH,
            weatherForecast = clearForecast
        )
        assertEquals(
            "The time is 7:30 PM. You are at Sarang, Odisha. You are 500 metres away from home. Currently it is 28 degrees Celsius with clear skies.",
            enAnnouncement
        )
    }

    // 18. Predefined Odia weather phrases for Cloudy, Clear, Rain, and Missing weather
    @Test
    fun test18_longPressPredefinedOdiaWeatherPhrasesAndMissingFallback() {
        assertEquals("ଆଜି ଆକାଶ ନୀଳ ଅଛି।", NarrationLocalizer.describeLongPressWeatherPhrase(0, AppLanguage.ODIA))
        assertEquals("ଆଜି ଆକାଶ ମେଘୁଆ ଅଛି।", NarrationLocalizer.describeLongPressWeatherPhrase(2, AppLanguage.ODIA))
        assertEquals("ଆଜି ଆକାଶ ମେଘୁଆ ଅଛି।", NarrationLocalizer.describeLongPressWeatherPhrase(3, AppLanguage.ODIA))
        assertEquals("ବର୍ଷା ଆସୁଛି।", NarrationLocalizer.describeLongPressWeatherPhrase(61, AppLanguage.ODIA))
        assertEquals("ବର୍ଷା ଆସୁଛି।", NarrationLocalizer.describeLongPressWeatherPhrase(80, AppLanguage.ODIA))

        val missingWeatherAnnouncement = NarrationLocalizer.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha",
            distanceMetres = null,
            hasSavedHome = false,
            formattedTime = "8:00 AM",
            language = AppLanguage.ODIA,
            weatherForecast = null
        )
        assertEquals(
            "ବର୍ତ୍ତମାନ ସମୟ ସଖାଳ ଆଠଅଟା। ଆପଣ ଏବେ Sarang, Odisha ରେ ଅଛନ୍ତି। ବର୍ତ୍ତମାନ ପାଣିପାଗ ତଥ୍ୟ ଉପଲବ୍ଧ ନାହିଁ।",
            missingWeatherAnnouncement
        )
    }

    // 19. Simplified Odia & English Help Page checks (Odia/English headings + 6 English commands)
    @Test
    fun test19_simplifiedHelpPageListsOnlyApprovedSixEnglishCommands() {
        val odiaHelp = NarrationLocalizer.helpPrompt(AppLanguage.ODIA)
        assertTrue(odiaHelp.startsWith("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।"))
        assertTrue(odiaHelp.contains("• Change language."))
        assertTrue(odiaHelp.contains("• Rain today."))
        assertTrue(odiaHelp.contains("• Set home."))
        assertTrue(odiaHelp.contains("• Date."))
        assertTrue(odiaHelp.contains("• Camera."))
        assertTrue(odiaHelp.contains("• Help."))

        // Old long Odia command examples must not appear
        assertFalse(odiaHelp.contains("ଭାଷା ବଦଳାଅ"))
        assertFalse(odiaHelp.contains("ଆଜି ବର୍ଷା ହେବ କି"))
        assertFalse(odiaHelp.contains("ଏହି ସ୍ଥାନକୁ ମୋ ଘର"))
        assertFalse(odiaHelp.contains("ଆଜିର ତାରିଖ"))
        assertFalse(odiaHelp.contains("କ୍ୟାମେରା ଖୋଲନ୍ତୁ"))
        assertFalse(odiaHelp.contains("ସାହାଯ୍ୟ କର"))
        assertFalse(odiaHelp.contains("ମୁଁ ବର୍ତ୍ତମାନ କେଉଁଠି ଅଛି"))
        assertFalse(odiaHelp.contains("ପାଗ କେମିତି ଅଛି"))
        assertFalse(odiaHelp.contains("ମୋ ଘର କେତେ ଦୂର"))
        assertFalse(odiaHelp.contains("ଏବେ ସମୟ କେତେ"))
        assertFalse(odiaHelp.contains("ବ୍ୟାଟେରୀ ସ୍ଥିତି"))
        assertFalse(odiaHelp.contains("ନମସ୍କାର ନେଭ୍ ଏଆଇ"))

        val enHelp = NarrationLocalizer.helpPrompt(AppLanguage.ENGLISH)
        assertTrue(enHelp.startsWith("Available commands are:"))
        assertTrue(enHelp.contains("• Change language."))
        assertTrue(enHelp.contains("• Rain today."))
        assertTrue(enHelp.contains("• Set home."))
        assertTrue(enHelp.contains("• Date."))
        assertTrue(enHelp.contains("• Camera."))
        assertTrue(enHelp.contains("• Help."))

        assertFalse(enHelp.contains("Hello Nav AI"))
        assertFalse(enHelp.contains("Stop speaking"))
        assertFalse(enHelp.contains("Battery status"))
        assertFalse(enHelp.contains("What time is it?"))
        assertFalse(enHelp.contains("What is my current location?"))
        assertFalse(enHelp.contains("How far is my home?"))
    }

    // 20. Responses follow selected application language for Rain today and Date
    @Test
    fun test20_responsesFollowSelectedLanguageRegardlessOfEnglishCommandInput() {
        val rainForecast = sampleForecast(isRainingNow = true)
        val odiaWeather = NarrationLocalizer.synthesizeRainOrUmbrella(rainForecast, "Sarang", false, AppLanguage.ODIA)
        val englishWeather = NarrationLocalizer.synthesizeRainOrUmbrella(rainForecast, "Sarang", false, AppLanguage.ENGLISH)
        assertTrue(odiaWeather.contains("ବର୍ଷା ହେଉଛି"))
        assertTrue(englishWeather.contains("currently raining"))

        val date = LocalDate.of(2026, 12, 1)
        val odiaDate = NarrationLocalizer.formatSpokenDate(date, AppLanguage.ODIA)
        val englishDate = NarrationLocalizer.formatSpokenDate(date, AppLanguage.ENGLISH)
        assertTrue(odiaDate.contains("ମଙ୍ଗଳବାର"))
        assertTrue(englishDate.contains("Tuesday, December 1, 2026"))
    }

    // 21. Single shared localized source feeds both Welcome screen additions and spoken Help
    @Test
    fun test21_sharedWelcomeAndHelpInstructionsMatchInOdiaAndEnglish() {
        val expectedOdiaInstructions = listOf(
            "କ୍ୟାମେରା ନାଭିଗେସନ୍ ମୋଡ୍ ଚାଲୁ କିମ୍ବା ବନ୍ଦ କରିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ଦୁଇ ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ।",
            "କୌଣସି ବି ଇଂଲିସ୍ ଲେଖା ପଢ଼ିବା ପାଇଁ ସ୍କ୍ରିନ୍ ରେ ଚାରି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ଓ କ୍ୟାମେରା ସାମ୍ନାରେ ଦେଖାନ୍ତୁ।",
            "ଟେକ୍ସଟ୍ ରିଡିଂ ମୋଡ୍‌ରେ ପରବର୍ତ୍ତୀ ଲେଖା ସ୍କାନ୍ କରିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ଥରେ ଟ୍ୟାପ୍ କରନ୍ତୁ ଏବଂ ବାହାରିବା ପାଇଁ ଦୁଇ ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ।",
            "ଭଏସ୍ କମାଣ୍ଡ୍ ଚାଲୁ କରିବା ଏବଂ ଆପ୍ ବ୍ୟବହାର ବିଷୟରେ ଜାଣିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ତିନି ଥର ଟ୍ୟାପ୍ କରି 'Help' କୁହନ୍ତୁ।"
        )
        val expectedEnglishInstructions = listOf(
            "Double-tap the screen to activate or deactivate Camera Navigation mode.",
            "To read any English text, tap the screen four times and show the text in front of the camera.",
            "In Text Reading (OCR) mode, tap the screen once to scan the next text, and double-tap to exit OCR mode.",
            "Triple-tap the screen to activate voice commands, and say 'Help' to learn how to use NavAI."
        )

        assertEquals(expectedOdiaInstructions, NarrationLocalizer.additionalUsageInstructions(AppLanguage.ODIA))
        assertEquals(expectedEnglishInstructions, NarrationLocalizer.additionalUsageInstructions(AppLanguage.ENGLISH))

        // Existing welcome messages & command lists remain preserved and include the 4-tap OCR instruction
        assertTrue(NarrationLocalizer.WELCOME_DISPLAY_ODIA.startsWith("ନେଭ୍ ଏଆଇ କୁ ସ୍ୱାଗତ।"))
        val odiaWelcomeSpeech = NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA)
        assertTrue(odiaWelcomeSpeech.contains("ଭଏସ୍ କମାଣ୍ଡ ଦବା ପାଇଁ ଯେ କୌଣସି ସ୍ଥାନରେ ତିନି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ"))
        assertTrue(odiaWelcomeSpeech.contains(expectedOdiaInstructions[1]))
        val englishWelcomeSpeech = NarrationLocalizer.welcomeSpeech(AppLanguage.ENGLISH)
        assertTrue(englishWelcomeSpeech.startsWith("Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time."))
        assertTrue(englishWelcomeSpeech.contains(expectedEnglishInstructions[1]))

        assertTrue(NarrationLocalizer.HELP_RESPONSE_ODIA.startsWith("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।"))
        assertTrue(NarrationLocalizer.HELP_RESPONSE_ENGLISH.startsWith("Available commands are:"))

        // Spoken Help combines existing welcome instructions + shared additional instructions + 6 commands
        val odiaHelpSpeech = NarrationLocalizer.helpSpeech(AppLanguage.ODIA)
        assertTrue(odiaHelpSpeech.startsWith(odiaWelcomeSpeech))
        for (line in expectedOdiaInstructions) {
            assertTrue("Missing Odia instruction in helpSpeech: $line", odiaHelpSpeech.contains(line))
        }
        assertTrue(odiaHelpSpeech.contains("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା। Change language. Rain today ? Set home. Date. Camera. Help."))

        val englishHelpSpeech = NarrationLocalizer.helpSpeech(AppLanguage.ENGLISH)
        assertTrue(englishHelpSpeech.startsWith(englishWelcomeSpeech))
        for (line in expectedEnglishInstructions) {
            assertTrue("Missing English instruction in helpSpeech: $line", englishHelpSpeech.contains(line))
        }
        assertTrue(englishHelpSpeech.contains("Available commands are: Change language. Rain today ? Set home. Date. Camera. Help."))

        assertEquals("କୌଣସି ଲେଖା ମିଳିଲା ନାହିଁ।", NarrationLocalizer.ocrNoReadableTextMessage(AppLanguage.ODIA))
        assertEquals("No readable text found.", NarrationLocalizer.ocrNoReadableTextMessage(AppLanguage.ENGLISH))
    }
}
