package com.navai.app.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.navai.app.detector.VisionPerformanceTracker
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Defines which downstream vision pipeline consumes frames from the single CameraX session.
 */
enum class FrameProcessingMode {
    IDLE,
    OBJECT_DETECTION,
    OCR
}

/**
 * Carrier for preprocessed camera frame bitmaps and high-precision monotonic timing metadata.
 */
data class TimestampedFrame(
    val bitmap: Bitmap,
    val frameArrivalNanos: Long,
    val preprocessEndNanos: Long,
    val sensorTimestampNanos: Long,
    val isSensorTimebaseCompatible: Boolean,
    val frameTimestampMs: Long = System.currentTimeMillis()
)

/**
 * CameraX ImageAnalysis analyzer maintaining frame routing for the active processing mode
 * (Object Detection or OCR) on a single CameraX session:
 *
 * - OBJECT_DETECTION: formats frames into 320x320 upright Bitmaps (existing pipeline).
 * - OCR: passes original CameraX [ImageProxy] directly (without Bitmap conversion, scaling,
 *   or compression) to the registered OCR consumer, which owns closing the [ImageProxy].
 * - IDLE: drops frames immediately.
 */
class CameraFrameManager : ImageAnalysis.Analyzer {

    companion object {
        const val TARGET_DIMENSION = 320
    }

    private val latestFrame = AtomicReference<TimestampedFrame?>(null)
    private val processingMode = AtomicReference(FrameProcessingMode.OBJECT_DETECTION)
    private val isPaused = AtomicBoolean(false)
    private val isConverting = AtomicBoolean(false)

    @Volatile
    private var ocrImageProxyConsumer: ((ImageProxy) -> Unit)? = null

    fun setOcrImageProxyConsumer(consumer: ((ImageProxy) -> Unit)?) {
        ocrImageProxyConsumer = consumer
    }

    fun setProcessingMode(mode: FrameProcessingMode) {
        val previousMode = processingMode.getAndSet(mode)
        if (previousMode != mode && mode != FrameProcessingMode.OBJECT_DETECTION) {
            clearObjectDetectionFrame()
        }
    }

    fun getProcessingMode(): FrameProcessingMode = processingMode.get()

    fun pause() {
        isPaused.set(true)
        clear()
    }

    fun resume() {
        isPaused.set(false)
    }

    fun clear() {
        clearObjectDetectionFrame()
    }

    private fun clearObjectDetectionFrame() {
        val old = latestFrame.getAndSet(null)
        old?.bitmap?.recycle()
    }

    fun getLatestFrameAndClear(): Bitmap? {
        return latestFrame.getAndSet(null)?.bitmap
    }

    fun getLatestFrameCarrierAndClear(): TimestampedFrame? {
        return latestFrame.getAndSet(null)
    }

    fun hasLatestFrame(): Boolean = latestFrame.get() != null

    override fun analyze(imageProxy: ImageProxy) {
        val activeMode = processingMode.get()
        if (isPaused.get() || activeMode == FrameProcessingMode.IDLE) {
            imageProxy.close()
            return
        }

        if (activeMode == FrameProcessingMode.OCR) {
            val consumer = ocrImageProxyConsumer
            if (consumer == null) {
                imageProxy.close()
                return
            }
            // Ownership of imageProxy transfers to the OCR consumer, which guarantees exact-once close.
            consumer.invoke(imageProxy)
            return
        }

        if (!isConverting.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val arrivalNanos = VisionPerformanceTracker.currentMonotonicNanos()
        val sensorNanos = try {
            imageProxy.imageInfo.timestamp
        } catch (_: Exception) {
            0L
        }
        val isSensorCompatible = VisionPerformanceTracker.isSensorTimestampCompatible(sensorNanos, arrivalNanos)

        try {
            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
            val rawBitmap = imageProxy.toBitmap()

            // 1. Rotate to upright orientation if required
            val rotatedBitmap = if (rotationDegrees != 0) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                val rotated = Bitmap.createBitmap(
                    rawBitmap,
                    0,
                    0,
                    rawBitmap.width,
                    rawBitmap.height,
                    matrix,
                    true
                )
                if (rotated != rawBitmap) {
                    rawBitmap.recycle()
                }
                rotated
            } else {
                rawBitmap
            }

            // 2. Resize to 320x320 for object detection
            val finalBitmap = if (rotatedBitmap.width != TARGET_DIMENSION || rotatedBitmap.height != TARGET_DIMENSION) {
                val scaled = Bitmap.createScaledBitmap(rotatedBitmap, TARGET_DIMENSION, TARGET_DIMENSION, true)
                if (scaled != rotatedBitmap) {
                    rotatedBitmap.recycle()
                }
                scaled
            } else {
                rotatedBitmap
            }

            val preprocessEndNanos = VisionPerformanceTracker.currentMonotonicNanos()
            val frameTimestampMs = System.currentTimeMillis()

            // Re-check pause & mode state after bitmap conversion so stopped/switched sessions never queue stale frames
            val postMode = processingMode.get()
            if (isPaused.get() || postMode != FrameProcessingMode.OBJECT_DETECTION) {
                finalBitmap.recycle()
                return
            }

            val timestampedFrame = TimestampedFrame(
                bitmap = finalBitmap,
                frameArrivalNanos = arrivalNanos,
                preprocessEndNanos = preprocessEndNanos,
                sensorTimestampNanos = sensorNanos,
                isSensorTimebaseCompatible = isSensorCompatible,
                frameTimestampMs = frameTimestampMs
            )

            // 3. Atomically update active slot (recycling previous unused bitmap)
            val previous = latestFrame.getAndSet(timestampedFrame)
            previous?.bitmap?.recycle()
        } catch (_: Exception) {
            // Drop damaged frame
        } finally {
            isConverting.set(false)
            imageProxy.close()
        }
    }
}
