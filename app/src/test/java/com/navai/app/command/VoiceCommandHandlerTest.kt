package com.navai.app.command

import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.speech.TtsManager
import com.navai.app.system.SystemInfoProvider
import com.navai.app.system.SystemStatusInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VoiceCommandHandlerTest {

    private lateinit var fakeSystemInfoProvider: SystemInfoProvider
    private lateinit var handler: VoiceCommandHandler

    @Before
    fun setup() {
        fakeSystemInfoProvider = object : SystemInfoProvider {
            override fun getSystemStatus(): SystemStatusInfo {
                return SystemStatusInfo(
                    formattedTime = "8:45 PM",
                    batteryPercent = 75,
                    isCharging = false,
                    spokenSummary = "The current time is 8:45 PM.\nYour battery level is 75 percent.",
                    displaySummary = "Time: 8:45 PM\nBattery: 75%"
                )
            }

            override fun getFormattedTime(): String = "8:45 PM"
            override fun getSpokenTime(): String = "The current time is 8:45 PM."
            override fun getSpokenBattery(): String = "Your battery level is 75 percent."
            override fun getFormattedDate(): String = "Saturday, November 21, 2026"
            override fun getSpokenDate(): String = "Today is Saturday, November 21, 2026."
        }
        handler = VoiceCommandHandler(fakeSystemInfoProvider)
    }

    @Test
    fun testHelloAndStopSpeakingCommandsAreRemoved() {
        assertFalse(CommandType.entries.any { it.name == "HELLO" || it.name == "STOP_SPEAKING" })

        val helloResult = handler.handleCommand("Hello NavAI")
        assertEquals(CommandType.UNKNOWN, helloResult.commandType)

        val stopResult = handler.handleCommand("Stop speaking")
        assertEquals(CommandType.UNKNOWN, stopResult.commandType)
        assertFalse(stopResult.shouldStopSpeaking)
    }

    @Test
    fun testChangeLanguageCommand() {
        val r1 = handler.handleCommand("Change language")
        assertEquals(CommandType.CHANGE_LANGUAGE, r1.commandType)

        val r2 = handler.handleCommand("switch language")
        assertEquals(CommandType.CHANGE_LANGUAGE, r2.commandType)
    }

    @Test
    fun testRainTodayCommand() {
        val r1 = handler.handleCommand("Rain today")
        assertEquals(CommandType.WEATHER_RAIN, r1.commandType)

        val r2 = handler.handleCommand("Will it rain today?")
        assertEquals(CommandType.WEATHER_RAIN, r2.commandType)
    }

    @Test
    fun testSetHomeLocationCommand() {
        val r1 = handler.handleCommand("Set home")
        assertEquals(CommandType.SET_HOME_LOCATION, r1.commandType)

        val r2 = handler.handleCommand("Set this location as my home.")
        assertEquals(CommandType.SET_HOME_LOCATION, r2.commandType)
    }

    @Test
    fun testTellDateCommand() {
        val result = handler.handleCommand("Date")
        assertEquals(CommandType.TELL_DATE, result.commandType)
        assertTrue(result.spokenResponse.contains("November 21, 2026"))
        assertEquals("Date: Saturday, November 21, 2026", result.displayResponse)

        val result2 = handler.handleCommand("What is today's date?")
        assertEquals(CommandType.TELL_DATE, result2.commandType)
    }

    @Test
    fun testOpenCameraCommand() {
        val result = handler.handleCommand("Camera")
        assertEquals(CommandType.OPEN_CAMERA, result.commandType)
        assertEquals("Opening Camera Assistance...", result.displayResponse)

        val r2 = handler.handleCommand("Open camera")
        assertEquals(CommandType.OPEN_CAMERA, r2.commandType)
    }

    @Test
    fun testHelpCommandDisplaysAndSpeaksNewHelpContentInSelectedLanguage() {
        // Odia selected: existing welcome + shared usage instructions + Odia heading + 6 English commands
        val odiaHelp = handler.handleCommand("Help", AppLanguage.ODIA)
        assertEquals(CommandType.HELP, odiaHelp.commandType)
        assertEquals(NarrationLocalizer.HELP_RESPONSE_ODIA, odiaHelp.displayResponse)
        assertEquals(NarrationLocalizer.helpSpeech(AppLanguage.ODIA), odiaHelp.spokenResponse)
        assertTrue(odiaHelp.spokenResponse.startsWith(NarrationLocalizer.welcomeSpeech(AppLanguage.ODIA)))
        for (instruction in NarrationLocalizer.additionalUsageInstructions(AppLanguage.ODIA)) {
            assertTrue(odiaHelp.spokenResponse.contains(instruction))
        }
        assertTrue(odiaHelp.spokenResponse.contains("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା। Change language. Rain today ? Set home. Date. Camera. Help."))

        // Verify mixed-language segmentation for Odia help speech keeps Odia text in ODIA and English commands in ENGLISH
        val announcement = NarrationLocalizer.toSpokenAnnouncement(odiaHelp.spokenResponse, AppLanguage.ODIA)
        assertEquals(odiaHelp.spokenResponse, announcement.fullText)
        assertTrue(announcement.segments.any { it.language == AppLanguage.ODIA && it.text.contains("କ୍ୟାମେରା ନାଭିଗେସନ୍ ମୋଡ୍") })
        assertTrue(announcement.segments.any { it.language == AppLanguage.ODIA && it.text.contains("ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।") })
        assertEquals(AppLanguage.ENGLISH, announcement.segments.last().language)
        assertEquals("Change language. Rain today ? Set home. Date. Camera. Help.", announcement.segments.last().text)

        // English selected: existing welcome + shared usage instructions + English heading + 6 English commands
        val englishHelp = handler.handleCommand("Help", AppLanguage.ENGLISH)
        assertEquals(CommandType.HELP, englishHelp.commandType)
        assertEquals(NarrationLocalizer.HELP_RESPONSE_ENGLISH, englishHelp.displayResponse)
        assertEquals(NarrationLocalizer.helpSpeech(AppLanguage.ENGLISH), englishHelp.spokenResponse)
        assertTrue(englishHelp.spokenResponse.startsWith(NarrationLocalizer.welcomeSpeech(AppLanguage.ENGLISH)))
        for (instruction in NarrationLocalizer.additionalUsageInstructions(AppLanguage.ENGLISH)) {
            assertTrue(englishHelp.spokenResponse.contains(instruction))
        }
        assertTrue(
            englishHelp.spokenResponse.endsWith(
                "Available commands are: Change language. Rain today ? Set home. Date. Camera. Help."
            )
        )
    }

    @Test
    fun testConfirmAndCancelCommandsForHomeReplacement() {
        assertEquals(CommandType.CONFIRM, handler.handleCommand("yes").commandType)
        assertEquals(CommandType.CONFIRM, handler.handleCommand("confirm").commandType)

        assertEquals(CommandType.CANCEL, handler.handleCommand("no").commandType)
        assertEquals(CommandType.CANCEL, handler.handleCommand("cancel").commandType)
    }

    @Test
    fun testRemovedAndLongOdiaCommandsReturnUnknown() {
        val removed = listOf(
            "What time is it?",
            "What is my current location?",
            "How far is my home?",
            "What's the weather?",
            "What is my battery percentage?",
            "Tell me time and battery",
            "ଆଜି ବର୍ଷା ହେବ କି",
            "ଭାଷା ବଦଳାଅ",
            "Play music"
        )
        for (phrase in removed) {
            val res = handler.handleCommand(phrase)
            assertEquals("Expected UNKNOWN for '$phrase'", CommandType.UNKNOWN, res.commandType)
            assertFalse(res.shouldStopSpeaking)
        }
    }

    @Test
    fun testTtsManager_pronunciationFormatter() {
        val spoken = TtsManager.formatPronunciation("Welcome to NavAI. Double-tap to start NavAI.")
        assertEquals("Welcome to Nav AI. Double-tap to start Nav AI.", spoken)

        val alreadyFormatted = TtsManager.formatPronunciation("Welcome to Nav AI.")
        assertEquals("Welcome to Nav AI.", alreadyFormatted)
    }
}
