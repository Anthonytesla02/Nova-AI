package com.nova.assistant.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import kotlin.math.roundToInt

data class WeatherDaySummary(
    val dateIso: String,
    val condition: String,
    val tempHigh: Double?,
    val tempLow: Double?,
    val precipChancePct: Int?
)

data class WeatherReport(
    val placeLabel: String,
    val temperatureUnitSymbol: String,
    val currentTemp: Double?,
    val feelsLikeTemp: Double?,
    val currentCondition: String,
    val windSpeedKmh: Double?,
    val humidityPct: Int?,
    val nextHoursSummary: String?,
    val daily: List<WeatherDaySummary>
)

data class GeocodedPlace(
    val name: String,
    val latitude: Double,
    val longitude: Double
)

object WeatherFormatter {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun prefersFahrenheit(locale: Locale = Locale.getDefault()): Boolean {
        return locale.country.uppercase(Locale.US) in setOf("US", "BS", "BZ", "KY", "PW", "LR", "FM", "MH")
    }

    fun describeWmoCode(code: Int?): String {
        return when (code) {
            0 -> "clear sky"
            1 -> "mainly clear"
            2 -> "partly cloudy"
            3 -> "overcast"
            45, 48 -> "foggy"
            51 -> "light drizzle"
            53 -> "moderate drizzle"
            55 -> "dense drizzle"
            56, 57 -> "freezing drizzle"
            61 -> "light rain"
            63 -> "moderate rain"
            65 -> "heavy rain"
            66, 67 -> "freezing rain"
            71 -> "light snow"
            73 -> "moderate snow"
            75 -> "heavy snow"
            77 -> "snow grains"
            80 -> "slight rain showers"
            81 -> "moderate rain showers"
            82 -> "heavy rain showers"
            85, 86 -> "snow showers"
            95 -> "thunderstorm"
            96, 99 -> "thunderstorm with hail"
            else -> "mixed conditions"
        }
    }

    fun parseOpenMeteoGeocoding(rawJson: String): GeocodedPlace? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val first = runCatching { root["results"]?.jsonArray?.firstOrNull()?.jsonObject }.getOrNull() ?: return null
        val name = first["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val admin1 = first["admin1"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val country = first["country"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val lat = first["latitude"]?.jsonPrimitive?.doubleOrNull ?: return null
        val lon = first["longitude"]?.jsonPrimitive?.doubleOrNull ?: return null

        val label = listOfNotNull(name, admin1, country).distinct().joinToString(", ")
        return GeocodedPlace(name = label, latitude = lat, longitude = lon)
    }

    fun parseOpenMeteoForecast(
        rawJson: String,
        placeLabel: String,
        useFahrenheit: Boolean
    ): WeatherReport? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val current = runCatching { root["current"]?.jsonObject }.getOrNull() ?: return null
        val currentUnits = runCatching { root["current_units"]?.jsonObject }.getOrNull()

        val unitSymbol = currentUnits?.get("temperature_2m")?.jsonPrimitive?.contentOrNull
            ?: if (useFahrenheit) "°F" else "°C"

        val currentTemp = current["temperature_2m"]?.jsonPrimitive?.doubleOrNull
        val feelsLike = current["apparent_temperature"]?.jsonPrimitive?.doubleOrNull
        val weatherCode = current["weather_code"]?.jsonPrimitive?.intOrNull
        val wind = current["wind_speed_10m"]?.jsonPrimitive?.doubleOrNull
        val humidity = current["relative_humidity_2m"]?.jsonPrimitive?.intOrNull

        val hourly = runCatching { root["hourly"]?.jsonObject }.getOrNull()
        val hourlyPrecip = runCatching { hourly?.get("precipitation_probability")?.jsonArray }.getOrNull()
        val hourlyCodes = runCatching { hourly?.get("weather_code")?.jsonArray }.getOrNull()
        val hourlyTemps = runCatching { hourly?.get("temperature_2m")?.jsonArray }.getOrNull()

        val peakRainNextHours = (0 until minOf(12, hourlyPrecip?.size ?: 0))
            .mapNotNull { idx -> hourlyPrecip?.getOrNull(idx)?.jsonPrimitive?.intOrNull }
            .maxOrNull()

        val upcomingTemp = hourlyTemps?.getOrNull(4)?.jsonPrimitive?.doubleOrNull
        val upcomingCode = hourlyCodes?.getOrNull(4)?.jsonPrimitive?.intOrNull

