package com.navai.app.camera

import android.graphics.Matrix
import android.graphics.Rect
import android.media.Image
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.ExifData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class CameraFrameManagerTest {

    private class FakeImageProxy(
        private val frameWidth: Int = 1280,
        private val frameHeight: Int = 720,
        private val rotation: Int = 90
    ) : ImageProxy {
        var closeCount = 0
            private set

        private val fakeInfo = object : ImageInfo {
            override fun getTagBundle(): TagBundle = TagBundle.emptyBundle()
            override fun getTimestamp(): Long = 123456L
            override fun getRotationDegrees(): Int = rotation
            override fun getSensorToBufferTransformMatrix(): Matrix = Matrix()
            override fun populateExifData(exifBuilder: ExifData.Builder) {}
        }

        override fun close() {
            closeCount++
        }

        override fun getCropRect(): Rect = Rect(0, 0, frameWidth, frameHeight)
        override fun setCropRect(rect: Rect?) {}
        override fun getFormat(): Int = 35
        override fun getHeight(): Int = frameHeight
        override fun getWidth(): Int = frameWidth
        override fun getPlanes(): Array<ImageProxy.PlaneProxy> = emptyArray()
        override fun getImageInfo(): ImageInfo = fakeInfo
        @androidx.camera.core.ExperimentalGetImage
        override fun getImage(): Image? = null
    }

    private lateinit var frameManager: CameraFrameManager

    @Before
    fun setUp() {
        frameManager = CameraFrameManager()
    }

    @Test
    fun getLatestFrameAndClear_atomicallyRetrievesAndClears() {
        assertFalse(frameManager.hasLatestFrame())
        assertNull(frameManager.getLatestFrameAndClear())
    }

    @Test
    fun pauseAndClear_clearsStoredFrame() {
        frameManager.pause()
        assertFalse(frameManager.hasLatestFrame())
        assertNull(frameManager.getLatestFrameAndClear())

        frameManager.resume()
        assertFalse(frameManager.hasLatestFrame())
    }

    @Test
    fun ocrModeForwardsOriginalImageProxyWithoutPrematureCloseOrObjectDetectionBuffering() {
        val received = mutableListOf<ImageProxy>()
        frameManager.setOcrImageProxyConsumer { proxy ->
            received.add(proxy)
        }
        frameManager.setProcessingMode(FrameProcessingMode.OCR)
        frameManager.resume()

        val imageProxy = FakeImageProxy(1280, 720, 90)
        frameManager.analyze(imageProxy)

        assertEquals(1, received.size)
        assertSame(imageProxy, received[0])
        assertEquals(0, imageProxy.closeCount) // Consumer owns lifecycle
        assertFalse(frameManager.hasLatestFrame())
    }

    @Test
    fun ocrModeClosesImageProxyImmediatelyWhenPausedOrConsumerMissing() {
        frameManager.setProcessingMode(FrameProcessingMode.OCR)
        val noConsumerProxy = FakeImageProxy()
        frameManager.analyze(noConsumerProxy)
        assertEquals(1, noConsumerProxy.closeCount)

        var called = false
        frameManager.setOcrImageProxyConsumer { called = true }
        frameManager.pause()
        val pausedProxy = FakeImageProxy()
        frameManager.analyze(pausedProxy)
        assertFalse(called)
        assertEquals(1, pausedProxy.closeCount)
    }
}
