package com.navai.app.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCodeInterpreterTest {

    @Test
    fun testClearWeatherInterpretation() {
        val clear = WeatherCodeInterpreter.interpret(0)
        assertEquals("clear skies", clear.shortCondition)
        assertEquals("clear skies", clear.accessibleDescription)

        val mainlyClear = WeatherCodeInterpreter.interpret(1)
        assertEquals("mainly clear skies", mainlyClear.shortCondition)
    }

    @Test
    fun testCloudyWeatherInterpretation() {
        val partlyCloudy = WeatherCodeInterpreter.interpret(2)
        assertEquals("partly cloudy skies", partlyCloudy.shortCondition)

        val overcast = WeatherCodeInterpreter.interpret(3)
        assertEquals("overcast skies", overcast.shortCondition)
    }

    @Test
    fun testFogInterpretation() {
        val fog = WeatherCodeInterpreter.interpret(45)
        assertEquals("foggy conditions", fog.shortCondition)

        val rimeFog = WeatherCodeInterpreter.interpret(48)
        assertEquals("depositing rime fog", rimeFog.shortCondition)
    }

    @Test
    fun testDrizzleAndRainInterpretation() {
        val lightDrizzle = WeatherCodeInterpreter.interpret(51)
        assertEquals("light drizzle", lightDrizzle.shortCondition)

        val slightRain = WeatherCodeInterpreter.interpret(61)
        assertEquals("slight rain", slightRain.shortCondition)

        val moderateRain = WeatherCodeInterpreter.interpret(63)
        assertEquals("moderate rain", moderateRain.shortCondition)

        val heavyRain = WeatherCodeInterpreter.interpret(65)
        assertEquals("heavy rain", heavyRain.shortCondition)
    }

    @Test
    fun testShowersAndThunderstormsInterpretation() {
        val violentShowers = WeatherCodeInterpreter.interpret(82)
        assertEquals("violent rain showers", violentShowers.shortCondition)

        val thunderstorm = WeatherCodeInterpreter.interpret(95)
        assertEquals("thunderstorm", thunderstorm.shortCondition)

        val thunderstormWithHail = WeatherCodeInterpreter.interpret(99)
        assertEquals("thunderstorm with heavy hail", thunderstormWithHail.shortCondition)
    }

    @Test
    fun testUnknownCodeFallback() {
        val unknown = WeatherCodeInterpreter.interpret(999)
        assertTrue(unknown.shortCondition.isNotBlank())
        assertEquals("typical seasonal conditions", unknown.shortCondition)
    }
}
