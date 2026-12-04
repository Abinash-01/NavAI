package com.navai.app.localization

import com.navai.app.detector.AlertPriority
import com.navai.app.detector.DetectedObject
import com.navai.app.detector.DetectionCategory
import com.navai.app.detector.ObjectPosition
import com.navai.app.detector.SmartNarrationFilter
import com.navai.app.detector.VehicleType
import com.navai.app.language.AppLanguage
import com.navai.app.speech.SpeechSegment
import com.navai.app.speech.SpokenAnnouncement
import com.navai.app.weather.WeatherCodeInterpreter
import com.navai.app.weather.WeatherForecast
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Centralized offline localization and sentence synthesizer for NavAI.
 * Generates natural, fluent Odia (using native Odia script for Hear2Read TTS)
 * and clear English (for Google TTS / system default engine) based on the user's
 * active [AppLanguage].
 */
object NarrationLocalizer {

    private val ODIA_DIGITS = charArrayOf('୦', '୧', '୨', '୩', '୪', '୫', '୬', '୭', '୮', '୯')

    private val ENGLISH_BLOCK_REGEX = Regex(
        "[A-Za-z][A-Za-z0-9\\-'.?!]*(?:\\s*[,/\\-?!]?\\s*[A-Za-z0-9][A-Za-z0-9\\-'.?!]*)*"
    )

    // =========================================================================
    // Multilingual Speech Segmentation
    // =========================================================================

    /**
     * Converts raw announcement text into structured [SpokenAnnouncement] with sequential
     * [SpeechSegment]s.
     *
     * - When [language] is [AppLanguage.ENGLISH]: produces a single English segment.
     * - When [language] is [AppLanguage.ODIA]:
     *   - Pure Odia text produces a single Odia segment.
     *   - Mixed text (e.g. Odia sentence with English place name, acronym "NavAI", or technical words)
     *     is segmented into sequential Odia and English speech segments.
     */
    fun toSpokenAnnouncement(text: String, language: AppLanguage): SpokenAnnouncement {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return SpokenAnnouncement(listOf(SpeechSegment("", language)), "")
        }

        if (language == AppLanguage.ENGLISH) {
            return SpokenAnnouncement.single(trimmed, AppLanguage.ENGLISH)
        }

        // For ODIA:
        if (!trimmed.any { it in 'A'..'Z' || it in 'a'..'z' }) {
            return SpokenAnnouncement.single(trimmed, AppLanguage.ODIA)
        }

