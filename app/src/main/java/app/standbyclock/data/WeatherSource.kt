package app.standbyclock.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.annotation.StringRes
import app.standbyclock.R
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.standby.appLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Weather from Open-Meteo (free, no API key). Refreshes every 30 minutes while on screen. */
object WeatherSource {
    private const val TAG = "WeatherSource"
    private const val REFRESH_MS = 30 * 60_000L

    data class Place(val name: String, val detail: String, val lat: Double, val lon: Double)

    fun flow(ctx: Context, s: AppSettings): Flow<WeatherState> = flow {
        val prefs = ctx.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)

        val place: Place? = if (s.useDeviceLocation) {
            if (!Permissions.isGranted(ctx, AppPermission.Location)) {
                emit(WeatherState.Unavailable(R.string.weather_need_location))
                return@flow
            }
            deviceLocation(ctx)
        } else {
            if (s.cityLat == null || s.cityLon == null) {
                emit(WeatherState.Unavailable(R.string.weather_pick_city))
                return@flow
            }
            Place(s.city, "", s.cityLat, s.cityLon)
        }
        if (place == null) {
            emit(WeatherState.Unavailable(R.string.weather_no_location))
            return@flow
        }

        val key = "%.2f,%.2f".format(Locale.US, place.lat, place.lon)
        val cached = prefs.getString("json", null)?.takeIf { prefs.getString("key", null) == key }
        val cachedAt = prefs.getLong("at", 0L)
        var lastGood: WeatherInfo? = cached?.let { runCatching { parse(it, place.name) }.getOrNull() }
        emit(lastGood?.let { WeatherState.Ready(it) } ?: WeatherState.Loading)

