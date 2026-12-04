package com.navai.app.command

import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.speech.SpeechRecognizerManager
import com.navai.app.storage.OfflineStorage
import com.navai.app.storage.StoredDistance
import com.navai.app.storage.StoredLocation
import com.navai.app.storage.StoredWeather
import com.navai.app.system.SystemInfoProvider
import com.navai.app.system.SystemStatusInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for short English voice command recognition, recognition-language
 * separation from Odia/English response language, updated help page content, and
 * removal of obsolete Odia/Hello/Stop-speaking command matching.
 */
class OdiaCommandRecognizerTest {

    private lateinit var fakeSystemInfoProvider: SystemInfoProvider
    private lateinit var voiceHandler: VoiceCommandHandler

    @Before
    fun setup() {
        fakeSystemInfoProvider = object : SystemInfoProvider {
            override fun getSystemStatus(): SystemStatusInfo = SystemStatusInfo(
                formattedTime = "10:30 AM",
                batteryPercent = 85,
                isCharging = false,
                spokenSummary = "The current time is 10:30 AM.\nYour battery level is 85 percent.",
                displaySummary = "Time: 10:30 AM\nBattery: 85%"
            )

            override fun getFormattedTime(): String = "10:30 AM"
            override fun getSpokenTime(): String = "The current time is 10:30 AM."
            override fun getSpokenBattery(): String = "Your battery level is 85 percent."
            override fun getFormattedDate(): String = "Tuesday, December 1, 2026"
            override fun getSpokenDate(): String = "Today is Tuesday, December 1, 2026."
        }
        voiceHandler = VoiceCommandHandler(fakeSystemInfoProvider)
    }

    @Test
    fun testOnlySixUserFacingCommandsExist() {
        val expected = setOf(
            OdiaCommand.CHANGE_LANGUAGE,
            OdiaCommand.RAIN_TODAY,
            OdiaCommand.SET_HOME,
            OdiaCommand.DATE,
            OdiaCommand.CAMERA,
            OdiaCommand.HELP
        )
        assertEquals(expected, OdiaCommand.entries.toSet())
    }

    @Test
    fun testAllSixShortEnglishCommandsAndVariations() {
        // 1. Change language
        for (phrase in listOf("Change language", "change language.", "change the language", "switch language")) {
            assertEquals(OdiaCommand.CHANGE_LANGUAGE, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.CHANGE_LANGUAGE, voiceHandler.handleCommand(phrase).commandType)
        }

        // 2. Rain today
        for (phrase in listOf("Rain today", "rain today?", "will it rain today", "is it raining today", "rain to day")) {
            assertEquals(OdiaCommand.RAIN_TODAY, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.WEATHER_RAIN, voiceHandler.handleCommand(phrase).commandType)
        }

        // 3. Set home
        for (phrase in listOf("Set home", "set home.", "set my home", "set home location", "set this location as my home")) {
            assertEquals(OdiaCommand.SET_HOME, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.SET_HOME_LOCATION, voiceHandler.handleCommand(phrase).commandType)
        }

        // 4. Date
        for (phrase in listOf("Date", "date?", "today's date", "what is today's date", "what is the date")) {
            assertEquals(OdiaCommand.DATE, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.TELL_DATE, voiceHandler.handleCommand(phrase).commandType)
        }

        // 5. Camera
        for (phrase in listOf("Camera", "camera.", "open camera", "start camera", "camera navigation")) {
            assertEquals(OdiaCommand.CAMERA, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.OPEN_CAMERA, voiceHandler.handleCommand(phrase).commandType)
        }

        // 6. Help
        for (phrase in listOf("Help", "help!", "help me", "available commands")) {
            assertEquals(OdiaCommand.HELP, OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.HELP, voiceHandler.handleCommand(phrase).commandType)
        }
    }

