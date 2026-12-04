package com.navai.app.command

import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.system.SystemInfoProvider

/**
 * Types of local voice commands supported in NavAI.
 * Retains only the 6 user-facing command categories plus internal CONFIRM/CANCEL
 * for SET_HOME replacement confirmation and UNKNOWN fallback.
 */
enum class CommandType {
    CHANGE_LANGUAGE,
    WEATHER_RAIN,
    SET_HOME_LOCATION,
    TELL_DATE,
    OPEN_CAMERA,
    HELP,
    CONFIRM,
    CANCEL,
    UNKNOWN
}

/**
 * Result of interpreting a voice command.
 */
data class CommandResult(
    val commandType: CommandType,
    val spokenResponse: String,
    val displayResponse: String,
    val shouldStopSpeaking: Boolean = false
)

/**
 * Handles interpretation and local execution of the simplified NavAI voice commands.
 * Command recognition is always English-based regardless of the selected response language.
 */
class VoiceCommandHandler(
    private val systemInfoProvider: SystemInfoProvider
) {

    /**
     * Evaluates a ranked list of SpeechRecognizer hypotheses.
     * Prefers the top hypothesis when it resolves to a recognized command; otherwise
     * checks alternative hypotheses in order before falling back to UNKNOWN.
     */
    fun handleCommandCandidates(candidates: List<String>): Pair<String, CommandResult> {
        val cleaned = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) {
            return "" to handleCommand("")
        }
        val primary = cleaned.first()
        val primaryResult = handleCommand(primary)
        if (primaryResult.commandType != CommandType.UNKNOWN) {
            return primary to primaryResult
        }
        for (alt in cleaned.drop(1)) {
            val altResult = handleCommand(alt)
            if (altResult.commandType != CommandType.UNKNOWN) {
                return alt to altResult
            }
        }
        return primary to primaryResult
    }

    /**
     * Parses the recognized text and produces a spoken and displayed response.
     */
    fun handleCommand(input: String, language: AppLanguage = AppLanguage.ENGLISH): CommandResult {
        val normalized = OdiaCommandRecognizer.normalize(input)

        // 1. Check the 6 supported short English commands
        val recognizedCommand = OdiaCommandRecognizer.recognize(input)
        if (recognizedCommand != null) {
            val commandType = OdiaCommandRecognizer.toCommandType(recognizedCommand)
            return when (recognizedCommand) {
                OdiaCommand.CHANGE_LANGUAGE -> CommandResult(
                    commandType = commandType,
                    spokenResponse = "",
                    displayResponse = "Switching language..."
                )
                OdiaCommand.RAIN_TODAY -> CommandResult(
                    commandType = commandType,
                    spokenResponse = NarrationLocalizer.checkingWeather(language),
                    displayResponse = "Checking rain forecast..."
                )
                OdiaCommand.SET_HOME -> CommandResult(
                    commandType = commandType,
                    spokenResponse = "Setting your home location...",
                    displayResponse = "Saving home location..."
                )
                OdiaCommand.DATE -> {
                    val dateSpeech = systemInfoProvider.getSpokenDate()
                    val dateDisplay = systemInfoProvider.getFormattedDate()
                    CommandResult(
                        commandType = commandType,
                        spokenResponse = dateSpeech,
                        displayResponse = "Date: $dateDisplay"
                    )
                }
                OdiaCommand.CAMERA -> CommandResult(
                    commandType = commandType,
                    spokenResponse = "",
                    displayResponse = "Opening Camera Assistance..."
                )
                OdiaCommand.HELP -> {
                    CommandResult(
                        commandType = commandType,
                        spokenResponse = NarrationLocalizer.helpSpeech(language),
                        displayResponse = NarrationLocalizer.helpPrompt(language)
                    )
                }
            }
        }

        // 2. Internal confirmations & cancellations for SET_HOME replacement prompt
        if (normalized == "yes" ||
            normalized == "confirm" ||
            normalized == "yes confirm" ||
            normalized == "yes please" ||
            normalized == "yes replace" ||
            normalized == "sure" ||
            normalized == "proceed"
        ) {
            return CommandResult(
                commandType = CommandType.CONFIRM,
                spokenResponse = "Confirmed.",
                displayResponse = "Confirmed."
            )
        }

        if (normalized == "no" ||
            normalized == "cancel" ||
            normalized == "never mind" ||
            normalized == "dont" ||
            normalized == "do not"
        ) {
            return CommandResult(
                commandType = CommandType.CANCEL,
                spokenResponse = "Cancelled.",
                displayResponse = "Cancelled."
            )
        }

        // 3. Unrecognized command fallback
        val fallbackSpeech = "I heard '$input'. I do not recognize that command yet. Say 'Help' to hear available commands."
        val fallbackDisplay = "Unrecognized command: \"$input\"\nSay 'Help' for guidance."
        return CommandResult(
            commandType = CommandType.UNKNOWN,
            spokenResponse = fallbackSpeech,
            displayResponse = fallbackDisplay
        )
    }
}
