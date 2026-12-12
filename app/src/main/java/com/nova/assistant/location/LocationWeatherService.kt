package com.nova.assistant.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.nova.assistant.domain.WeatherFormatter
import com.nova.assistant.domain.WeatherReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

sealed class WeatherLookupResult {
    data class Success(
        val report: WeatherReport,
        val spokenSummary: String
    ) : WeatherLookupResult()

    data class PermissionNeeded(val message: String) : WeatherLookupResult()
    data class Error(val message: String) : WeatherLookupResult()
}

class LocationWeatherService(private val context: Context) {

    private val appContext = context.applicationContext

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private data class CachedForecast(
        val key: String,
        val timestampMs: Long,
        val report: WeatherReport
    )

    @Volatile
    private var cachedForecast: CachedForecast? = null

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    suspend fun getWeather(
        explicitLocationQuery: String? = null,
        timeframeHint: String? = null
    ): WeatherLookupResult {
        val useFahrenheit = WeatherFormatter.prefersFahrenheit()
        val trimmedLocation = explicitLocationQuery?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals("here", true) &&
                !it.equals("current", true) &&
                !it.equals("my area", true) &&
                !it.equals("my location", true) &&
                !it.equals("local", true)
        }

        if (trimmedLocation != null) {
            val geocoded = geocodeCityQuery(trimmedLocation)
                ?: return WeatherLookupResult.Error("I couldn't find a location matching \"$trimmedLocation\".")
            val report = fetchForecastWithCache(
                lat = geocoded.latitude,
                lon = geocoded.longitude,
                placeLabel = geocoded.name,
                useFahrenheit = useFahrenheit
            ) ?: return WeatherLookupResult.Error("Weather data for ${geocoded.name} is temporarily unavailable.")

            return WeatherLookupResult.Success(
                report = report,
                spokenSummary = WeatherFormatter.formatSpokenReport(report, timeframeHint)
            )
        }

        if (!hasLocationPermission()) {
            return WeatherLookupResult.PermissionNeeded(
                "Location permission is needed to check local weather. Please allow Location access in Nova Setup or ask about a specific city."
            )
        }

        val location = obtainBatteryFriendlyLocation()
            ?: return WeatherLookupResult.Error(
                "Couldn't get a location fix right now. Make sure device Location is turned on, or name your city."
            )

        val placeLabel = reverseGeocodeLabel(location.latitude, location.longitude) ?: "your area"
        val report = fetchForecastWithCache(
            lat = location.latitude,
            lon = location.longitude,
            placeLabel = placeLabel,
            useFahrenheit = useFahrenheit
        ) ?: return WeatherLookupResult.Error("Weather service is temporarily unavailable. Please try again in a moment.")

        return WeatherLookupResult.Success(
            report = report,
            spokenSummary = WeatherFormatter.formatSpokenReport(report, timeframeHint)
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun obtainBatteryFriendlyLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val now = System.currentTimeMillis()

        val providerPriority = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }

        val recentCached = providerPriority
            .mapNotNull { provider ->
                runCatching {
                    if (lm.allProviders.contains(provider)) lm.getLastKnownLocation(provider) else null
                }.getOrNull()
            }
            .filter { now - it.time <= MAX_CACHED_FIX_AGE_MS }
            .maxByOrNull { it.time }

        if (recentCached != null) {
            return recentCached
        }

        val activeProvider = providerPriority.firstOrNull { provider ->
            provider != LocationManager.PASSIVE_PROVIDER &&
                runCatching { lm.allProviders.contains(provider) && lm.isProviderEnabled(provider) }
                    .getOrDefault(false)
        } ?: return providerPriority
            .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }

        val fresh = requestSingleLocationFix(lm, activeProvider)
        if (fresh != null) return fresh

        // Fall back to any existing last-known fix if one-shot timed out (e.g., indoor GPS)
        return providerPriority
            .mapNotNull { provider -> runCatching { lm.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocationFix(
        lm: LocationManager,
        provider: String
    ): Location? = withTimeoutOrNull(ONE_SHOT_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                runCatching {
                    lm.getCurrentLocation(
                        provider,
                        signal,
                        appContext.mainExecutor
                    ) { location ->
                        if (cont.isActive) {
                            cont.resume(location)
                        }
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (cont.isActive) cont.resume(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                cont.invokeOnCancellation {
                    runCatching { lm.removeUpdates(listener) }
                }
                runCatching {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private suspend fun reverseGeocodeLabel(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        val geocoder = Geocoder(appContext, Locale.getDefault())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withTimeoutOrNull(2_500L) {
                suspendCancellableCoroutine<String?> { cont ->
                    runCatching {
                        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                val first = addresses.firstOrNull()
                                val label = formatAddressLabel(first)
                                if (cont.isActive) cont.resume(label)
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        })
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        } else {
            runCatching {
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(lat, lon, 1)
                formatAddressLabel(list?.firstOrNull())
            }.getOrNull()
        }
    }

    private fun formatAddressLabel(address: Address?): String? {
        if (address == null) return null
        val locality = address.locality ?: address.subAdminArea ?: address.adminArea
        val admin = address.adminArea?.takeIf { it != locality }
        return listOfNotNull(locality, admin).joinToString(", ").ifBlank { null }
    }

    private suspend fun geocodeCityQuery(cityQuery: String) = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(cityQuery, "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                WeatherFormatter.parseOpenMeteoGeocoding(body)
            }
        }.getOrNull()
    }

    private suspend fun fetchForecastWithCache(
        lat: Double,
        lon: Double,
        placeLabel: String,
        useFahrenheit: Boolean
    ): WeatherReport? = withContext(Dispatchers.IO) {
        val gridLat = (lat * 100.0).roundToInt()
        val gridLon = (lon * 100.0).roundToInt()
        val cacheKey = "$gridLat,$gridLon,$useFahrenheit"
        val now = System.currentTimeMillis()

        cachedForecast?.let { existing ->
            if (existing.key == cacheKey && now - existing.timestampMs <= WEATHER_CACHE_TTL_MS) {
                return@withContext existing.report.copy(placeLabel = placeLabel)
            }
        }

        val unitParam = if (useFahrenheit) "&temperature_unit=fahrenheit" else ""
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&forecast_days=7&timezone=auto$unitParam"

        val parsed = runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                WeatherFormatter.parseOpenMeteoForecast(
                    rawJson = body,
                    placeLabel = placeLabel,
                    useFahrenheit = useFahrenheit
                )
            }
        }.getOrNull()

        if (parsed != null) {
            cachedForecast = CachedForecast(
                key = cacheKey,
                timestampMs = now,
                report = parsed
            )
        }
        parsed
    }

    companion object {
        private const val MAX_CACHED_FIX_AGE_MS = 10 * 60 * 1000L
        private const val WEATHER_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val ONE_SHOT_TIMEOUT_MS = 4_500L
    }
}