    @Test
    fun testCasePunctuationAndWhitespaceNormalization() {
        assertEquals("change language", OdiaCommandRecognizer.normalize("   CHANGE   LANGUAGE!!  "))
        assertEquals("rain today", OdiaCommandRecognizer.normalize("  Rain   Today??? "))
        assertEquals("set home", OdiaCommandRecognizer.normalize("  Set   Home. "))
        assertEquals("todays date", OdiaCommandRecognizer.normalize("Today's Date?"))

        assertEquals(OdiaCommand.CHANGE_LANGUAGE, OdiaCommandRecognizer.recognize("  CHANGE   LANGUAGE! "))
        assertEquals(OdiaCommand.RAIN_TODAY, OdiaCommandRecognizer.recognize("  Rain   Today? "))
        assertEquals(OdiaCommand.SET_HOME, OdiaCommandRecognizer.recognize("  SET   HOME... "))
        assertEquals(OdiaCommand.DATE, OdiaCommandRecognizer.recognize("  DATE  "))
        assertEquals(OdiaCommand.CAMERA, OdiaCommandRecognizer.recognize("  CAMERA. "))
        assertEquals(OdiaCommand.HELP, OdiaCommandRecognizer.recognize("  HELP! "))
    }

    @Test
    fun testEnglishCommandsRecognizedRegardlessOfSelectedResponseLanguage() {
        val dummyContext = android.content.ContextWrapper(null)
        val manager = SpeechRecognizerManager(
            context = dummyContext,
            onResultReceived = {},
            onErrorReceived = { _, _ -> }
        )

        // Default is Odia, yet command recognition stays English ("en-IN")
        assertEquals(AppLanguage.ODIA, AppLanguage.DEFAULT)
        manager.setLanguage(AppLanguage.ODIA)
        val configWhenOdia = manager.buildRecognitionConfig()
        assertEquals("en-IN", configWhenOdia.languageTag)
        assertEquals("en-IN", configWhenOdia.languagePreference)
        assertFalse(configWhenOdia.onlyReturnLanguagePreference)
        assertEquals(
            listOf("Change language", "Rain today", "Set home", "Date", "Camera", "Help"),
            configWhenOdia.biasingStrings
        )

        // When English is selected, command recognition is also "en-IN"
        manager.setLanguage(AppLanguage.ENGLISH)
        val configWhenEnglish = manager.buildRecognitionConfig()
        assertEquals("en-IN", configWhenEnglish.languageTag)
        assertEquals("en-IN", configWhenEnglish.languagePreference)
        assertFalse(configWhenEnglish.onlyReturnLanguagePreference)

        // Recognizer returns same commands in both modes and Help responds in selected language
        assertEquals(OdiaCommand.RAIN_TODAY, OdiaCommandRecognizer.recognize("Rain today"))
        assertEquals(OdiaCommand.DATE, OdiaCommandRecognizer.recognize("Date"))

        val odiaHelpResult = voiceHandler.handleCommand("Help", AppLanguage.ODIA)
        assertEquals(CommandType.HELP, odiaHelpResult.commandType)
        assertTrue(odiaHelpResult.displayResponse.startsWith("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।"))
        assertEquals(NarrationLocalizer.helpSpeech(AppLanguage.ODIA), odiaHelpResult.spokenResponse)
        assertTrue(odiaHelpResult.spokenResponse.startsWith(NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA)))
        for (instruction in NarrationLocalizer.additionalUsageInstructions(AppLanguage.ODIA)) {
            assertTrue(odiaHelpResult.spokenResponse.contains(instruction))
        }
        assertTrue(odiaHelpResult.spokenResponse.contains("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।"))
        assertTrue(odiaHelpResult.spokenResponse.contains("Change language"))

