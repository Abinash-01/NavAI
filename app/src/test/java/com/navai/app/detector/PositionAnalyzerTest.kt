package com.navai.app.detector

import org.junit.Assert.assertEquals
import org.junit.Test

class PositionAnalyzerTest {

    @Test
    fun testLeftPosition() {
        val leftBox = BoundingBox(0.05f, 0.1f, 0.25f, 0.8f) // center = 0.15f < 0.333f
        val pos = PositionAnalyzer.getPosition(leftBox)
        assertEquals(ObjectPosition.LEFT, pos)
        assertEquals("on the left", pos.spokenPhrase)
    }

    @Test
    fun testCentrePosition() {
        val centreBox = BoundingBox(0.4f, 0.1f, 0.6f, 0.8f) // center = 0.5f in 0.333..0.666
        val pos = PositionAnalyzer.getPosition(centreBox)
        assertEquals(ObjectPosition.CENTRE, pos)
        assertEquals("in the centre", pos.spokenPhrase)
    }

    @Test
    fun testRightPosition() {
        val rightBox = BoundingBox(0.7f, 0.1f, 0.9f, 0.8f) // center = 0.8f > 0.666f
        val pos = PositionAnalyzer.getPosition(rightBox)
        assertEquals(ObjectPosition.RIGHT, pos)
        assertEquals("on the right", pos.spokenPhrase)
    }
}
