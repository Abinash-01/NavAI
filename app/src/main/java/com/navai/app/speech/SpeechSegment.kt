package com.navai.app.speech

import com.navai.app.language.AppLanguage

/**
 * Represents a single spoken speech segment with its designated language.
 */
data class SpeechSegment(
    val text: String,
    val language: AppLanguage
)

/**
 * Represents a complete logical spoken announcement composed of one or more sequential
 * [SpeechSegment]s. A multi-segment announcement constitutes a single atomic queue item.
 */
data class SpokenAnnouncement(
    val segments: List<SpeechSegment>,
    val fullText: String = segments.joinToString(" ") { it.text.trim() }.trim()
) {
    constructor(vararg segments: SpeechSegment, fullText: String? = null) : this(
        segments.toList(),
        fullText ?: segments.joinToString(" ") { it.text.trim() }.trim()
    )

    init {
        require(segments.isNotEmpty()) { "SpokenAnnouncement must contain at least one SpeechSegment" }
    }

    companion object {
        fun single(text: String, language: AppLanguage): SpokenAnnouncement {
            val trimmed = text.trim()
            return SpokenAnnouncement(listOf(SpeechSegment(trimmed, language)), trimmed)
        }
    }
}
