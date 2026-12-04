package com.navai.app.command

import java.util.Locale

/**
 * Recognized voice command categories in NavAI.
 */
enum class OdiaCommand {
    CHANGE_LANGUAGE,
    RAIN_TODAY,
    SET_HOME,
    DATE,
    CAMERA,
    HELP
}

/**
 * Centralized offline voice command recognizer for NavAI.
 *
 * Recognizes the six short English voice commands regardless of whether the active
 * application response language is Odia or English:
 * - "Change language" -> CHANGE_LANGUAGE
 * - "Rain today"      -> RAIN_TODAY
 * - "Set home"        -> SET_HOME
 * - "Date"            -> DATE
 * - "Camera"          -> CAMERA
 * - "Help"            -> HELP
 *
 * Normalizes capitalization, punctuation, and whitespace, supports minor harmless
 * speech-recognition variations, matches whole-word sequences cleanly to avoid
 * false positives in unrelated conversation, and prioritizes more specific aliases.
 */
object OdiaCommandRecognizer {

    private data class AliasRule(
        val command: OdiaCommand,
        val rawAlias: String,
        val normalizedWords: List<String>,
        val wordCount: Int,
        val charLength: Int
    )

    private val rules: List<AliasRule>

    init {
        val rawDefinitions = listOf(
            // 1. CHANGE_LANGUAGE
            OdiaCommand.CHANGE_LANGUAGE to listOf(
                "change the language",
                "switch the language",
                "change language",
                "change languages",
                "switch language",
                "switch languages"
            ),

            // 2. RAIN_TODAY
            OdiaCommand.RAIN_TODAY to listOf(
                "is it going to rain today",
                "will it rain today",
                "is it raining today",
                "rain today",
                "raining today",
                "rain to day",
                "will it rain",
                "is it raining"
            ),

            // 3. SET_HOME
            OdiaCommand.SET_HOME to listOf(
                "set this location as my home",
                "set this as my home location",
                "set it as my home location",
                "set this as my home",
                "set it as my home",
                "set my home location",
                "save my home location",
                "set home location",
                "save home location",
                "set as home",
                "set my home",
                "set home",
                "save home"
            ),

            // 4. DATE
            OdiaCommand.DATE to listOf(
                "what is the date today",
                "what is todays date",
                "what is the date",
                "todays date",
                "current date",
                "date today",
                "date"
            ),

            // 5. CAMERA
            OdiaCommand.CAMERA to listOf(
                "camera navigation",
                "camera assistance",
                "open the camera",
                "start the camera",
                "open camera",
                "start camera",
                "camera"
            ),

            // 6. HELP
            OdiaCommand.HELP to listOf(
                "available commands",
                "show commands",
                "need help",
                "help me",
                "help"
            )
        )

        val builtRules = mutableListOf<AliasRule>()
        for ((cmd, aliases) in rawDefinitions) {
            for (alias in aliases) {
                val normalized = normalize(alias)
                val words = normalized.split(" ").filter { it.isNotBlank() }
                if (words.isNotEmpty()) {
                    builtRules.add(
                        AliasRule(
                            command = cmd,
                            rawAlias = alias,
                            normalizedWords = words,
                            wordCount = words.size,
                            charLength = normalized.length
                        )
                    )
                }
            }
        }

        // Specific command precedence: sort rules by wordCount descending, then charLength descending.
        rules = builtRules.sortedWith(
            compareByDescending<AliasRule> { it.wordCount }
                .thenByDescending { it.charLength }
        )
    }

    /**
     * Normalizes case, removes apostrophes, replaces punctuation and repeated spaces with single space.
     * Preserves letters, Unicode marks, and digits.
     */
    fun normalize(input: String): String {
        return input.lowercase(Locale.ROOT)
            .replace("'", "")
            .replace("’", "")
            .replace("`", "")
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Recognizes a voice command from user speech input.
     * Evaluates aliases in strict order of specificity.
     * Returns null if no recognized command alias matches.
     */
    fun recognize(input: String): OdiaCommand? {
        val normalized = normalize(input)
        if (normalized.isBlank()) return null

        val inputWords = normalized.split(" ").filter { it.isNotBlank() }
        if (inputWords.isEmpty()) return null

        for (rule in rules) {
            if (rule.wordCount == 1) {
                if (inputWords == rule.normalizedWords) {
                    return rule.command
                }
            } else if (containsConsecutiveWords(inputWords, rule.normalizedWords)) {
                return rule.command
            }
        }

        return null
    }

    /**
     * Maps recognized [OdiaCommand] to [CommandType].
     */
    fun toCommandType(command: OdiaCommand): CommandType = when (command) {
        OdiaCommand.CHANGE_LANGUAGE -> CommandType.CHANGE_LANGUAGE
        OdiaCommand.RAIN_TODAY -> CommandType.WEATHER_RAIN
        OdiaCommand.SET_HOME -> CommandType.SET_HOME_LOCATION
        OdiaCommand.DATE -> CommandType.TELL_DATE
        OdiaCommand.CAMERA -> CommandType.OPEN_CAMERA
        OdiaCommand.HELP -> CommandType.HELP
    }

    /**
     * Checks if [sublist] appears as a contiguous sequence in [target].
     * Prevents partial word matching (e.g. "update" will not match "date").
     */
    private fun containsConsecutiveWords(target: List<String>, sublist: List<String>): Boolean {
        if (sublist.isEmpty() || target.size < sublist.size) return false
        val maxStart = target.size - sublist.size
        for (i in 0..maxStart) {
            var match = true
            for (j in sublist.indices) {
                if (target[i + j] != sublist[j]) {
                    match = false
                    break
                }
            }
            if (match) return true
        }
        return false
    }
}
