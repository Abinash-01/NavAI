package com.navai.app.ocr

import android.content.Context
import android.graphics.Rect
import android.media.Image
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pixel-space bounding box for an OCR line or block.
 */
data class OcrBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

/**
 * Single recognized line of text with confidence (0..100) and bounding box.
 */
data class OcrLine(
    val text: String,
    val confidence: Float,
    val boundingBox: OcrBox? = null
)

/**
 * Recognized block of text containing ordered lines and bounding box.
 */
data class OcrBlock(
    val text: String,
    val lines: List<OcrLine>,
    val confidence: Float,
    val boundingBox: OcrBox? = null
)

/**
 * Structured offline Latin/English OCR result preserving ML Kit's natural reading order.
 */
data class OcrResult(
    val fullText: String,
    val blocks: List<OcrBlock>,
    val meanConfidence: Float,
    val processingTimeMs: Long,
    val containsEnglish: Boolean,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val rotationDegrees: Int = 0
) {
    val hasText: Boolean get() = fullText.isNotBlank()

    companion object {
        fun empty(
            processingTimeMs: Long = 0L,
            frameWidth: Int = 0,
            frameHeight: Int = 0,
            rotationDegrees: Int = 0
        ): OcrResult = OcrResult(
            fullText = "",
            blocks = emptyList(),
            meanConfidence = 0f,
            processingTimeMs = processingTimeMs,
            containsEnglish = false,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            rotationDegrees = rotationDegrees
        )
    }
}

/**
 * Contract for offline OCR engines used by [OcrReadingManager].
 */
interface OcrEngine : AutoCloseable {
    val isInitialized: Boolean
    fun initialize(): Boolean
    fun recognize(
        imageProxy: ImageProxy,
        onResult: (OcrResult) -> Unit,
        onFailure: (Exception) -> Unit
    )
}

/**
 * Extracted text representation decoupled from ML Kit's native [Text] object
 * so [MlKitOcrEngine] can be unit-tested on the JVM while preserving production behavior.
 */
data class ExtractedVisionText(
    val fullText: String,
    val blocks: List<OcrBlock>,
    val meanConfidence: Float
)

/**
 * Thin gateway around ML Kit's [TextRecognizer] for clean lifecycle and unit testing.
 */
interface MlKitRecognizerGateway {
    fun process(
        mediaImage: Any,
        rotationDegrees: Int,
        onComplete: (ExtractedVisionText?, Exception?) -> Unit
    )

    fun close()
}

/**
 * Production ML Kit Text Recognition v2 gateway using the bundled Latin model
 * (`com.google.mlkit:text-recognition:16.0.1`).
 */
class DefaultMlKitRecognizerGateway : MlKitRecognizerGateway {

    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override fun process(
        mediaImage: Any,
        rotationDegrees: Int,
        onComplete: (ExtractedVisionText?, Exception?) -> Unit
    ) {
        val androidImage = mediaImage as? Image
            ?: throw IllegalArgumentException("Expected android.media.Image for InputImage.fromMediaImage")
        val inputImage = InputImage.fromMediaImage(androidImage, rotationDegrees)
        recognizer.process(inputImage)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val visionText = task.result
                    if (visionText != null) {
                        onComplete(extractVisionText(visionText), null)
                    } else {
                        onComplete(ExtractedVisionText("", emptyList(), 0f), null)
                    }
                } else {
                    val ex = task.exception ?: RuntimeException("ML Kit text recognition failed")
                    onComplete(null, ex)
                }
            }
    }

    override fun close() {
        try {
            recognizer.close()
        } catch (_: Throwable) {
            // Ignore shutdown failure
        }
    }

    companion object {
        internal fun extractVisionText(visionText: Text): ExtractedVisionText {
            val rawFullText = visionText.text.trim()
            if (rawFullText.isBlank()) {
                return ExtractedVisionText("", emptyList(), 0f)
            }

            val lineConfidences = mutableListOf<Float>()
            // Preserve ML Kit's natural reading order (do not re-sort textBlocks)
            val blocks = visionText.textBlocks.mapNotNull { block ->
                val blockText = block.text.trim()
                if (blockText.isBlank()) {
                    null
                } else {
                    val lines = block.lines.mapNotNull { line ->
                        val lineText = line.text.trim()
                        if (lineText.isBlank()) {
                            null
                        } else {
                            val rawConf = runCatching { line.confidence }.getOrDefault(0f)
                            val pctConf = if (rawConf in 0f..1f) rawConf * 100f else rawConf.coerceIn(0f, 100f)
                            if (pctConf > 0f) {
                                lineConfidences.add(pctConf)
                            }
                            OcrLine(
                                text = lineText,
                                confidence = pctConf,
                                boundingBox = rectToOcrBox(line.boundingBox)
                            )
                        }
                    }
                    val blockConfidence = if (lines.isNotEmpty()) {
                        lines.map { it.confidence }.average().toFloat()
                    } else {
                        0f
                    }
                    OcrBlock(
                        text = blockText,
                        lines = lines,
                        confidence = blockConfidence,
                        boundingBox = rectToOcrBox(block.boundingBox)
                    )
                }
            }

            val meanConfidence = if (lineConfidences.isNotEmpty()) {
                lineConfidences.average().toFloat().coerceIn(0f, 100f)
            } else {
                0f
            }

            return ExtractedVisionText(
                fullText = rawFullText,
                blocks = blocks,
                meanConfidence = meanConfidence
            )
        }

        private fun rectToOcrBox(rect: Rect?): OcrBox? {
            if (rect == null) return null
            return OcrBox(
                left = rect.left,
                top = rect.top,
                right = rect.right,
                bottom = rect.bottom
            )
        }
    }
}

