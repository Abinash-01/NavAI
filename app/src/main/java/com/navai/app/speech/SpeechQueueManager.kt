package com.navai.app.speech

import com.navai.app.detector.AlertPriority

/**
 * Interface contract for scene speech dispatch and subtitle synchronization.
 */
interface SceneSpeechCoordinator {
    val currentPriority: AlertPriority get() = AlertPriority.LOW
    fun speakSceneDescription(description: String, isMuted: Boolean, onFinished: () -> Unit)
    fun speakSceneDescription(
        description: String,
        isMuted: Boolean,
        utteranceId: String?,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(description, isMuted, onFinished)
    }
    fun speakSceneDescription(
        description: String,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(description, isMuted, utteranceId, onFinished)
    }
    fun speakSceneDescription(
        announcement: SpokenAnnouncement,
        isMuted: Boolean,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(announcement.fullText, isMuted, onFinished)
    }
    fun speakSceneDescription(
        announcement: SpokenAnnouncement,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(announcement.fullText, isMuted, utteranceId, priority, onFinished)
    }
    fun speakOcrAnnouncement(
        announcement: SpokenAnnouncement,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority = AlertPriority.NORMAL,
        onFinished: (Boolean) -> Unit
    ) {
        speakSceneDescription(announcement, isMuted, utteranceId, priority) {
            onFinished(true)
        }
    }
    fun speakProtectedAnnouncement(
        announcement: String,
        isMuted: Boolean,
        onFinished: (Boolean) -> Unit
    ) {
        onFinished(true)
    }
    fun speakAssistantResponse(
        response: String,
        isMuted: Boolean,
        priority: AlertPriority = AlertPriority.NORMAL,
        onFinished: () -> Unit
    ) {
        if (isProtectedSpeech() || (isSpeaking() && currentPriority.level > priority.level)) {
            onFinished()
            return
        }
        speakSceneDescription(response, isMuted, null, priority, onFinished)
    }
    fun isSpeaking(): Boolean
    fun isProtectedSpeech(): Boolean = false
    fun stop()
}

/**
 * Coordinates spoken output and live subtitles for scene descriptions with alert priority support.
 *
 * Guarantees:
 * - Single source of truth for spoken descriptions and live subtitles.
 * - Never overlaps speech.
 * - Respects protected speech announcements (e.g. long-press location/distance/time).
 * - Subtitles always update immediately, even when speech is muted.
 * - Invokes onUtteranceFinished callback when speech completes so the next pending description can flow.
 */
class SpeechQueueManager(
    private val ttsSpeaker: TextToSpeechSpeaker,
    private val onSubtitleChanged: (String) -> Unit
) : SceneSpeechCoordinator {

    override val currentPriority: AlertPriority
        get() = if (ttsSpeaker.isSpeaking.value) ttsSpeaker.currentPriority else AlertPriority.LOW

    override fun isProtectedSpeech(): Boolean = ttsSpeaker.isProtectedSpeech()

    override fun speakSceneDescription(
        description: String,
        isMuted: Boolean,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(description, isMuted, null, AlertPriority.NORMAL, onFinished)
    }

    override fun speakSceneDescription(
        description: String,
        isMuted: Boolean,
        utteranceId: String?,
        onFinished: () -> Unit
    ) {
        speakSceneDescription(description, isMuted, utteranceId, AlertPriority.NORMAL, onFinished)
    }

    override fun speakSceneDescription(
        description: String,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority,
        onFinished: () -> Unit
    ) {
        val trimmed = description.trim()
        if (trimmed.isEmpty()) {
            onFinished()
            return
        }

        // Subtitles update immediately for deaf/hard-of-hearing or muted users
        onSubtitleChanged(trimmed)

        if (isMuted || ttsSpeaker.isProtectedSpeech()) {
            onFinished()
            return
        }

        ttsSpeaker.speakWithUtteranceId(trimmed, utteranceId = utteranceId, priority = priority) { success ->
            if (success) {
                onFinished()
            }
        }
    }

    override fun speakSceneDescription(
        announcement: SpokenAnnouncement,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority,
        onFinished: () -> Unit
    ) {
        val trimmed = announcement.fullText.trim()
        if (trimmed.isEmpty()) {
            onFinished()
            return
        }

        onSubtitleChanged(trimmed)

        if (isMuted || ttsSpeaker.isProtectedSpeech()) {
            onFinished()
            return
        }

        ttsSpeaker.speakWithUtteranceId(announcement, utteranceId = utteranceId, priority = priority) { success ->
            if (success) {
                onFinished()
            }
        }
    }

    override fun speakOcrAnnouncement(
        announcement: SpokenAnnouncement,
        isMuted: Boolean,
        utteranceId: String?,
        priority: AlertPriority,
        onFinished: (Boolean) -> Unit
    ) {
        val trimmed = announcement.fullText.trim()
        if (trimmed.isEmpty()) {
            onFinished(true)
            return
        }

        onSubtitleChanged(trimmed)

        if (isMuted || ttsSpeaker.isProtectedSpeech()) {
            onFinished(true)
            return
        }

        ttsSpeaker.speakWithUtteranceId(announcement, utteranceId = utteranceId, priority = priority) { success ->
            onFinished(success)
        }
    }

    override fun speakProtectedAnnouncement(
        announcement: String,
        isMuted: Boolean,
        onFinished: (Boolean) -> Unit
    ) {
        val trimmed = announcement.trim()
        if (trimmed.isEmpty()) {
            onFinished(true)
            return
        }

        // Subtitles update immediately for deaf/hard-of-hearing or muted users
        onSubtitleChanged(trimmed)

        if (isMuted) {
            onFinished(true)
            return
        }

        ttsSpeaker.speakProtected(trimmed) { success ->
            onFinished(success)
        }
    }

    /**
     * Speaks an assistant command response (such as Help) through the speech queue
     * without interrupting active CRITICAL camera alerts or protected speech.
     */
    override fun speakAssistantResponse(
        response: String,
        isMuted: Boolean,
        priority: AlertPriority,
        onFinished: () -> Unit
    ) {
        val trimmed = response.trim()
        if (trimmed.isEmpty()) {
            onFinished()
            return
        }

        onSubtitleChanged(trimmed)

        if (isMuted || ttsSpeaker.isProtectedSpeech()) {
            onFinished()
            return
        }

        if (isSpeaking() && currentPriority.level > priority.level) {
            onFinished()
            return
        }

        ttsSpeaker.speak(trimmed, priority = priority) {
            onFinished()
        }
    }

    override fun isSpeaking(): Boolean = ttsSpeaker.isSpeaking.value

    override fun stop() {
        ttsSpeaker.stop()
    }
}