        return segmentMixedOdiaEnglish(trimmed)
    }

    /**
     * Parses an Odia announcement containing English proper nouns, places, acronyms, or terms
     * into sequential Odia and English [SpeechSegment]s.
     */
    fun segmentMixedOdiaEnglish(text: String): SpokenAnnouncement {
        val matches = ENGLISH_BLOCK_REGEX.findAll(text).toList()
        if (matches.isEmpty()) {
            return SpokenAnnouncement.single(text.trim(), AppLanguage.ODIA)
        }

        val segments = mutableListOf<SpeechSegment>()
        var currentIndex = 0

        for (match in matches) {
            if (match.range.first > currentIndex) {
                val odiaPart = text.substring(currentIndex, match.range.first).trim()
                if (odiaPart.isNotEmpty()) {
                    segments.add(SpeechSegment(odiaPart, AppLanguage.ODIA))
                }
            }
            val englishRaw = match.value.trim()
            if (englishRaw.isNotEmpty()) {
                val englishPart = if (englishRaw.equals("NavAI", ignoreCase = true)) {
                    "Nav AI"
                } else {
                    englishRaw
                }
                segments.add(SpeechSegment(englishPart, AppLanguage.ENGLISH))
            }
            currentIndex = match.range.last + 1
        }

        if (currentIndex < text.length) {
            val trailingOdia = text.substring(currentIndex).trim()
            if (trailingOdia.isNotEmpty()) {
                segments.add(SpeechSegment(trailingOdia, AppLanguage.ODIA))
            }
        }

        return SpokenAnnouncement(segments, text.trim())
    }

    // =========================================================================
    // Numeric and Digit Helpers
    // =========================================================================

    /**
     * Converts an integer or numeric string into Odia numerals (Unicode U+0B66 to U+0B6F).
     */
    fun toOdiaDigits(number: Int): String = toOdiaDigits(number.toString())

    fun toOdiaDigits(number: Long): String = toOdiaDigits(number.toString())

    fun toOdiaDigits(numberString: String): String {
        val sb = StringBuilder(numberString.length)
        for (ch in numberString) {
            if (ch in '0'..'9') {
                sb.append(ODIA_DIGITS[ch - '0'])
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Converts a person count into natural Odia counting phrasing.
     */
    fun countToOdiaPerson(count: Int): String = when (count) {
        1 -> "ଜଣେ"
        2 -> "ଦୁଇ ଜଣ"
        3 -> "ତିନି ଜଣ"
        4 -> "ଚାରି ଜଣ"
        5 -> "ପାଞ୍ଚ ଜଣ"
        6 -> "ଛଅ ଜଣ"
        7 -> "ସାତ ଜଣ"
        8 -> "ଆଠ ଜଣ"
        9 -> "ନଅ ଜଣ"
        10 -> "ଦଶ ଜଣ"
        else -> "${toOdiaDigits(count)} ଜଣ"
    }

    /**
     * Converts an object or vehicle count into natural Odia counting phrasing.
     */
    fun countToOdiaObject(count: Int): String = when (count) {
        1 -> "ଗୋଟିଏ"
        2 -> "ଦୁଇଟି"
        3 -> "ତିନୋଟି"
        4 -> "ଚାରୋଟି"
        5 -> "ପାଞ୍ଚୋଟି"
        6 -> "ଛଅଟି"
        7 -> "ସାତଟି"
        8 -> "ଆଠଟି"
        9 -> "ନଅଟି"
        10 -> "ଦଶଟି"
        else -> "${toOdiaDigits(count)}ଟି"
    }

    private fun countToEnglishWord(count: Int): String = when (count) {
        1 -> "one"
        2 -> "two"
        3 -> "three"
        4 -> "four"
        5 -> "five"
        6 -> "six"
        7 -> "seven"
        8 -> "eight"
        9 -> "nine"
        10 -> "ten"
        else -> count.toString()
    }

    // =========================================================================
    // Direction Phrases
    // =========================================================================

    fun formatDirection(position: ObjectPosition, language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> when (position) {
            ObjectPosition.CENTRE -> "ଆଗରେ"
            ObjectPosition.LEFT -> "ଆପଣଙ୍କ ବାମ ପାଖରେ"
            ObjectPosition.RIGHT -> "ଆପଣଙ୍କ ଡାହାଣ ପାଖରେ"
        }
        AppLanguage.ENGLISH -> when (position) {
            ObjectPosition.CENTRE -> "ahead"
            ObjectPosition.LEFT -> "on your left"
            ObjectPosition.RIGHT -> "on your right"
        }
    }

    // =========================================================================
    // Vision Scene Narration
    // =========================================================================

    private data class LocalizedGroup(
        val priority: AlertPriority,
        val position: ObjectPosition,
        val count: Int,
        val englishSingular: String,
        val englishPlural: String,
        val odiaNounSingular: String,
        val odiaNounPlural: String,
        val isPerson: Boolean,
        val typeOrder: Int
    )

    /**
     * Synthesizes vision descriptions based on detected objects and the specified language.
     * Integrates with SmartNarrationFilter:
     * - Persons and vehicles are prioritized and counted.
     * - Obstacles ahead are warned.
     * - Returns null if nothing relevant is in the frame.
     */
    fun synthesizeVisionNarration(
        detections: List<DetectedObject>,
        language: AppLanguage = AppLanguage.DEFAULT
    ): String? {
        val relevant = SmartNarrationFilter.filterRelevant(detections)
        if (relevant.isEmpty()) return null

        val groups = buildVisionGroups(relevant, language)
        if (groups.isEmpty()) return null

        val sortedGroups = groups.sortedWith(
            compareByDescending<LocalizedGroup> { it.priority.level }
                .thenBy { it.position.ordinal }
                .thenBy { it.typeOrder }
        )

        val selected = sortedGroups.take(3)

        return when (language) {
            AppLanguage.ODIA -> synthesizeOdiaVision(selected)
            AppLanguage.ENGLISH -> synthesizeEnglishVision(selected)
        }
    }

    /**
     * Concise vision narration without "There is" / "There are" prefixes.
     */
    fun synthesizeVisionNarrationConcise(
        detections: List<DetectedObject>,
        language: AppLanguage = AppLanguage.DEFAULT
    ): String? {
        val relevant = SmartNarrationFilter.filterRelevant(detections)
        if (relevant.isEmpty()) return null

        val groups = buildVisionGroups(relevant, language)
        if (groups.isEmpty()) return null

        val sortedGroups = groups.sortedWith(
            compareByDescending<LocalizedGroup> { it.priority.level }
                .thenBy { it.position.ordinal }
                .thenBy { it.typeOrder }
        )

        val selected = sortedGroups.take(3)

        return when (language) {
            AppLanguage.ODIA -> synthesizeOdiaVision(selected)
            AppLanguage.ENGLISH -> {
                selected.joinToString(". ") { group ->
                    val noun = if (group.count == 1) group.englishSingular else group.englishPlural
                    val countStr = countToEnglishWord(group.count).replaceFirstChar { it.uppercase() }
                    val dir = formatDirection(group.position, AppLanguage.ENGLISH)
                    "$countStr $noun $dir"
                } + "."
            }
        }
    }

    private fun synthesizeOdiaVision(groups: List<LocalizedGroup>): String {
        val phrases = groups.map { group ->
            if (group.isPerson) {
                if (group.count == 1) {
                    val personDir = when (group.position) {
                        ObjectPosition.CENTRE -> "ଆଗରେ"
                        ObjectPosition.LEFT -> "ବାମ ପଟେ"
                        ObjectPosition.RIGHT -> "ଡାହାଣ ପଟେ"
                    }
                    "$personDir ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି"
                } else {
                    "ସାମ୍ନା ରେ କିଛି ଜଣ ବ୍ୟକ୍ତି ଅଛନ୍ତି"
                }
            } else if (group.priority == AlertPriority.HIGH) {
                val dir = formatDirection(group.position, AppLanguage.ODIA)
                // Obstacle ahead
                if (group.count == 1) {
                    if (group.odiaNounSingular == "ବାଧା") {
                        "$dir ଏକ ବାଧା ଅଛି"
                    } else {
                        "$dir ଗୋଟିଏ ${group.odiaNounSingular} ଅଛି"
                    }
                } else {
                    val countPhrase = countToOdiaObject(group.count)
                    "$dir $countPhrase ${group.odiaNounPlural} ଅଛି"
                }
            } else {
                val dir = formatDirection(group.position, AppLanguage.ODIA)
                // Vehicle
                val countPhrase = countToOdiaObject(group.count)
                val noun = if (group.count == 1) group.odiaNounSingular else group.odiaNounPlural
                // e.g. "ଆପଣଙ୍କ ଡାହାଣ ପାଖରେ ଗୋଟିଏ କାର୍ ଅଛି" or "ଆଗରେ ଦୁଇଟି ଗାଡ଼ି ଅଛି"
                "$dir $countPhrase $noun ଅଛି"
            }
        }

        return when (phrases.size) {
            1 -> {
                val single = phrases[0]
                if (single == "ସାମ୍ନା ରେ କିଛି ଜଣ ବ୍ୟକ୍ତି ଅଛନ୍ତି") {
                    "$single ।"
                } else {
                    "$single।"
                }
            }
            2 -> "${phrases[0]} ଏବଂ ${phrases[1]}।"
            else -> {
                val head = phrases.dropLast(1).joinToString(", ")
                val last = phrases.last()
                "$head, ଏବଂ $last।"
            }
        }
    }

    private fun synthesizeEnglishVision(groups: List<LocalizedGroup>): String {
        val first = groups[0]
        val prefix = if (first.count == 1) "There is " else "There are "

        val descriptions = groups.map { group ->
            val noun = if (group.count == 1) group.englishSingular else group.englishPlural
            val countStr = countToEnglishWord(group.count)
            val dir = formatDirection(group.position, AppLanguage.ENGLISH)
            "$countStr $noun $dir"
        }

        return when (descriptions.size) {
            1 -> "$prefix${descriptions[0]}."
            2 -> "$prefix${descriptions[0]} and ${descriptions[1]}."
            else -> {
                val head = descriptions.dropLast(1).joinToString(", ")
                val last = descriptions.last()
                "$prefix$head, and $last."
            }
        }
    }

    private fun buildVisionGroups(
        relevant: List<DetectedObject>,
        language: AppLanguage = AppLanguage.DEFAULT
    ): List<LocalizedGroup> {
        val groups = mutableListOf<LocalizedGroup>()

        // 1. Group Persons (in Odia, > 1 person in the same frame collapses into one plural group)
        val personDetections = relevant.filter {
            it.category is DetectionCategory.Person || SmartNarrationFilter.isPerson(it.label)
        }

        if (language == AppLanguage.ODIA && personDetections.size > 1) {
            groups.add(
                LocalizedGroup(
                    priority = AlertPriority.CRITICAL,
                    position = ObjectPosition.CENTRE,
                    count = personDetections.size,
                    englishSingular = "person",
                    englishPlural = "people",
                    odiaNounSingular = "ବ୍ୟକ୍ତି",
                    odiaNounPlural = "ବ୍ୟକ୍ତି",
                    isPerson = true,
                    typeOrder = 0
                )
            )
        } else {
            val personsByPos = personDetections.groupBy { it.position }
            for ((pos, items) in personsByPos) {
                groups.add(
                    LocalizedGroup(
                        priority = AlertPriority.CRITICAL,
                        position = pos,
                        count = items.size,
                        englishSingular = "person",
                        englishPlural = "people",
                        odiaNounSingular = "ବ୍ୟକ୍ତି",
                        odiaNounPlural = "ବ୍ୟକ୍ତି",
                        isPerson = true,
                        typeOrder = 0
                    )
                )
            }
        }

        // 2. Group Vehicles by position
        val vehiclesByPos = relevant.filter {
            it.category is DetectionCategory.Vehicle || SmartNarrationFilter.isVehicle(it.label)
        }.groupBy { it.position }

        for ((pos, items) in vehiclesByPos) {
            val distinctTypes = items.mapNotNull {
                (it.category as? DetectionCategory.Vehicle)?.type ?: when (it.label.trim().lowercase(Locale.ROOT)) {
                    "car" -> VehicleType.CAR
                    "motorcycle" -> VehicleType.MOTORCYCLE
                    "bus" -> VehicleType.BUS
                    "truck" -> VehicleType.TRUCK
                    "bicycle" -> VehicleType.BICYCLE
                    else -> null
                }
            }.distinct()

            if (distinctTypes.size == 1) {
                val type = distinctTypes[0]
                val (enSing, enPlur, odSing, odPlur, order) = when (type) {
                    VehicleType.CAR -> Tuple5("car", "cars", "କାର୍", "କାର୍", 1)
                    VehicleType.MOTORCYCLE -> Tuple5("motorcycle", "motorcycles", "ମୋଟରସାଇକେଲ୍", "ମୋଟରସାଇକେଲ୍", 2)
                    VehicleType.BUS -> Tuple5("bus", "buses", "ବସ୍", "ବସ୍", 3)
                    VehicleType.TRUCK -> Tuple5("truck", "trucks", "ଟ୍ରକ୍", "ଟ୍ରକ୍", 4)
                    VehicleType.BICYCLE -> Tuple5("bicycle", "bicycles", "ସାଇକେଲ୍", "ସାଇକେଲ୍", 5)
                }
                groups.add(
                    LocalizedGroup(
                        priority = AlertPriority.CRITICAL,
                        position = pos,
                        count = items.size,
                        englishSingular = enSing,
                        englishPlural = enPlur,
                        odiaNounSingular = odSing,
                        odiaNounPlural = odPlur,
                        isPerson = false,
                        typeOrder = order
                    )
                )
            } else {
                groups.add(
                    LocalizedGroup(
                        priority = AlertPriority.CRITICAL,
                        position = pos,
                        count = items.size,
                        englishSingular = "vehicle",
                        englishPlural = "vehicles",
                        odiaNounSingular = "ଗାଡ଼ି",
                        odiaNounPlural = "ଗାଡ଼ି",
                        isPerson = false,
                        typeOrder = 1
                    )
                )
            }
        }

        // 3. Group Obstacles ahead (ObjectPosition.CENTRE)
        val obstaclesAhead = relevant.filter {
            SmartNarrationFilter.isPotentialObstacle(it) && !SmartNarrationFilter.isCritical(it)
        }
        val obstaclesByNoun = obstaclesAhead.groupBy {
            val clean = it.label.trim().lowercase(Locale.ROOT)
            when (clean) {
                "chair" -> Tuple4("chair", "chairs", "ଚେୟାର୍", "ଚେୟାର୍")
                "table", "dining table" -> Tuple4("table", "tables", "ଟେବୁଲ୍", "ଟେବୁଲ୍")
                "bench" -> Tuple4("bench", "benches", "ବେଞ୍ଚ୍", "ବେଞ୍ଚ୍")
                "potted plant", "pottedplant", "plant" -> Tuple4("potted plant", "potted plants", "କୁଣ୍ଡ", "କୁଣ୍ଡ")
                "couch", "sofa" -> Tuple4("couch", "couches", "ସୋଫା", "ସୋଫା")
                "bed" -> Tuple4("bed", "beds", "ଖଟ", "ଖଟ")
                "stairs" -> Tuple4("stairs", "stairs", "ସିଡ଼ି", "ସିଡ଼ି")
                else -> Tuple4("obstacle", "obstacles", "ବାଧା", "ବାଧା")
            }
        }

        for ((tuple, items) in obstaclesByNoun) {
            val (enSing, enPlur, odSing, odPlur) = tuple
            groups.add(
                LocalizedGroup(
                    priority = AlertPriority.HIGH,
                    position = ObjectPosition.CENTRE,
                    count = items.size,
                    englishSingular = enSing,
                    englishPlural = enPlur,
                    odiaNounSingular = odSing,
                    odiaNounPlural = odPlur,
                    isPerson = false,
                    typeOrder = 6
                )
            )
        }

        return groups
    }

    private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    // =========================================================================
    // Location and Distance Narration
    // =========================================================================

    /**
     * Formats current location statement.
     */
    fun formatLocationOnly(placeName: String?, language: AppLanguage): String {
        return if (!placeName.isNullOrBlank()) {
            when (language) {
                AppLanguage.ODIA -> "ଆପଣ ଏବେ $placeName ରେ ଅଛନ୍ତି।"
                AppLanguage.ENGLISH -> "You are currently in $placeName."
            }
        } else {
            when (language) {
                AppLanguage.ODIA -> "ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଉପଲବ୍ଧ ନାହିଁ।"
                AppLanguage.ENGLISH -> "Your location name is currently unavailable."
            }
        }
    }

    /**
     * Formats current location statement as structured [SpokenAnnouncement].
     */
    fun formatLocationOnlyAnnouncement(placeName: String?, language: AppLanguage): SpokenAnnouncement {
        val text = formatLocationOnly(placeName, language)
        return toSpokenAnnouncement(text, language)
    }

    /**
     * Formats distance value only (e.g. for subtitles or long-press).
     * If distance < 50m: "less than 50 metres" / "୫୦ ମିଟରରୁ କମ୍"
     * If distance < 1000m: rounded to nearest 10m.
     * If distance >= 1000m: in kilometres.
     */
    fun formatDistanceValue(distanceMetres: Float, language: AppLanguage): String {
        if (distanceMetres < 50f) {
            return when (language) {
                AppLanguage.ODIA -> "୫୦ ମିଟରରୁ କମ୍"
                AppLanguage.ENGLISH -> "less than 50 metres"
            }
        }
        if (distanceMetres < 1000f) {
            val rounded = (Math.round(distanceMetres / 10.0) * 10).toInt()
            return when (language) {
                AppLanguage.ODIA -> "${toOdiaDigits(rounded)} ମିଟର"
                AppLanguage.ENGLISH -> "$rounded metres"
            }
        }

        val km = distanceMetres / 1000.0
        return if (km < 10.0) {
            val roundedOneDecimal = Math.round(km * 10.0) / 10.0
            when (language) {
                AppLanguage.ODIA -> {
                    if (roundedOneDecimal == 1.0) {
                        "୧ କିଲୋମିଟର"
                    } else if (roundedOneDecimal % 1.0 == 0.0) {
                        "${toOdiaDigits(roundedOneDecimal.toInt())} କିଲୋମିଟର"
                    } else {
                        "${toOdiaDigits(roundedOneDecimal.toString())} କିଲୋମିଟର"
                    }
                }
                AppLanguage.ENGLISH -> {
                    if (roundedOneDecimal == 1.0) {
                        "1 kilometre"
                    } else if (roundedOneDecimal % 1.0 == 0.0) {
                        "${roundedOneDecimal.toInt()} kilometres"
                    } else {
                        "$roundedOneDecimal kilometres"
                    }
                }
            }
        } else {
            val roundedInt = Math.round(km).toInt()
            when (language) {
                AppLanguage.ODIA -> "${toOdiaDigits(roundedInt)} କିଲୋମିଟର"
                AppLanguage.ENGLISH -> "$roundedInt kilometres"
            }
        }
    }

    /**
     * Formats distance with "approximately" prefix for standalone distance response.
     */
    fun formatApproximateDistance(distanceMetres: Float, language: AppLanguage): String {
        if (distanceMetres < 50f) {
            return when (language) {
                AppLanguage.ODIA -> "୫୦ ମିଟରରୁ କମ୍"
                AppLanguage.ENGLISH -> "less than 50 metres"
            }
        }
        val valStr = formatDistanceValue(distanceMetres, language)
        return when (language) {
            AppLanguage.ODIA -> {
                if (distanceMetres < 1000f) valStr else "ପ୍ରାୟ $valStr"
            }
            AppLanguage.ENGLISH -> "approximately $valStr"
        }
    }

    /**
     * Formats complete standalone distance announcement (e.g. "How far is my home?").
     */
    fun formatDistanceFromHomeSentence(distanceMetres: Float, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> {
                if (distanceMetres < 50f) {
                    "ଆପଣ ଏବେ ଆପଣଙ୍କ ଘରେ ଅଛନ୍ତି।"
                } else if (distanceMetres < 1000f) {
                    val dist = formatDistanceValue(distanceMetres, AppLanguage.ODIA)
                    "ଆପଣଙ୍କ ଘର ଏଠାରୁ $dist ଦୂରରେ ଅଛି।"
                } else {
                    val dist = formatDistanceValue(distanceMetres, AppLanguage.ODIA)
                    "ଆପଣଙ୍କ ଘର ଏଠାରୁ ପ୍ରାୟ $dist ଦୂରରେ ଅଛି।"
                }
            }
            AppLanguage.ENGLISH -> {
                if (distanceMetres < 50f) {
                    "You are at your home location."
                } else {
                    val dist = formatApproximateDistance(distanceMetres, AppLanguage.ENGLISH)
                    "Your home is $dist away."
                }
            }
        }
    }

    /**
     * Formats combined location and distance (e.g. for location query when home is saved).
     */
    fun formatLocationWithDistance(
        placeName: String?,
        distanceMetres: Float?,
        language: AppLanguage
    ): String {
        val hasPlace = !placeName.isNullOrBlank()
        if (distanceMetres == null) {
            return formatLocationOnly(placeName, language)
        }

        return when (language) {
            AppLanguage.ODIA -> {
                if (hasPlace) {
                    if (distanceMetres < 50f) {
                        "ଆପଣ ଏବେ $placeName ରେ ଅଛନ୍ତି, ଏବଂ ଆପଣ ଆପଣଙ୍କ ଘରେ ଅଛନ୍ତି।"
                    } else if (distanceMetres < 1000f) {
                        val dist = formatDistanceValue(distanceMetres, AppLanguage.ODIA)
                        "ଆପଣ ଏବେ $placeName ରେ ଅଛନ୍ତି, ଏବଂ ଆପଣଙ୍କ ଘର ଏଠାରୁ $dist ଦୂରରେ ଅଛି।"
                    } else {
                        val dist = formatDistanceValue(distanceMetres, AppLanguage.ODIA)
                        "ଆପଣ ଏବେ $placeName ରେ ଅଛନ୍ତି, ଏବଂ ଆପଣଙ୍କ ଘର ଏଠାରୁ ପ୍ରାୟ $dist ଦୂରରେ ଅଛି।"
                    }
                } else {
                    formatDistanceFromHomeSentence(distanceMetres, AppLanguage.ODIA)
                }
            }
            AppLanguage.ENGLISH -> {
                val distText = formatApproximateDistance(distanceMetres, AppLanguage.ENGLISH)
                if (hasPlace) {
                    if (distanceMetres < 50f) {
                        "You're now in $placeName, and you are at your home location."
                    } else {
                        "You're now in $placeName, and your home is $distText away."
                    }
                } else {
                    if (distanceMetres < 50f) {
                        "You are at your home location."
                    } else {
                        "Your home is $distText away."
                    }
                }
            }
        }
    }

    /**
     * Formats combined location and distance as structured [SpokenAnnouncement].
     */
    fun formatLocationWithDistanceAnnouncement(
        placeName: String?,
        distanceMetres: Float?,
        language: AppLanguage
    ): SpokenAnnouncement {
        val text = formatLocationWithDistance(placeName, distanceMetres, language)
        return toSpokenAnnouncement(text, language)
    }

    /**
     * Maps Open-Meteo WMO weather codes to predefined Odia phrases (or English equivalents)
     * for the long-press weather announcement.
     */
    fun describeLongPressWeatherPhrase(weatherCode: Int, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> when (weatherCode) {
                0, 1 -> "ଆଜି ଆକାଶ ନୀଳ ଅଛି।"
                2, 3 -> "ଆଜି ଆକାଶ ମେଘୁଆ ଅଛି।"
                45, 48 -> "ଆଜି ପାଗ କୁହୁଡ଼ିଆ ଅଛି।"
                51, 53, 55, 56, 57,
                61, 63, 65, 66, 67,
                80, 81, 82 -> "ବର୍ଷା ଆସୁଛି।"
                71, 73, 75, 77, 85, 86 -> "ତୁଷାରପାତ ହେଉଛି।"
                95, 96, 99 -> "ଘଡ଼ଘଡ଼ି ସହ ବର୍ଷା ଆସୁଛି।"
                else -> "ଆଜି ପାଗ ସାଧାରଣ ଅଛି।"
            }
            AppLanguage.ENGLISH -> "Currently ${WeatherCodeInterpreter.describeCondition(weatherCode)}."
        }
    }

    /**
     * Formats current weather for the long-press announcement using predefined Odia phrases
     * (and temperature when available), or a clear unavailable message if no weather data exists.
     */
    fun formatLongPressWeather(forecast: WeatherForecast?, language: AppLanguage): String {
        if (forecast == null) {
            return when (language) {
                AppLanguage.ODIA -> "ବର୍ତ୍ତମାନ ପାଣିପାଗ ତଥ୍ୟ ଉପଲବ୍ଧ ନାହିଁ।"
                AppLanguage.ENGLISH -> "Weather information is currently unavailable."
            }
        }

        val current = forecast.current
        val hasValidTemp = !current.temperature.isNaN()
        return when (language) {
            AppLanguage.ODIA -> {
                val conditionPhrase = describeLongPressWeatherPhrase(current.weatherCode, AppLanguage.ODIA)
                if (hasValidTemp) {
                    val odiaTemp = toOdiaDigits(current.temperature.roundToInt())
                    "$conditionPhrase ବର୍ତ୍ତମାନ ତାପମାତ୍ରା $odiaTemp ଡିଗ୍ରୀ ସେଲସିୟସ୍ ଅଛି।"
                } else {
                    conditionPhrase
                }
            }
            AppLanguage.ENGLISH -> {
                val condition = WeatherCodeInterpreter.describeCondition(current.weatherCode)
                if (hasValidTemp) {
                    val temp = current.temperature.roundToInt()
                    "Currently it is $temp degrees Celsius with $condition."
                } else {
                    "Currently $condition."
                }
            }
        }
    }

    /**
     * Formats the global long-press announcement in required order:
     * 1. Current time
     * 2. Current location
     * 3. Distance from home (when available)
     * 4. Current weather at the user's current location
     */
    fun formatLongPressAnnouncement(
        placeName: String?,
        distanceMetres: Float?,
        hasSavedHome: Boolean,
        formattedTime: String,
        language: AppLanguage,
        weatherForecast: WeatherForecast? = null
    ): String {
        val timeSentence = formatSpokenTime(formattedTime, language)
        val weatherSentence = formatLongPressWeather(weatherForecast, language)

        val locationPart: String
        val distancePart: String?

        when (language) {
            AppLanguage.ODIA -> {
                if (placeName.isNullOrBlank()) {
                    locationPart = "ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଉପଲବ୍ଧ ନାହିଁ।"
                    distancePart = null
                } else {
                    locationPart = "ଆପଣ ଏବେ $placeName ରେ ଅଛନ୍ତି।"
                    distancePart = if (!hasSavedHome || distanceMetres == null) {
                        null
                    } else {
                        val distVal = formatDistanceValue(distanceMetres, AppLanguage.ODIA)
                        if (distanceMetres < 50f) {
                            "ଆପଣ ଏବେ ଆପଣଙ୍କ ଘରେ ଅଛନ୍ତି।"
                        } else if (distanceMetres < 1000f) {
                            "ଆପଣଙ୍କ ଘର ଏଠାରୁ $distVal ଦୂରରେ ଅଛି।"
                        } else {
                            "ଆପଣଙ୍କ ଘର ଏଠାରୁ ପ୍ରାୟ $distVal ଦୂରରେ ଅଛି।"
                        }
                    }
                }
            }
            AppLanguage.ENGLISH -> {
                if (placeName.isNullOrBlank()) {
                    locationPart = "Your current location is unavailable."
                    distancePart = null
                } else {
                    locationPart = "You are at $placeName."
                    distancePart = if (!hasSavedHome || distanceMetres == null) {
                        null
                    } else {
                        val distVal = formatDistanceValue(distanceMetres, AppLanguage.ENGLISH)
                        "You are $distVal away from home."
                    }
                }
            }
        }

        return listOfNotNull(timeSentence, locationPart, distancePart, weatherSentence).joinToString(" ")
    }

    /**
     * Formats the global long-press announcement as structured [SpokenAnnouncement].
     */
    fun formatLongPressAnnouncementStructure(
        placeName: String?,
        distanceMetres: Float?,
        hasSavedHome: Boolean,
        formattedTime: String,
        language: AppLanguage,
        weatherForecast: WeatherForecast? = null
    ): SpokenAnnouncement {
        val text = formatLongPressAnnouncement(
            placeName = placeName,
            distanceMetres = distanceMetres,
            hasSavedHome = hasSavedHome,
            formattedTime = formattedTime,
            language = language,
            weatherForecast = weatherForecast
        )
        return toSpokenAnnouncement(text, language)
    }

    // =========================================================================
    // System Status (Time, Date, Battery)
    // =========================================================================

    /**
     * Formats spoken time sentence.
     * Takes raw time string like "7:30 PM", "07:30 PM", or "13:10".
     */
    fun formatSpokenTime(formattedTime: String, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> {
                val naturalOdiaTime = OdiaTimeFormatter.formatTime(formattedTime)
                "ବର୍ତ୍ତମାନ ସମୟ $naturalOdiaTime।"
            }
            AppLanguage.ENGLISH -> "The time is $formattedTime."
        }
    }

    /**
     * Formats spoken time sentence directly from a [LocalTime].
     */
    fun formatSpokenTime(time: LocalTime, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> "ବର୍ତ୍ତମାନ ସମୟ ${OdiaTimeFormatter.formatTime(time)}।"
            AppLanguage.ENGLISH -> {
                val formatted = time.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
                "The time is $formatted."
            }
        }
    }

    /**
     * Formats spoken date sentence.
     */
    fun formatSpokenDate(date: LocalDate, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> {
                val dayOfWeek = when (date.dayOfWeek) {
                    java.time.DayOfWeek.MONDAY -> "ସୋମବାର"
                    java.time.DayOfWeek.TUESDAY -> "ମଙ୍ଗଳବାର"
                    java.time.DayOfWeek.WEDNESDAY -> "ବୁଧବାର"
                    java.time.DayOfWeek.THURSDAY -> "ଗୁରୁବାର"
                    java.time.DayOfWeek.FRIDAY -> "ଶୁକ୍ରବାର"
                    java.time.DayOfWeek.SATURDAY -> "ଶନିବାର"
                    java.time.DayOfWeek.SUNDAY -> "ରବିବାର"
                }
                val month = when (date.monthValue) {
                    1 -> "ଜାନୁଆରୀ"
                    2 -> "ଫେବୃଆରୀ"
                    3 -> "ମାର୍ଚ୍ଚ"
                    4 -> "ଏପ୍ରିଲ୍"
                    5 -> "ମେ"
                    6 -> "ଜୁନ୍"
                    7 -> "ଜୁଲାଇ"
                    8 -> "ଅଗଷ୍ଟ"
                    9 -> "ସେପ୍ଟେମ୍ବର"
                    10 -> "ଅକ୍ଟୋବର"
                    11 -> "ନଭେମ୍ବର"
                    12 -> "ଡିସେମ୍ବର"
                    else -> ""
                }
                val day = toOdiaDigits(date.dayOfMonth)
                val year = toOdiaDigits(date.year)
                "ଆଜି $dayOfWeek, $month $day, $year।"
            }
            AppLanguage.ENGLISH -> {
                val formatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)
                "Today is ${date.format(formatter)}."
            }
        }
    }

    /**
     * Formats spoken battery sentence.
     */
    fun formatSpokenBattery(
        batteryPercent: Int?,
        isCharging: Boolean,
        language: AppLanguage
    ): String {
        if (batteryPercent == null) {
            return when (language) {
                AppLanguage.ODIA -> "ବ୍ୟାଟେରୀ ସ୍ଥିତି ବର୍ତ୍ତମାନ ଉପଲବ୍ଧ ନାହିଁ।"
                AppLanguage.ENGLISH -> "Battery status is currently unavailable."
            }
        }

        return when (language) {
            AppLanguage.ODIA -> {
                val odiaP = toOdiaDigits(batteryPercent)
                if (isCharging) {
                    "ଆପଣଙ୍କ ଫୋନରେ $odiaP ପ୍ରତିଶତ ବ୍ୟାଟେରୀ ଅଛି ଏବଂ ଏହା ଚାର୍ଜ ହେଉଛି।"
                } else {
                    "ଆପଣଙ୍କ ଫୋନରେ $odiaP ପ୍ରତିଶତ ବ୍ୟାଟେରୀ ଅଛି।"
                }
            }
            AppLanguage.ENGLISH -> {
                val chargingText = if (isCharging) " and is currently charging" else ""
                "Your phone battery is at $batteryPercent percent$chargingText."
            }
        }
    }

    // =========================================================================
    // Weather & Temperature
    // =========================================================================

    /**
     * Translates weather condition to Odia.
     */
    fun describeWeatherCondition(weatherCode: Int, language: AppLanguage): String {
        return when (language) {
            AppLanguage.ODIA -> when (weatherCode) {
                0 -> "ପରିଷ୍କାର ଆକାଶ"
                1 -> "ପ୍ରାୟତଃ ପରିଷ୍କାର ଆକାଶ"
                2 -> "ଆଂଶିକ ମେଘୁଆ ଆକାଶ"
                3 -> "ମେଘୁଆ ଆକାଶ"
                45, 48 -> "କୁହୁଡ଼ି"
                51, 53, 55 -> "ଝିପିଝିପି ବର୍ଷା"
                61 -> "ହାଲୁକା ବର୍ଷା"
                63 -> "ମଧ୍ୟମ ଧରଣର ବର୍ଷା"
                65 -> "ପ୍ରବଳ ବର୍ଷା"
                71, 73, 75, 77 -> "ତୁଷାରପାତ"
                80, 81, 82 -> "ପ୍ରବଳ ବର୍ଷା"
                95, 96, 99 -> "ଘଡ଼ଘଡ଼ି ସହ ବର୍ଷା"
                else -> "ପରିଷ୍କାର ପାଗ"
            }
            AppLanguage.ENGLISH -> WeatherCodeInterpreter.describeCondition(weatherCode)
        }
    }

    fun synthesizeGeneralWeather(
        forecast: WeatherForecast,
        placeName: String?,
        language: AppLanguage
    ): String {
        val current = forecast.current
        val condition = describeWeatherCondition(current.weatherCode, language)
        val temp = current.temperature.roundToInt()
        val apparent = current.apparentTemperature.roundToInt()

        return when (language) {
            AppLanguage.ODIA -> {
                val odiaTemp = toOdiaDigits(temp)
                val odiaApparent = toOdiaDigits(apparent)
                val base = if (!placeName.isNullOrBlank()) {
                    "$placeName ରେ ବର୍ତ୍ତମାନ ତାପମାତ୍ରା $odiaTemp ଡିଗ୍ରୀ ସେଲସିୟସ୍ ଏବଂ $condition ଅଛି।"
                } else {
                    "ବର୍ତ୍ତମାନ ତାପମାତ୍ରା $odiaTemp ଡିଗ୍ରୀ ସେଲସିୟସ୍ ଏବଂ $condition ଅଛି।"
                }

                if (apparent >= 35 || temp >= 35) {
                    "$base ବାହାରେ ବହୁତ ଗରମ ଅଛି, ଅନୁଭୂତ ତାପମାତ୍ରା $odiaApparent ଡିଗ୍ରୀ। ପ୍ରଚୁର ପାଣି ପିଅନ୍ତୁ ଏବଂ ଛାଇରେ ରୁହନ୍ତୁ।"
                } else if (temp <= 10) {
                    "$base ବାହାରେ ଥଣ୍ଡା ଅଛି। ଉଷୁମ ପୋଷାକ ପିନ୍ଧନ୍ତୁ।"
                } else {
                    base
                }
            }
            AppLanguage.ENGLISH -> {
                val locationPrefix = if (!placeName.isNullOrBlank()) {
                    "In $placeName, it's currently"
                } else {
                    "It's currently"
                }
                val base = "$locationPrefix $temp degrees Celsius with $condition."
                if (apparent >= 35 || temp >= 35) {
                    "$base It's quite hot outside with a heat index of $apparent degrees. Stay hydrated and keep in the shade if you're heading outdoors."
                } else if (temp <= 10) {
                    "$base It's quite chilly outside. You may want to dress warmly."
                } else {
                    base
                }
            }
        }
    }

    fun synthesizeRainOrUmbrella(
        forecast: WeatherForecast,
        placeName: String?,
        isUmbrellaQuestion: Boolean,
        language: AppLanguage
    ): String {
        val current = forecast.current
        val isCurrentlyRaining = WeatherCodeInterpreter.isRainCode(current.weatherCode) || current.precipitation > 0.1
        val todayProb = forecast.daily.precipitationProbabilityMax.firstOrNull() ?: 0
        val rainPredictedLater = forecast.hourly.weatherCodes.take(12).any { WeatherCodeInterpreter.isRainCode(it) }

        return when (language) {
            AppLanguage.ODIA -> {
                val locStr = if (!placeName.isNullOrBlank()) "$placeName ରେ " else ""
                val probOdia = toOdiaDigits(todayProb)

                if (isCurrentlyRaining) {
                    if (isUmbrellaQuestion) {
                        "ହଁ, ବର୍ତ୍ତମାନ ${locStr}ବର୍ଷା ହେଉଛି। ଆପଣଙ୍କୁ ନିଶ୍ଚିତ ଭାବରେ ଛତା ଦରକାର ହେବ।"
                    } else {
                        "ବର୍ତ୍ତମାନ ${locStr}ବର୍ଷା ହେଉଛି। ବାହାରକୁ ଗଲେ ଛତା ନେଇ ଯାଆନ୍ତୁ।"
                    }
                } else when {
                    todayProb >= 50 || rainPredictedLater -> {
                        if (isUmbrellaQuestion) {
                            "ଆଜି ପରେ ${locStr}ପ୍ରାୟ $probOdia ପ୍ରତିଶତ ବର୍ଷା ହେବାର ସମ୍ଭାବନା ଅଛି। ଆପଣ ସାଙ୍ଗରେ ଛତା ନେଇ ଯିବା ଉଚିତ୍।"
                        } else {
                            "ଆଜି ପରେ ${locStr}ପ୍ରାୟ $probOdia ପ୍ରତିଶତ ବର୍ଷା ହେବାର ସମ୍ଭାବନା ଅଛି।"
                        }
                    }
                    todayProb in 25..49 -> {
                        if (isUmbrellaQuestion) {
                            "ଆଜି ${locStr}ପ୍ରାୟ $probOdia ପ୍ରତିଶତ ବର୍ଷା ହେବାର ସାମାନ୍ୟ ସମ୍ଭାବନା ଅଛି। ଛତା ଆବଶ୍ୟକ ହୋଇନପାରେ, କିନ୍ତୁ ଆକାଶକୁ ଲକ୍ଷ୍ୟ ରଖନ୍ତୁ।"
                        } else {
                            "ଆଜି ${locStr}ପ୍ରାୟ $probOdia ପ୍ରତିଶତ ବର୍ଷା ହେବାର ସାମାନ୍ୟ ସମ୍ଭାବନା ଅଛି।"
                        }
                    }
                    else -> {
                        if (isUmbrellaQuestion) {
                            "ଆଜି ${locStr}ବର୍ଷା ହେବାର କୌଣସି ସମ୍ଭାବନା ନାହିଁ। ଆପଣଙ୍କୁ ଛତା ଦରକାର ହେବ ନାହିଁ।"
                        } else {
                            "ଆଜି ${locStr}ବର୍ଷା ହେବାର କୌଣସି ସମ୍ଭାବନା ନାହିଁ।"
                        }
                    }
                }
            }
            AppLanguage.ENGLISH -> {
                val locString = if (!placeName.isNullOrBlank()) "in $placeName" else "in your area"
                if (isCurrentlyRaining) {
                    if (isUmbrellaQuestion) {
                        "Yes, it's currently raining $locString. You will definitely need an umbrella."
                    } else {
                        "It is currently raining $locString. You will need an umbrella if you are going out."
                    }
                } else when {
                    todayProb >= 50 || rainPredictedLater -> {
                        if (isUmbrellaQuestion) {
                            "Rain is likely later today $locString with an approximate $todayProb percent chance. You should take an umbrella with you."
                        } else {
                            "Rain is likely later today $locString with a $todayProb percent chance."
                        }
                    }
                    todayProb in 25..49 -> {
                        if (isUmbrellaQuestion) {
                            "There is only a slight chance of rain $locString today, around $todayProb percent. An umbrella might not be needed, but check the sky."
                        } else {
                            "There is a slight chance of rain $locString today, around $todayProb percent."
                        }
                    }
                    else -> {
                        if (isUmbrellaQuestion) {
                            "No rain is expected $locString today. You shouldn't need an umbrella."
                        } else {
                            "No rain is expected $locString today."
                        }
                    }
                }
            }
        }
    }

    fun synthesizeTomorrowWeather(
        forecast: WeatherForecast,
        placeName: String?,
        language: AppLanguage
    ): String {
        val daily = forecast.daily
        if (daily.dates.size < 2) {
            return when (language) {
                AppLanguage.ODIA -> "ଆସନ୍ତାକାଲିର ପାଣିପାଗ ପୂର୍ବାନୁମାନ ବର୍ତ୍ତମାନ ଉପଲବ୍ଧ ନାହିଁ।"
                AppLanguage.ENGLISH -> "Tomorrow's weather forecast is currently unavailable."
            }
        }

        val tomorrowCode = daily.weatherCodes.getOrNull(1) ?: 0
        val condition = describeWeatherCondition(tomorrowCode, language)
        val maxTemp = daily.temperatureMax.getOrNull(1)?.roundToInt() ?: 0
        val minTemp = daily.temperatureMin.getOrNull(1)?.roundToInt() ?: 0
        val rainProb = daily.precipitationProbabilityMax.getOrNull(1) ?: 0

        return when (language) {
            AppLanguage.ODIA -> {
                val maxOdia = toOdiaDigits(maxTemp)
                val minOdia = toOdiaDigits(minTemp)
                val probOdia = toOdiaDigits(rainProb)
                val locPart = if (!placeName.isNullOrBlank()) " $placeName ରେ" else ""
                val base = "ଆସନ୍ତାକାଲି$locPart, $condition ରହିବ, ସର୍ବାଧିକ ତାପମାତ୍ରା $maxOdia ଡିଗ୍ରୀ ଏବଂ ସର୍ବନିମ୍ନ ତାପମାତ୍ରା $minOdia ଡିଗ୍ରୀ ରହିବ।"

                if (rainProb >= 50) {
                    "$base ଆସନ୍ତାକାଲି $probOdia ପ୍ରତିଶତ ବର୍ଷା ହେବାର ସମ୍ଭାବନା ଅଛି। ଆପଣ ଛତା ସାଙ୍ଗରେ ନେଇପାରନ୍ତି।"
                } else {
                    base
                }
            }
            AppLanguage.ENGLISH -> {
                val locString = if (!placeName.isNullOrBlank()) "in $placeName" else ""
                val tomorrowIntro = if (locString.isNotBlank()) "Tomorrow $locString," else "Tomorrow,"
                val base = "$tomorrowIntro expect $condition, with a high of $maxTemp degrees and a low of $minTemp degrees."
                if (rainProb >= 50) {
                    "$base There is a $rainProb percent chance of rain tomorrow. You may want to carry an umbrella."
                } else {
                    base
                }
            }
        }
    }

    // =========================================================================
    // System Prompts & Status Messages
    // =========================================================================

    const val WELCOME_DISPLAY_ODIA = "ନେଭ୍ ଏଆଇ କୁ ସ୍ୱାଗତ।\n\nକ୍ୟାମେରା ନେଭିଗେସନ୍ ପାଇଁ ଦୁଇଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ।\n\nଭଏସ୍ କମାଣ୍ଡ ଦବା ପାଇଁ ଯେ କୌଣସି ସ୍ଥାନରେ ତିନି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ।\n\nବର୍ତ୍ତମାନ ର ସ୍ଥାନ, ଘର ଠାରୁ ଦୂରତା ଏବଂ ସମୟ ଜାଣିବା ପାଇଁ , କିଛି ସମୟ ସ୍କ୍ରିନ୍ ରେ ଟ୍ୟାପ୍ କରି ରଖନ୍ତୁ।"

    const val HELP_RESPONSE_ODIA = "ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା।\n\n• Change language.\n• Rain today.\n• Set home.\n• Date.\n• Camera.\n• Help."

    const val HELP_RESPONSE_ENGLISH = "Available commands are:\n\n• Change language.\n• Rain today.\n• Set home.\n• Date.\n• Camera.\n• Help."

    private fun ocrWelcomeInstruction(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କୌଣସି ବି ଇଂଲିସ୍ ଲେଖା ପଢ଼ିବା ପାଇଁ ସ୍କ୍ରିନ୍ ରେ ଚାରି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ ଓ କ୍ୟାମେରା ସାମ୍ନାରେ ଦେଖାନ୍ତୁ।"
        AppLanguage.ENGLISH -> "To read any English text, tap the screen four times and show the text in front of the camera."
    }

    fun welcomeSpeech(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ନେଭ୍ ଏଆଇ କୁ ସ୍ୱାଗତ। କ୍ୟାମେରା ନେଭିଗେସନ୍ ପାଇଁ ଦୁଇଥର ଟ୍ୟାପ୍ କରନ୍ତୁ । ଭଏସ୍ କମାଣ୍ଡ ଦବା ପାଇଁ ଯେ କୌଣସି ସ୍ଥାନରେ ତିନି ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ । ବର୍ତ୍ତମାନ ର ସ୍ଥାନ, ଘର ଠାରୁ ଦୂରତା ଏବଂ ସମୟ ଜାଣିବା ପାଇଁ , କିଛି ସମୟ ସ୍କ୍ରିନ୍ ରେ ଟ୍ୟାପ୍ କରି ରଖନ୍ତୁ। ${ocrWelcomeInstruction(AppLanguage.ODIA)}"
        AppLanguage.ENGLISH -> "Welcome to Nav AI. Double tap for camera navigation. Triple tap for voice commands, or press and hold for location and time. ${ocrWelcomeInstruction(AppLanguage.ENGLISH)}"
    }

    /**
     * Single shared localized source for additional usage instructions displayed on the
     * Welcome screen and spoken aloud by the Help voice command.
     */
    fun additionalUsageInstructions(language: AppLanguage): List<String> = when (language) {
        AppLanguage.ODIA -> listOf(
            "କ୍ୟାମେରା ନାଭିଗେସନ୍ ମୋଡ୍ ଚାଲୁ କିମ୍ବା ବନ୍ଦ କରିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ଦୁଇ ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ।",
            ocrWelcomeInstruction(AppLanguage.ODIA),
            "ଟେକ୍ସଟ୍ ରିଡିଂ ମୋଡ୍‌ରେ ପରବର୍ତ୍ତୀ ଲେଖା ସ୍କାନ୍ କରିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ଥରେ ଟ୍ୟାପ୍ କରନ୍ତୁ ଏବଂ ବାହାରିବା ପାଇଁ ଦୁଇ ଥର ଟ୍ୟାପ୍ କରନ୍ତୁ।",
            "ଭଏସ୍ କମାଣ୍ଡ୍ ଚାଲୁ କରିବା ଏବଂ ଆପ୍ ବ୍ୟବହାର ବିଷୟରେ ଜାଣିବା ପାଇଁ ସ୍କ୍ରିନ୍‌ରେ ତିନି ଥର ଟ୍ୟାପ୍ କରି 'Help' କୁହନ୍ତୁ।"
        )
        AppLanguage.ENGLISH -> listOf(
            "Double-tap the screen to activate or deactivate Camera Navigation mode.",
            ocrWelcomeInstruction(AppLanguage.ENGLISH),
            "In Text Reading (OCR) mode, tap the screen once to scan the next text, and double-tap to exit OCR mode.",
            "Triple-tap the screen to activate voice commands, and say 'Help' to learn how to use NavAI."
        )
    }

    fun additionalUsageInstructionsHeading(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଅତିରିକ୍ତ ବ୍ୟବହାର ସୂଚନା"
        AppLanguage.ENGLISH -> "USAGE INSTRUCTIONS"
    }

    fun ocrNoReadableTextMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କୌଣସି ଲେଖା ମିଳିଲା ନାହିଁ।"
        AppLanguage.ENGLISH -> "No readable text found."
    }

    fun helpPrompt(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> HELP_RESPONSE_ODIA
        AppLanguage.ENGLISH -> HELP_RESPONSE_ENGLISH
    }

    fun helpSpeech(language: AppLanguage): String {
        val existingWelcome = welcomeSpeech(language)
        val ocrInstruction = ocrWelcomeInstruction(language)
        val additional = additionalUsageInstructions(language)
            .filterNot { it == ocrInstruction }
            .joinToString(" ")
        val commandsPart = when (language) {
            AppLanguage.ODIA -> "ଉପଲବ୍ଧ କମାଣ୍ଡ ଗୁଡ଼ିକ ହେଲା। Change language. Rain today ? Set home. Date. Camera. Help."
            AppLanguage.ENGLISH -> "Available commands are: Change language. Rain today ? Set home. Date. Camera. Help."
        }
        return "$existingWelcome $additional $commandsPart"
    }

    fun languageChangedConfirmation(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଭାଷା ଓଡ଼ିଆକୁ ପରିବର୍ତ୍ତନ କରାଗଲା।"
        AppLanguage.ENGLISH -> "Language changed to English."
    }

    fun listeningPrompt(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ମୁଁ ଶୁଣୁଛି।"
        AppLanguage.ENGLISH -> "I'm listening."
    }

    fun cameraStarted(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କ୍ୟାମେରା ନେଭିଗେସନ୍ ଆରମ୍ଭ ହେଲା।"
        AppLanguage.ENGLISH -> "Camera guidance started."
    }

    fun cameraStopped(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କ୍ୟାମେରା ନେଭିଗେସନ୍ ବନ୍ଦ ହେଲା। ମୁଖ୍ୟ ପୃଷ୍ଠାକୁ ଫେରୁଛି।"
        AppLanguage.ENGLISH -> "Camera navigation stopped. Returning to Home."
    }

    fun ocrModeEnabled(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଟେକ୍ସଟ୍ ପଢ଼ିବା ମୋଡ୍ ଚାଲୁ ହେଲା।"
        AppLanguage.ENGLISH -> "Text reading mode enabled."
    }

    fun ocrModeDisabled(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଟେକ୍ସଟ୍ ପଢ଼ିବା ମୋଡ୍ ବନ୍ଦ ହେଲା। ମୁଖ୍ୟ ପୃଷ୍ଠାକୁ ଫେରୁଛି।"
        AppLanguage.ENGLISH -> "Text reading mode disabled. Returning to Main Menu."
    }

    fun voiceUnmuted(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ସ୍ୱର ଚାଲୁ ହେଲା।"
        AppLanguage.ENGLISH -> "Voice unmuted."
    }

    fun noHomeSavedPrompt(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣ ଏପର୍ଯ୍ୟନ୍ତ ନିଜ ଘରର ସ୍ଥାନ ସେଭ୍ କରିନାହାଁନ୍ତି। ସେଭ୍ କରିବା ପାଇଁ, ଏହି ସ୍ଥାନକୁ ମୋ ଘର ଭାବରେ ସେଟ୍ କରନ୍ତୁ କୁହନ୍ତୁ।"
        AppLanguage.ENGLISH -> "You haven't saved your home location yet. Say, set this location as my home to save it."
    }

    fun homeSavedSuccess(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ଘରର ସ୍ଥାନ ସଫଳତାର ସହିତ ସେଭ୍ ହୋଇଛି।"
        AppLanguage.ENGLISH -> "Your home location has been saved successfully."
    }

    fun homeRemovedSuccess(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ସେଭ୍ ହୋଇଥିବା ଘରର ସ୍ଥାନ ହଟାଇ ଦିଆଗଲା।"
        AppLanguage.ENGLISH -> "Your saved home location has been removed."
    }

    fun confirmReplaceHomePrompt(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କର ପୂର୍ବରୁ ଏକ ସେଭ୍ ହୋଇଥିବା ଘର ଅଛି। ଆପଣ ଏହାକୁ ବଦଳାଇବାକୁ ଚାହାଁନ୍ତି କି? ନିଶ୍ଚିତ କରିବା ପାଇଁ ହଁ କୁହନ୍ତୁ, କିମ୍ବା ବାତିଲ୍ କରିବା ପାଇଁ ନା କୁହନ୍ତୁ।"
        AppLanguage.ENGLISH -> "You already have a saved home location. Are you sure you want to replace it? Say yes to confirm, or no to cancel."
    }

    fun confirmRemoveHomePrompt(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣ ସତରେ ଆପଣଙ୍କର ସେଭ୍ ହୋଇଥିବା ଘର ହଟାଇବାକୁ ଚାହାଁନ୍ତି କି? ନିଶ୍ଚିତ କରିବା ପାଇଁ ହଁ କୁହନ୍ତୁ, କିମ୍ବା ବାତିଲ୍ କରିବା ପାଇଁ ନା କୁହନ୍ତୁ।"
        AppLanguage.ENGLISH -> "Are you sure you want to remove your saved home location? Say yes to confirm, or no to cancel."
    }

    fun whatIsHomeLocation(placeName: String?, language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> {
            if (!placeName.isNullOrBlank()) {
                "ଆପଣଙ୍କର ସେଭ୍ ହୋଇଥିବା ଘର $placeName ରେ ଅଛି।"
            } else {
                "ଆପଣଙ୍କ ଘରର ସ୍ଥାନ ସେଭ୍ ଅଛି।"
            }
        }
        AppLanguage.ENGLISH -> {
            if (!placeName.isNullOrBlank()) {
                "Your saved home location is in $placeName."
            } else {
                "Your home location is saved."
            }
        }
    }

    fun actionCancelled(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କାର୍ଯ୍ୟ ବାତିଲ୍ କରାଗଲା।"
        AppLanguage.ENGLISH -> "Action cancelled."
    }

    fun noPendingAction(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ନିଶ୍ଚିତ କରିବା ପାଇଁ କୌଣସି କାର୍ଯ୍ୟ ବାକି ନାହିଁ।"
        AppLanguage.ENGLISH -> "There is no pending action to confirm."
    }

    fun checkingLocation(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ବର୍ତ୍ତମାନର ସ୍ଥାନ ଯାଞ୍ଚ କରାଯାଉଛି..."
        AppLanguage.ENGLISH -> "Checking your current location..."
    }

    fun checkingDistance(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ଘରର ଦୂରତା ଯାଞ୍ଚ କରାଯାଉଛି..."
        AppLanguage.ENGLISH -> "Checking distance to your home..."
    }

    fun checkingWeather(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ପାଣିପାଗ ଯାଞ୍ଚ କରାଯାଉଛି..."
        AppLanguage.ENGLISH -> "Checking the weather forecast..."
    }

    fun locationPermissionRequired(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ସ୍ଥାନ ଯାଞ୍ଚ କରିବା ପାଇଁ ଲୋକେସନ୍ ଅନୁମତି ଆବଶ୍ୟକ। ଦୟାକରି ଅନୁମତି ଦିଅନ୍ତୁ।"
        AppLanguage.ENGLISH -> "Location permission is required to check your position. Please grant location permission."
    }

    fun locationDisabled(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଆପଣଙ୍କ ଫୋନରେ ଲୋକେସନ୍ ବନ୍ଦ ଅଛି। ଦୟାକରି ସେଟିଙ୍ଗ୍ସରେ ଲୋକେସନ୍ ଚାଲୁ କରନ୍ତୁ।"
        AppLanguage.ENGLISH -> "Location services are turned off on your device. Please turn on Location in Settings."
    }

    fun cameraPermissionDenied(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "କ୍ୟାମେରା ଅନୁମତି ମିଳିଲା ନାହିଁ। ଆପଣଙ୍କ ଚାରିପାଖ ଦେଖିବା ପାଇଁ କ୍ୟାମେରା ଅନୁମତି ଆବଶ୍ୟକ।"
        AppLanguage.ENGLISH -> "Camera permission was denied. Camera assistance requires camera access to view your surroundings."
    }

    fun microphonePermissionDenied(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ମାଇକ୍ରୋଫୋନ୍ ଅନୁମତି ମିଳିଲା ନାହିଁ। ଭଏସ୍ କମାଣ୍ଡ୍ ପାଇଁ ଅଡିଓ ଅନୁମତି ଆବଶ୍ୟକ।"
        AppLanguage.ENGLISH -> "Microphone permission was denied. Voice commands require audio permission. You can tap the microphone button to try again."
    }
}