/**
 * Offline Latin/English OCR engine powered by Google ML Kit Text Recognition v2
 * (bundled on-device model via `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)`).
 *
 * - Maintains one reusable [MlKitRecognizerGateway] across frames while active.
 * - Processes CameraX [ImageProxy] directly with [InputImage.fromMediaImage] and real `rotationDegrees`.
 * - Guarantees every [ImageProxy] is closed exactly once after ML Kit finishes or on error.
 */
class MlKitOcrEngine @JvmOverloads constructor(
    private val context: Context,
    private val gatewayFactory: () -> MlKitRecognizerGateway = { DefaultMlKitRecognizerGateway() },
    private val mediaImageExtractor: (ImageProxy) -> Any? = @OptIn(ExperimentalGetImage::class) { it.image }
) : OcrEngine {

    companion object {
        fun containsEnglishScript(text: String): Boolean {
            return text.any { it in 'A'..'Z' || it in 'a'..'z' }
        }
    }

    private val engineLock = Any()
    private var gateway: MlKitRecognizerGateway? = null

    @Volatile
    override var isInitialized: Boolean = false
        private set

    override fun initialize(): Boolean {
        synchronized(engineLock) {
            if (isInitialized && gateway != null) {
                return true
            }
            return try {
                gateway = gatewayFactory()
                isInitialized = true
                OcrDiagnosticLogger.logInitialization(
                    context = context,
                    success = true,
                    detail = "TextRecognition(latin-bundled)"
                )
                true
            } catch (t: Throwable) {
                gateway = null
                isInitialized = false
                OcrDiagnosticLogger.logInitialization(
                    context = context,
                    success = false,
                    detail = t.message ?: t::class.java.simpleName
                )
                false
            }
        }
    }

    @OptIn(ExperimentalGetImage::class)
    override fun recognize(
        imageProxy: ImageProxy,
        onResult: (OcrResult) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val closed = AtomicBoolean(false)
        fun closeImageProxyOnce() {
            if (closed.compareAndSet(false, true)) {
                try {
                    imageProxy.close()
                } catch (_: Throwable) {
                    // Ignore close error
                }
            }
        }

        val startMs = System.currentTimeMillis()
        val activeGateway = synchronized(engineLock) {
            if (!isInitialized && !initialize()) {
                null
            } else {
                gateway
            }
        }
        if (activeGateway == null) {
            closeImageProxyOnce()
            onFailure(IllegalStateException("ML Kit OCR recognizer failed to initialize"))
            return
        }

        val width: Int
        val height: Int
        val rotationDegrees: Int
        val mediaImage: Any?
        try {
            width = imageProxy.width
            height = imageProxy.height
            rotationDegrees = imageProxy.imageInfo.rotationDegrees
            mediaImage = mediaImageExtractor(imageProxy)
        } catch (e: Exception) {
            closeImageProxyOnce()
            onFailure(e)
            return
        }

        if (mediaImage == null) {
            closeImageProxyOnce()
            onFailure(IllegalStateException("ImageProxy.image is null (${width}x$height, rot=$rotationDegrees)"))
            return
        }

        try {
            activeGateway.process(mediaImage, rotationDegrees) { extracted, error ->
                // Close ImageProxy ONLY after ML Kit finishes, and never access it afterward.
                closeImageProxyOnce()

                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                if (error != null) {
                    onFailure(error)
                } else if (extracted == null || extracted.fullText.isBlank()) {
                    onResult(
                        OcrResult.empty(
                            processingTimeMs = elapsedMs,
                            frameWidth = width,
                            frameHeight = height,
                            rotationDegrees = rotationDegrees
                        )
                    )
                } else {
                    val cleaned = extracted.fullText.trim()
                    onResult(
                        OcrResult(
                            fullText = cleaned,
                            blocks = extracted.blocks,
                            meanConfidence = extracted.meanConfidence,
                            processingTimeMs = elapsedMs,
                            containsEnglish = containsEnglishScript(cleaned),
                            frameWidth = width,
                            frameHeight = height,
                            rotationDegrees = rotationDegrees
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            closeImageProxyOnce()
            val ex = if (t is Exception) t else RuntimeException("ML Kit process invocation failed", t)
            onFailure(ex)
        }
    }

    override fun close() {
        synchronized(engineLock) {
            try {
                gateway?.close()
            } catch (_: Throwable) {
                // Ignore close failure
            } finally {
                gateway = null
                isInitialized = false
            }
        }
    }
}
