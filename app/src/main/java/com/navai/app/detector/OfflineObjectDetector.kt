package com.navai.app.detector

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Breakdown of measured durations for a single detection pass.
 */
data class DetectorTiming(
    val inputPrepDurationNanos: Long,
    val inferenceDurationNanos: Long,
    val parsingDurationNanos: Long
)

/**
 * Encapsulates detected objects and their pipeline execution timing.
 */
data class DetectionResult(
    val detections: List<DetectedObject>,
    val timing: DetectorTiming
)

/**
 * On-device object detector powered by EfficientDet-Lite0 INT8 and TensorFlow Lite.
 * Operates completely offline with zero network connectivity or external services.
 * Instrumented with high-precision monotonic timing.
 */
class OfflineObjectDetector(
    private val context: Context,
    private val modelFileName: String = "efficientdet_lite0_int8.tflite"
) : AutoCloseable {

    companion object {
        const val INPUT_SIZE = 320
        const val NUM_DETECTIONS = 25
        const val MIN_BOX_DIMENSION = 0.02f
        const val CLASS_ID_TOLERANCE = 0.1f

        /**
         * Pure-Kotlin parser for EfficientDet-Lite0 TFLite output tensors.
         * Validates finiteness, score bounds [0..1], class index rounding, and non-degenerate bounding boxes.
         */
        fun parseModelOutputs(
            outputLocations: Array<Array<FloatArray>>,
            outputClasses: Array<FloatArray>,
            outputScores: Array<FloatArray>,
            outputCount: FloatArray,
            maxDetections: Int = NUM_DETECTIONS
        ): List<DetectedObject> {
            val rawCount = outputCount.firstOrNull() ?: return emptyList()
            if (!rawCount.isFinite()) return emptyList()
            val totalDetections = rawCount.roundToInt().coerceIn(0, maxDetections)
            val results = mutableListOf<DetectedObject>()

            for (i in 0 until totalDetections) {
                val score = outputScores[0].getOrElse(i) { Float.NaN }
                if (!score.isFinite() || score < 0f || score > 1f) continue

                val rawClassId = outputClasses[0].getOrElse(i) { Float.NaN }
                if (!rawClassId.isFinite()) continue
                val classId = rawClassId.roundToInt()
                if (classId < 0 || abs(rawClassId - classId) > CLASS_ID_TOLERANCE) continue

                val coords = outputLocations[0].getOrNull(i) ?: continue
                if (coords.size < 4) continue
                val ymin = coords[0]
                val xmin = coords[1]
                val ymax = coords[2]
                val xmax = coords[3]
                if (!ymin.isFinite() || !xmin.isFinite() || !ymax.isFinite() || !xmax.isFinite()) continue

                val left = xmin.coerceIn(0f, 1f)
                val top = ymin.coerceIn(0f, 1f)
                val right = xmax.coerceIn(0f, 1f)
                val bottom = ymax.coerceIn(0f, 1f)

                if (right - left < MIN_BOX_DIMENSION || bottom - top < MIN_BOX_DIMENSION) continue

                val boundingBox = BoundingBox(
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom
                )

                val category = CocoLabelMap.categorize(classId)
                val label = CocoLabelMap.getLabel(classId)
                val position = PositionAnalyzer.getPosition(boundingBox)

                results.add(
                    DetectedObject(
                        category = category,
                        label = label,
                        confidence = score,
                        position = position,
                        boundingBox = boundingBox,
                        classId = classId
                    )
                )
            }

            return results
        }
    }

    private var interpreter: Interpreter? = null
    private var isInitialized = false

    // Pre-allocated input buffer (1 * 320 * 320 * 3 bytes for UINT8)
    private val inputBuffer = ByteBuffer.allocateDirect(1 * INPUT_SIZE * INPUT_SIZE * 3).apply {
        order(ByteOrder.nativeOrder())
    }

    // Pre-allocated output containers
    private val outputLocations = Array(1) { Array(NUM_DETECTIONS) { FloatArray(4) } }
    private val outputClasses = Array(1) { FloatArray(NUM_DETECTIONS) }
    private val outputScores = Array(1) { FloatArray(NUM_DETECTIONS) }
    private val outputCount = FloatArray(1)

    private val outputMap = mutableMapOf<Int, Any>()

    internal fun appContextOrNull(): Context? = try {
        context.applicationContext ?: context
    } catch (_: Throwable) {
        context
    }

    fun initialize(): Boolean {
        if (isInitialized && interpreter != null) return true

        return try {
            val assetFd = context.assets.openFd(modelFileName)
            val inputStream = FileInputStream(assetFd.fileDescriptor)
            val fileChannel = inputStream.channel
            val startOffset = assetFd.startOffset
            val declaredLength = assetFd.declaredLength
            val modelByteBuffer = fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)

            val options = Interpreter.Options().apply {
                setNumThreads(2)
            }
            val createdInterpreter = Interpreter(modelByteBuffer, options)

            if (!validateTensorShapes(createdInterpreter)) {
                createdInterpreter.close()
                isInitialized = false
                return false
            }

            interpreter = createdInterpreter
            outputMap[0] = outputLocations
            outputMap[1] = outputClasses
            outputMap[2] = outputScores
            outputMap[3] = outputCount

            isInitialized = true
            true
        } catch (_: Exception) {
            isInitialized = false
            false
        }
    }

    private fun validateTensorShapes(interp: Interpreter): Boolean {
        if (interp.inputTensorCount < 1 || interp.outputTensorCount < 4) return false
        val inShape = interp.getInputTensor(0).shape()
        if (!inShape.contentEquals(intArrayOf(1, INPUT_SIZE, INPUT_SIZE, 3))) return false
        val locShape = interp.getOutputTensor(0).shape()
        val clsShape = interp.getOutputTensor(1).shape()
        val scoreShape = interp.getOutputTensor(2).shape()
        val countShape = interp.getOutputTensor(3).shape()
        return locShape.contentEquals(intArrayOf(1, NUM_DETECTIONS, 4)) &&
            clsShape.contentEquals(intArrayOf(1, NUM_DETECTIONS)) &&
            scoreShape.contentEquals(intArrayOf(1, NUM_DETECTIONS)) &&
            countShape.contentEquals(intArrayOf(1))
    }

    /**
     * Executes inference on the supplied Bitmap and returns detections with precise execution timing.
     */
    fun detectWithTiming(bitmap: Bitmap): DetectionResult {
        val interp = interpreter ?: return DetectionResult(
            detections = emptyList(),
            timing = DetectorTiming(0L, 0L, 0L)
        )

        // 1. Measure input preparation duration
        val tInputPrepStart = VisionPerformanceTracker.currentMonotonicNanos()
        val scaled = if (bitmap.width != INPUT_SIZE || bitmap.height != INPUT_SIZE) {
            Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true)
        } else {
            bitmap
        }

        prepareInputBuffer(scaled)

        if (scaled != bitmap) {
            scaled.recycle()
        }
        val tInputPrepEnd = VisionPerformanceTracker.currentMonotonicNanos()

        // 2. Measure pure TensorFlow Lite inference duration
        val tInferenceStart = VisionPerformanceTracker.currentMonotonicNanos()
        interp.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputMap)
        val tInferenceEnd = VisionPerformanceTracker.currentMonotonicNanos()

        // 3. Measure detection output parsing duration
        val tParsingStart = VisionPerformanceTracker.currentMonotonicNanos()
        val results = parseModelOutputs(
            outputLocations = outputLocations,
            outputClasses = outputClasses,
            outputScores = outputScores,
            outputCount = outputCount,
            maxDetections = NUM_DETECTIONS
        )
        val tParsingEnd = VisionPerformanceTracker.currentMonotonicNanos()

        return DetectionResult(
            detections = results,
            timing = DetectorTiming(
                inputPrepDurationNanos = (tInputPrepEnd - tInputPrepStart).coerceAtLeast(0L),
                inferenceDurationNanos = (tInferenceEnd - tInferenceStart).coerceAtLeast(0L),
                parsingDurationNanos = (tParsingEnd - tParsingStart).coerceAtLeast(0L)
            )
        )
    }

    /**
     * Executes inference on the supplied Bitmap and extracts detected objects.
     */
    fun detect(bitmap: Bitmap): List<DetectedObject> {
        return detectWithTiming(bitmap).detections
    }

    private fun prepareInputBuffer(bitmap: Bitmap) {
        inputBuffer.rewind()
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

        for (pixel in pixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            inputBuffer.put(r.toByte())
            inputBuffer.put(g.toByte())
            inputBuffer.put(b.toByte())
        }
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
        isInitialized = false
    }
}