        var nextFetch = if (lastGood != null) cachedAt + REFRESH_MS else 0L
        while (true) {
            val now = System.currentTimeMillis()
            if (now >= nextFetch) {
                val body = runCatching { fetchForecast(place.lat, place.lon) }
                    .onFailure { Log.w(TAG, "Forecast failed", it) }.getOrNull()
                val info = body?.let { runCatching { parse(it, place.name) }.getOrNull() }
                if (info != null) {
                    prefs.edit().putString("json", body).putString("key", key).putLong("at", now).apply()
                    lastGood = info
                    emit(WeatherState.Ready(info))
                    nextFetch = now + REFRESH_MS
                } else {
                    if (lastGood == null) emit(WeatherState.Unavailable(R.string.weather_offline))
                    nextFetch = now + 5 * 60_000L // retry sooner after a failure
                }
            } else if (lastGood != null) {
                // Re-parse so "next hours" moves on as time passes.
                prefs.getString("json", null)?.let { j -> runCatching { parse(j, place.name) }.getOrNull() }
                    ?.let { emit(WeatherState.Ready(it)) }
            }
            delay(10 * 60_000L)
        }
    }.flowOn(Dispatchers.IO)

    /** City search for the settings screen; names come back in [language] ("en", "uk"). */
    suspend fun searchCity(query: String, language: String): List<Place> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=6&format=json" +
            "&language=" + URLEncoder.encode(language, "UTF-8") +
            "&name=" + URLEncoder.encode(query.trim(), "UTF-8")
        val json = JSONObject(get(url))
        val results = json.optJSONArray("results") ?: return@withContext emptyList()
        (0 until results.length()).map { i ->
            val r = results.getJSONObject(i)
            Place(
                name = r.getString("name"),
                detail = listOfNotNull(r.optString("admin1").ifBlank { null }, r.optString("country").ifBlank { null }).joinToString(", "),
                lat = r.getDouble("latitude"),
                lon = r.getDouble("longitude"),
            )
        }
    }

    private fun fetchForecast(lat: Double, lon: Double): String {
        // Coordinates rounded to ~1 km: plenty for weather, and no more precise than needed.
        val url = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f".format(Locale.US, lat, lon) +
            "&current=temperature_2m,weather_code,is_day" +
            "&hourly=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=6"
        return get(url)
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        conn.setRequestProperty("User-Agent", "StandByClock/0.1 (Android)")
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(body: String, place: String): WeatherInfo {
        val j = JSONObject(body)
        val cur = j.getJSONObject("current")
        val curCode = cur.getInt("weather_code")
        val curDay = cur.optInt("is_day", 1) == 1

        val hourly = j.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val codes = hourly.getJSONArray("weather_code")
        val isDay = hourly.getJSONArray("is_day")
        val nowHour = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0)
        val hours = (0 until times.length())
            .map { i -> i to LocalDateTime.parse(times.getString(i)) }
            .filter { (_, t) -> t.isAfter(nowHour) }
            .take(5)
            .map { (i, t) -> WeatherHour(t.hour, temps.getDouble(i).roundToInt(), condition(codes.getInt(i), isDay.getInt(i) == 1)) }

        val daily = j.getJSONObject("daily")
        val dTimes = daily.getJSONArray("time")
        val dCodes = daily.getJSONArray("weather_code")
        val dMax = daily.getJSONArray("temperature_2m_max")
        val dMin = daily.getJSONArray("temperature_2m_min")
        val today = LocalDate.now()
        val days = (0 until dTimes.length())
            .map { i -> WeatherDay(LocalDate.parse(dTimes.getString(i)), dMin.getDouble(i).roundToInt(), dMax.getDouble(i).roundToInt(), condition(dCodes.getInt(i), true)) }
            .filter { !it.date.isBefore(today) }
            .take(5)
        val todayDay = days.firstOrNull { it.date == today } ?: days.first()

        return WeatherInfo(
            place = place,
            tempC = cur.getDouble("temperature_2m").roundToInt(),
            condition = condition(curCode, curDay),
            label = label(curCode),
            highC = todayDay.highC,
            lowC = todayDay.lowC,
            hours = hours,
            days = days,
        )
    }

    /** WMO weather codes, as used by Open-Meteo. */
    private fun condition(code: Int, day: Boolean): Condition = when (code) {
        0, 1 -> if (day) Condition.Clear else Condition.ClearNight
        2 -> if (day) Condition.PartlyCloudy else Condition.ClearNight
        3 -> Condition.Cloudy
        45, 48 -> Condition.Fog
        in 51..67, in 80..82 -> Condition.Rain
        in 71..77, 85, 86 -> Condition.Snow
        in 95..99 -> Condition.Storm
        else -> Condition.Cloudy
    }

    @StringRes
    private fun label(code: Int): Int = when (code) {
        0 -> R.string.weather_clear
        1 -> R.string.weather_mostly_clear
        2 -> R.string.weather_partly_cloudy
        3 -> R.string.weather_cloudy
        45, 48 -> R.string.weather_fog
        in 51..57 -> R.string.weather_drizzle
        in 61..67 -> R.string.weather_rain
        in 71..77 -> R.string.weather_snow
        in 80..82 -> R.string.weather_showers
        85, 86 -> R.string.weather_snow_showers
        in 95..99 -> R.string.weather_thunderstorm
        else -> R.string.weather_cloudy
    }

    @SuppressLint("MissingPermission")
    private suspend fun deviceLocation(ctx: Context): Place? {
        val lm = ctx.getSystemService(LocationManager::class.java)
        val provider = if (lm.hasProvider(LocationManager.FUSED_PROVIDER)) LocationManager.FUSED_PROVIDER else LocationManager.NETWORK_PROVIDER
        val loc: Location = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                lm.getCurrentLocation(provider, null, ctx.mainExecutor) { cont.resume(it) }
            }
        } ?: lm.getLastKnownLocation(provider) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) ?: return null
        val geocoder = Geocoder(ctx, ctx.appLocale())
        val name = withTimeoutOrNull(5_000) {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(loc.latitude, loc.longitude, 1) { list ->
                        cont.resume(list.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea })
                    }
                }
            } else {
                // Android 12: only the blocking call exists (we're already on the IO dispatcher).
                @Suppress("DEPRECATION")
                runCatching { geocoder.getFromLocation(loc.latitude, loc.longitude, 1) }.getOrNull()
                    ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
            }
        }
        return Place(name.orEmpty(), "", loc.latitude, loc.longitude)
    }
}
