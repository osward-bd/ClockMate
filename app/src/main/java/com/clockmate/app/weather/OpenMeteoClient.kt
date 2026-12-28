package com.clockmate.app.weather

import com.clockmate.app.model.WeatherCondition
import com.clockmate.app.model.WeatherState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class OpenMeteoClient {

    data class CityResult(
        val name: String,
        val country: String,
        val admin1: String?,
        val latitude: Double,
        val longitude: Double
    ) {
        fun displayLabel(): String {
            return listOfNotNull(
                name.takeIf { it.isNotBlank() },
                admin1?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) },
                country.takeIf { it.isNotBlank() }
            ).joinToString(", ")
        }
    }

    suspend fun searchCities(query: String): List<CityResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        try {
            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val endpoint =
                "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
            val body = httpGet(endpoint) ?: return@withContext emptyList()
            parseGeocodingJson(body)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchCurrentWeather(
        cityName: String,
        latitude: Double,
        longitude: Double
    ): WeatherState? = withContext(Dispatchers.IO) {
        try {
            val latStr = String.format(Locale.US, "%.4f", latitude)
            val lonStr = String.format(Locale.US, "%.4f", longitude)
            val endpoint =
                "https://api.open-meteo.com/v1/forecast?latitude=$latStr&longitude=$lonStr" +
                    "&current=temperature_2m,weather_code,is_day" +
                    "&daily=sunrise,sunset&forecast_days=1&timezone=auto"
            val body = httpGet(endpoint) ?: return@withContext null
            parseWeatherJson(
                json = body,
                cityName = cityName,
                lat = latitude,
                lon = longitude,
                nowMs = System.currentTimeMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseGeocodingJson(json: String): List<CityResult> {
        if (json.isBlank()) return emptyList()
        return try {
            val root = JSONObject(json)
            val results = root.optJSONArray("results") ?: return emptyList()
            val list = ArrayList<CityResult>(results.length())
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (item.isNull("name") || item.isNull("latitude") || item.isNull("longitude")) {
                    continue
                }
                val name = item.optString("name", "").trim()
                if (name.isEmpty()) continue
                val lat = item.optDouble("latitude", Double.NaN)
                val lon = item.optDouble("longitude", Double.NaN)
                if (!lat.isFinite() || !lon.isFinite()) continue
                val country = if (item.isNull("country")) "" else item.optString("country", "").trim()
                val admin1 = if (item.isNull("admin1")) {
                    null
                } else {
                    item.optString("admin1", "").trim().takeIf { it.isNotEmpty() }
                }
                list.add(
                    CityResult(
                        name = name,
                        country = country,
                        admin1 = admin1,
                        latitude = lat,
                        longitude = lon
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseWeatherJson(
        json: String,
        cityName: String,
        lat: Double,
        lon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): WeatherState? {
        if (json.isBlank()) return null
        return try {
            val root = JSONObject(json)
            val current = root.optJSONObject("current") ?: return null
            if (!current.has("temperature_2m") || current.isNull("temperature_2m")) {
                return null
            }
            val temperature = current.optDouble("temperature_2m", Double.NaN)
            if (!temperature.isFinite()) return null

            val weatherCode = if (current.has("weather_code") && !current.isNull("weather_code")) {
                current.optInt("weather_code", 0)
            } else {
                0
            }
            val isDay = if (current.has("is_day") && !current.isNull("is_day")) {
                current.optInt("is_day", 1) == 1
            } else {
                true
            }

            val daily = root.optJSONObject("daily")
            val sunriseRaw = daily?.optJSONArray("sunrise")
                ?.takeIf { it.length() > 0 && !it.isNull(0) }
                ?.optString(0)
            val sunsetRaw = daily?.optJSONArray("sunset")
                ?.takeIf { it.length() > 0 && !it.isNull(0) }
                ?.optString(0)
            val sunriseMinuteOfDay = parseIsoMinuteOfDay(sunriseRaw) ?: DEFAULT_SUNRISE_MINUTE
            val sunsetMinuteOfDay = parseIsoMinuteOfDay(sunsetRaw) ?: DEFAULT_SUNSET_MINUTE

            WeatherState(
                cityName = cityName,
                latitude = lat,
                longitude = lon,
                temperatureCelsius = temperature,
                weatherCondition = mapWmoCode(weatherCode),
                isDaylight = isDay,
                lastUpdatedEpochMs = nowMs,
                isManualFallback = false,
                sunriseMinuteOfDay = sunriseMinuteOfDay,
                sunsetMinuteOfDay = sunsetMinuteOfDay
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Parses an Open-Meteo ISO local timestamp such as `"2026-12-28T06:18"` (or with seconds)
     * into minutes since midnight (`0..1439`). Returns `null` if absent or malformed.
     */
    fun parseIsoMinuteOfDay(isoTimestamp: String?): Int? {
        if (isoTimestamp.isNullOrBlank()) return null
        val trimmed = isoTimestamp.trim()
        val tIndex = trimmed.indexOf('T').let { if (it >= 0) it else trimmed.indexOf('t') }
        if (tIndex < 0 || tIndex + 1 >= trimmed.length) return null
        val timePart = trimmed.substring(tIndex + 1)
        val segments = timePart.split(':')
        if (segments.size < 2) return null
        val hour = segments[0].toIntOrNull() ?: return null
        val minuteStr = segments[1].takeWhile { it.isDigit() }
        val minute = minuteStr.toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    fun mapWmoCode(code: Int): WeatherCondition {
        return when (code) {
            0 -> WeatherCondition.CLEAR
            1, 2 -> WeatherCondition.PARTLY_CLOUDY
            3, 45, 48 -> WeatherCondition.OVERCAST
            in 51..67, in 80..82 -> WeatherCondition.RAIN
            in 71..77, in 85..86 -> WeatherCondition.SNOW
            in 95..99 -> WeatherCondition.THUNDERSTORM
            else -> WeatherCondition.PARTLY_CLOUDY
        }
    }

    private fun httpGet(urlString: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "ClockMate-Android/1.0")
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                return null
            }
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                reader.readText()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 6_000
        const val DEFAULT_SUNRISE_MINUTE = 360
        const val DEFAULT_SUNSET_MINUTE = 1080
    }
}
