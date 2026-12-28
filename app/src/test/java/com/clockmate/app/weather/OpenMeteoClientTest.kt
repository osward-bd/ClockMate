package com.clockmate.app.weather

import com.clockmate.app.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenMeteoClientTest {

    private val client = OpenMeteoClient()

    @Test
    fun parseGeocodingJson_parsesMultipleValidResults() {
        val json = """
            {
              "results": [
                {
                  "name": "Manila",
                  "country": "Philippines",
                  "admin1": "Metro Manila",
                  "latitude": 14.5995,
                  "longitude": 120.9842
                },
                {
                  "name": "Tokyo",
                  "country": "Japan",
                  "admin1": null,
                  "latitude": 35.6895,
                  "longitude": 139.6917
                },
                {
                  "name": "   ",
                  "country": "Invalid",
                  "latitude": 1.0,
                  "longitude": 2.0
                }
              ]
            }
        """.trimIndent()

        val results = client.parseGeocodingJson(json)
        assertEquals(2, results.size)

        assertEquals("Manila", results[0].name)
        assertEquals("Philippines", results[0].country)
        assertEquals("Metro Manila", results[0].admin1)
        assertEquals(14.5995, results[0].latitude, 0.0001)
        assertEquals(120.9842, results[0].longitude, 0.0001)

        assertEquals("Tokyo", results[1].name)
        assertEquals("Japan", results[1].country)
        assertNull(results[1].admin1)
        assertEquals(35.6895, results[1].latitude, 0.0001)
        assertEquals(139.6917, results[1].longitude, 0.0001)
    }

    @Test
    fun parseGeocodingJson_handlesEmptyMissingAndMalformedInput() {
        assertTrue(client.parseGeocodingJson("").isEmpty())
        assertTrue(client.parseGeocodingJson("   ").isEmpty())
        assertTrue(client.parseGeocodingJson("{}").isEmpty())
        assertTrue(client.parseGeocodingJson("""{"results": []}""").isEmpty())
        assertTrue(client.parseGeocodingJson("{not valid json").isEmpty())
        assertTrue(client.parseGeocodingJson("[]").isEmpty())
    }

    @Test
    fun parseWeatherJson_parsesDayAndNightPayloads() {
        val dayJson = """
            {
              "latitude": 14.6,
              "longitude": 120.98,
              "current": {
                "time": "2026-12-28T10:15",
                "temperature_2m": 29.4,
                "weather_code": 2,
                "is_day": 1
              }
            }
        """.trimIndent()

        val dayState = client.parseWeatherJson(
            json = dayJson,
            cityName = "Manila",
            lat = 14.5995,
            lon = 120.9842,
            nowMs = 1_700_000_000_000L
        )
        assertNotNull(dayState)
        assertEquals("Manila", dayState!!.cityName)
        assertEquals(14.5995, dayState.latitude, 0.0001)
        assertEquals(120.9842, dayState.longitude, 0.0001)
        assertEquals(29.4, dayState.temperatureCelsius, 0.0001)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, dayState.weatherCondition)
        assertTrue(dayState.isDaylight)
        assertEquals(1_700_000_000_000L, dayState.lastUpdatedEpochMs)
        assertFalse(dayState.isManualFallback)

        val nightJson = """
            {
              "current": {
                "temperature_2m": -4.2,
                "weather_code": 73,
                "is_day": 0
              }
            }
        """.trimIndent()

        val nightState = client.parseWeatherJson(
            json = nightJson,
            cityName = "Sapporo",
            lat = 43.0618,
            lon = 141.3545,
            nowMs = 1_700_000_010_000L
        )
        assertNotNull(nightState)
        assertEquals(-4.2, nightState!!.temperatureCelsius, 0.0001)
        assertEquals(WeatherCondition.SNOW, nightState.weatherCondition)
        assertFalse(nightState.isDaylight)
        assertFalse(nightState.isManualFallback)
    }

    @Test
    fun parseWeatherJson_returnsNullOnMalformedOrIncompleteJson() {
        assertNull(client.parseWeatherJson("", "Manila", 14.6, 120.98, 100L))
        assertNull(client.parseWeatherJson("   ", "Manila", 14.6, 120.98, 100L))
        assertNull(client.parseWeatherJson("{broken", "Manila", 14.6, 120.98, 100L))
        assertNull(client.parseWeatherJson("{}", "Manila", 14.6, 120.98, 100L))
        assertNull(client.parseWeatherJson("""{"current": {}}""", "Manila", 14.6, 120.98, 100L))
        assertNull(
            client.parseWeatherJson(
                """{"current": {"temperature_2m": null, "weather_code": 0}}""",
                "Manila",
                14.6,
                120.98,
                100L
            )
        )
    }

    @Test
    fun mapWmoCode_mapsAllWmoRangesAccurately() {
        assertEquals(WeatherCondition.CLEAR, client.mapWmoCode(0))

        for (code in listOf(1, 2)) {
            assertEquals("Code $code", WeatherCondition.PARTLY_CLOUDY, client.mapWmoCode(code))
        }

        for (code in listOf(3, 45, 48)) {
            assertEquals("Code $code", WeatherCondition.OVERCAST, client.mapWmoCode(code))
        }

        for (code in (51..67) + (80..82)) {
            assertEquals("Code $code", WeatherCondition.RAIN, client.mapWmoCode(code))
        }

        for (code in (71..77) + (85..86)) {
            assertEquals("Code $code", WeatherCondition.SNOW, client.mapWmoCode(code))
        }

        for (code in 95..99) {
            assertEquals("Code $code", WeatherCondition.THUNDERSTORM, client.mapWmoCode(code))
        }

        // Unknown / out-of-spec codes should fall back safely without throwing.
        assertEquals(WeatherCondition.PARTLY_CLOUDY, client.mapWmoCode(-1))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, client.mapWmoCode(10))
        assertEquals(WeatherCondition.PARTLY_CLOUDY, client.mapWmoCode(120))
    }
}