        val nextHoursSummary = buildString {
            if (upcomingTemp != null && upcomingCode != null) {
                append("Later today looks ${describeWmoCode(upcomingCode)} around ${upcomingTemp.roundToInt()}$unitSymbol")
                if (peakRainNextHours != null && peakRainNextHours >= 20) {
                    append(" with up to $peakRainNextHours% chance of precipitation.")
                } else {
                    append(".")
                }
            } else if (peakRainNextHours != null && peakRainNextHours >= 20) {
                append("Up to $peakRainNextHours% chance of rain over the next several hours.")
            }
        }.ifBlank { null }

        val dailyObj = runCatching { root["daily"]?.jsonObject }.getOrNull()
        val dates = runCatching { dailyObj?.get("time")?.jsonArray }.getOrNull()
        val maxTemps = runCatching { dailyObj?.get("temperature_2m_max")?.jsonArray }.getOrNull()
        val minTemps = runCatching { dailyObj?.get("temperature_2m_min")?.jsonArray }.getOrNull()
        val dailyCodes = runCatching { dailyObj?.get("weather_code")?.jsonArray }.getOrNull()
        val dailyPrecip = runCatching { dailyObj?.get("precipitation_probability_max")?.jsonArray }.getOrNull()

        val days = mutableListOf<WeatherDaySummary>()
        val dayCount = dates?.size ?: 0
        for (i in 0 until minOf(7, dayCount)) {
            val dateIso = dates?.getOrNull(i)?.jsonPrimitive?.contentOrNull ?: continue
            days += WeatherDaySummary(
                dateIso = dateIso,
                condition = describeWmoCode(dailyCodes?.getOrNull(i)?.jsonPrimitive?.intOrNull),
                tempHigh = maxTemps?.getOrNull(i)?.jsonPrimitive?.doubleOrNull,
                tempLow = minTemps?.getOrNull(i)?.jsonPrimitive?.doubleOrNull,
                precipChancePct = dailyPrecip?.getOrNull(i)?.jsonPrimitive?.intOrNull
            )
        }

        return WeatherReport(
            placeLabel = placeLabel,
            temperatureUnitSymbol = unitSymbol,
            currentTemp = currentTemp,
            feelsLikeTemp = feelsLike,
            currentCondition = describeWmoCode(weatherCode),
            windSpeedKmh = wind,
            humidityPct = humidity,
            nextHoursSummary = nextHoursSummary,
            daily = days
        )
    }

    fun formatSpokenReport(report: WeatherReport, timeframeHint: String? = null): String {
        val hint = timeframeHint?.trim()?.lowercase().orEmpty()
        val unit = report.temperatureUnitSymbol
        val today = report.daily.getOrNull(0)
        val tomorrow = report.daily.getOrNull(1)

        if (hint.contains("tomorrow") && tomorrow != null) {
            val high = tomorrow.tempHigh?.roundToInt()?.let { "$it$unit" } ?: "mild"
            val low = tomorrow.tempLow?.roundToInt()?.let { "$it$unit" } ?: "cool"
            val rain = tomorrow.precipChancePct?.let { " with a $it% chance of precipitation" }.orEmpty()
            return "Tomorrow in ${report.placeLabel}, expect ${tomorrow.condition} with a high of $high and a low of $low$rain."
        }

        if ((hint.contains("week") || hint.contains("forecast") || hint.contains("7 day") || hint.contains("next few days")) &&
            report.daily.size >= 3
        ) {
            val upcoming = report.daily.take(3).mapIndexed { idx, day ->
                val dayName = when (idx) {
                    0 -> "Today"
                    1 -> "Tomorrow"
                    else -> day.dateIso
                }
                val hi = day.tempHigh?.roundToInt()?.let { "$it$unit" } ?: "?"
                "$dayName: ${day.condition}, high $hi"
            }.joinToString("; ")
            return "Here is the forecast for ${report.placeLabel}. $upcoming."
        }

        val tempNow = report.currentTemp?.roundToInt()?.let { "$it$unit" } ?: "currently mild"
        val feelsPart = report.feelsLikeTemp?.roundToInt()?.let { " (feels like $it$unit)" }.orEmpty()
        val todayRange = if (today?.tempHigh != null && today.tempLow != null) {
            " Today's high is ${today.tempHigh.roundToInt()}$unit and the low is ${today.tempLow.roundToInt()}$unit."
        } else {
            ""
        }
        val nextPart = report.nextHoursSummary?.let { " $it" }.orEmpty()
        return "In ${report.placeLabel}, it's $tempNow$feelsPart and ${report.currentCondition}.$todayRange$nextPart".trim()
    }
}
