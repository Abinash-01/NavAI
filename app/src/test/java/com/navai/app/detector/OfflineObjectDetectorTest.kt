package com.navai.app.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineObjectDetectorTest {

    private fun emptyOutputs(n: Int = 5): QuadOutput {
        return QuadOutput(
            locations = Array(1) { Array(n) { FloatArray(4) } },
            classes = Array(1) { FloatArray(n) },
            scores = Array(1) { FloatArray(n) },
            count = floatArrayOf(0f)
        )
    }

    private data class QuadOutput(
        val locations: Array<Array<FloatArray>>,
        val classes: Array<FloatArray>,
        val scores: Array<FloatArray>,
        val count: FloatArray
    )

    @Test
    fun testParseValidCarAndPersonOutputs() {
        val out = emptyOutputs()
        out.count[0] = 2f
        // Slot 0: person ahead
        out.locations[0][0] = floatArrayOf(0.1f, 0.35f, 0.9f, 0.65f)
        out.classes[0][0] = 0.0f
        out.scores[0][0] = 0.87f
        // Slot 1: car on right
        out.locations[0][1] = floatArrayOf(0.3f, 0.70f, 0.8f, 0.95f)
        out.classes[0][1] = 2.0f
        out.scores[0][1] = 0.78f

        val parsed = OfflineObjectDetector.parseModelOutputs(
            outputLocations = out.locations,
            outputClasses = out.classes,
            outputScores = out.scores,
            outputCount = out.count,
            maxDetections = 5
        )

        assertEquals(2, parsed.size)
        assertEquals("person", parsed[0].label)
        assertEquals(0, parsed[0].classId)
        assertEquals(ObjectPosition.CENTRE, parsed[0].position)

        assertEquals("car", parsed[1].label)
        assertEquals(2, parsed[1].classId)
        assertTrue(parsed[1].category is DetectionCategory.Vehicle)
        assertEquals(ObjectPosition.RIGHT, parsed[1].position)
    }

    @Test
    fun testFloatClassIdDoesNotTruncateWronglyAndInvalidClassIdsRejected() {
        val out = emptyOutputs()
        out.count[0] = 3f

        // 2.99f must round to 3 (motorcycle), NOT truncate to 2 (car)
        out.locations[0][0] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][0] = 2.99f
        out.scores[0][0] = 0.80f

        // 2.50f is ambiguous (> 0.1f tolerance from integer) -> rejected
        out.locations[0][1] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][1] = 2.50f
        out.scores[0][1] = 0.80f

        // -1f is invalid -> rejected
        out.locations[0][2] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][2] = -1.0f
        out.scores[0][2] = 0.80f

        val parsed = OfflineObjectDetector.parseModelOutputs(
            outputLocations = out.locations,
            outputClasses = out.classes,
            outputScores = out.scores,
            outputCount = out.count,
            maxDetections = 5
        )

        assertEquals(1, parsed.size)
        assertEquals("motorcycle", parsed[0].label)
        assertEquals(3, parsed[0].classId)
    }

    @Test
    fun testCorruptScoresAndDegenerateBoxesAreRejected() {
        val out = emptyOutputs()
        out.count[0] = 4f

        // Slot 0: NaN score -> rejected
        out.locations[0][0] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][0] = 2f
        out.scores[0][0] = Float.NaN

        // Slot 1: Inverted box (xmax < xmin) -> rejected
        out.locations[0][1] = floatArrayOf(0.2f, 0.7f, 0.6f, 0.3f)
        out.classes[0][1] = 2f
        out.scores[0][1] = 0.9f

        // Slot 2: Tiny 0-area/degenerate box (< MIN_BOX_DIMENSION) -> rejected
        out.locations[0][2] = floatArrayOf(0.5f, 0.5f, 0.505f, 0.505f)
        out.classes[0][2] = 2f
        out.scores[0][2] = 0.9f

        // Slot 3: Score > 1.0 -> rejected
        out.locations[0][3] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][3] = 2f
        out.scores[0][3] = 1.5f

        val parsed = OfflineObjectDetector.parseModelOutputs(
            outputLocations = out.locations,
            outputClasses = out.classes,
            outputScores = out.scores,
            outputCount = out.count,
            maxDetections = 5
        )

        assertTrue(parsed.isEmpty())
    }

    @Test
    fun testNaNCountReturnsEmptyListSafely() {
        val out = emptyOutputs()
        out.count[0] = Float.NaN
        out.locations[0][0] = floatArrayOf(0.2f, 0.2f, 0.6f, 0.5f)
        out.classes[0][0] = 2f
        out.scores[0][0] = 0.9f

        val parsed = OfflineObjectDetector.parseModelOutputs(
            outputLocations = out.locations,
            outputClasses = out.classes,
            outputScores = out.scores,
            outputCount = out.count,
            maxDetections = 5
        )
        assertTrue(parsed.isEmpty())
    }
}