        val englishHelpResult = voiceHandler.handleCommand("Help", AppLanguage.ENGLISH)
        assertEquals(CommandType.HELP, englishHelpResult.commandType)
        assertTrue(englishHelpResult.displayResponse.startsWith("Available commands are:"))
        assertEquals(NarrationLocalizer.helpSpeech(AppLanguage.ENGLISH), englishHelpResult.spokenResponse)
        assertTrue(englishHelpResult.spokenResponse.startsWith(NarrationLocalizer.welcomeSpeech(AppLanguage.ENGLISH)))
        for (instruction in NarrationLocalizer.additionalUsageInstructions(AppLanguage.ENGLISH)) {
            assertTrue(englishHelpResult.spokenResponse.contains(instruction))
        }
        assertTrue(englishHelpResult.spokenResponse.contains("Available commands are:"))
    }

    @Test
    fun testOldLongOdiaCommandsAndRemovedCommandsNoLongerMatch() {
        val obsoleteAndRemoved = listOf(
            "ଏହି ସ୍ଥାନକୁ ମୋ ଘର ଭାବରେ ସେଟ୍ କରନ୍ତୁ",
            "ଆଜି ବର୍ଷା ହେବ କି",
            "ଆଜିର ତାରିଖ କ’ଣ",
            "ଭାଷା ବଦଳାଅ",
            "କ୍ୟାମେରା ଖୋଲନ୍ତୁ",
            "ସାହାଯ୍ୟ କର",
            "aaji barsa heba ki",
            "aajira tarikha kana",
            "bhasha badala",
            "camera kholantu",
            "mote sahajya kara",
            "paga kemiti achi",
            "What time is it?",
            "What is my current location?",
            "How far is my home?",
            "What's the weather?",
            "Battery status",
            "Hello NavAI",
            "hi nav ai",
            "Stop speaking",
            "silence"
        )
        for (phrase in obsoleteAndRemoved) {
            assertNull("Obsolete/removed phrase must not match: $phrase", OdiaCommandRecognizer.recognize(phrase))
            assertEquals(
                "Obsolete/removed phrase must return UNKNOWN: $phrase",
                CommandType.UNKNOWN,
                voiceHandler.handleCommand(phrase).commandType
            )
        }
    }

    @Test
    fun testBroadUnrelatedPhrasesDoNotTriggerCommands() {
        val unrelated = listOf(
            "update my profile",
            "outdated candidate",
            "I saw rain on the train",
            "I am going home for homework",
            "she is a helpful cameraman",
            "what language do they speak",
            "random conversation about nothing"
        )
        for (phrase in unrelated) {
            assertNull("Unrelated phrase triggered a command: $phrase", OdiaCommandRecognizer.recognize(phrase))
            assertEquals(CommandType.UNKNOWN, voiceHandler.handleCommand(phrase).commandType)
        }
    }

    @Test
    fun testHelpPageExactOdiaAndEnglishContent() {
        val expectedOdia = """ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।

• Change language.
• Rain today.
• Set home.
• Date.
• Camera.
• Help."""

        val actualOdia = NarrationLocalizer.helpPrompt(AppLanguage.ODIA)
        assertEquals(expectedOdia, actualOdia)
        assertEquals(NarrationLocalizer.HELP_RESPONSE_ODIA, actualOdia)

        // Old long Odia command examples must not appear
        assertFalse(actualOdia.contains("ଏହି ସ୍ଥାନକୁ ମୋ ଘର"))
        assertFalse(actualOdia.contains("ଆଜି ବର୍ଷା ହେବ କି"))
        assertFalse(actualOdia.contains("ଆଜିର ତାରିଖ"))
        assertFalse(actualOdia.contains("ଭାଷା ବଦଳାଅ"))
        assertFalse(actualOdia.contains("କ୍ୟାମେରା ଖୋଲନ୍ତୁ"))
        assertFalse(actualOdia.contains("ସାହାଯ୍ୟ କର"))

        val expectedEnglish = """Available commands are:

• Change language.
• Rain today.
• Set home.
• Date.
• Camera.
• Help."""
        assertEquals(expectedEnglish, NarrationLocalizer.helpPrompt(AppLanguage.ENGLISH))
    }

    @Test
    fun testLanguageSwitchingAndPersistence() {
        assertEquals("Language changed to English.", NarrationLocalizer.languageChangedConfirmation(AppLanguage.ENGLISH))
        assertEquals("ଭାଷା ଓଡ଼ିଆକୁ ପରିବର୍ତ୍ତନ କରାଗଲା।", NarrationLocalizer.languageChangedConfirmation(AppLanguage.ODIA))

        class FakeOfflineStorage : OfflineStorage {
            private var lang: AppLanguage = AppLanguage.ODIA
            override fun getLanguage(): AppLanguage = lang
            override fun saveLanguage(language: AppLanguage): Boolean {
                lang = language
                return true
            }
            override fun getLocation(): StoredLocation? = null
            override fun saveLocation(location: StoredLocation): Boolean = true
            override fun getDistance(): StoredDistance? = null
            override fun saveDistance(distance: StoredDistance): Boolean = true
            override fun getWeather(): StoredWeather? = null
            override fun saveWeather(weather: StoredWeather): Boolean = true
            override fun clear(): Boolean = true
        }

        val storage = FakeOfflineStorage()
        assertEquals(AppLanguage.ODIA, storage.getLanguage())
        storage.saveLanguage(AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, storage.getLanguage())
        storage.saveLanguage(AppLanguage.ODIA)
        assertEquals(AppLanguage.ODIA, storage.getLanguage())
    }

    @Test
    fun testAlternativeHypothesesCandidateMatching() {
        val (matched, result) = voiceHandler.handleCommandCandidates(listOf("unrelated noise", "Rain today"))
        assertEquals("Rain today", matched)
        assertEquals(CommandType.WEATHER_RAIN, result.commandType)

        val (unknownText, unknownResult) = voiceHandler.handleCommandCandidates(listOf("cargo", "margo"))
        assertEquals("cargo", unknownText)
        assertEquals(CommandType.UNKNOWN, unknownResult.commandType)
    }

    @Test
    fun testWelcomeScreenTextRetained() {
        val expectedTripleTap = "ଭଏସ୍ କମାଣ୍ଡ ଦବା ପାଇଁ ଯେ କୌଣସି ସ୍ଥାନରେ ତିନି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ"
        val oldTripleTap = "ପ୍ରଶ୍ନ ପଚାରିବା ପାଇଁ"
        val expectedOcrOdia = "କୌଣସି ବି ଇଂଲିସ୍ ଲେଖା ପଢ଼ିବା ପାଇଁ ସ୍କ୍ରିନ୍ ରେ ଚାରି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ଓ କ୍ୟାମେରା ସାମ୍ନାରେ ଦେଖାନ୍ତୁ।"
        val expectedOcrEnglish = "To read any English text, tap the screen four times and show the text in front of the camera."

        val expectedDisplayOdia = "ନେଭ୍ ଏଆଇ କୁ ସ୍ୱାଗତ।\n\nକ୍ୟାମେରା ନେଭିଗେସନ୍ ପାଇଁ ଦୁଇଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ।\n\n$expectedTripleTap ।\n\nବର୍ତ୍ତମାନ ର ସ୍ଥାନ, ଘର ଠାରୁ ଦୂରତା ଏବଂ ସମୟ ଜାଣିବା ପାଇଁ , କିଛି ସମୟ ସ୍କ୍ରିନ୍ ରେ ଟ୍ୟାପ୍ କରି ରଖନ୍ତୁ।"
        val expectedSpeechOdia = "ନେଭ୍ ଏଆଇ କୁ ସ୍ୱାଗତ। କ୍ୟାମେରା ନେଭିଗେସନ୍ ପାଇଁ ଦୁଇଥର ଟ୍ୟାପ୍ କରନ୍ତୁ । $expectedTripleTap । ବର୍ତ୍ତମାନ ର ସ୍ଥାନ, ଘର ଠାରୁ ଦୂରତା ଏବଂ ସମୟ ଜାଣିବା ପାଇଁ , କିଛି ସମୟ ସ୍କ୍ରିନ୍ ରେ ଟ୍ୟାପ୍ କରି ରଖନ୍ତୁ। $expectedOcrOdia"

        assertEquals(expectedDisplayOdia, NarrationLocalizer.WELCOME_DISPLAY_ODIA)
        assertEquals(expectedSpeechOdia, NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA))
        assertFalse(NarrationLocalizer.WELCOME_DISPLAY_ODIA.contains(oldTripleTap))
        assertFalse(NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA).contains(oldTripleTap))
        assertEquals(
            "Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time. $expectedOcrEnglish",
            NarrationLocalizer.welcomeSpeech(AppLanguage.ENGLISH)
        )
    }
}
