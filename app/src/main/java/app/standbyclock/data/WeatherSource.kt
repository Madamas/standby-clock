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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Weather from Open-Meteo (free, no API key). Refreshes every 30 minutes while on screen. */
object WeatherSource {
    private const val TAG = "WeatherSource"
    private const val REFRESH_MS = 30 * 60_000L
    /** Air quality changes slowly, but past this a cached reading is better hidden than shown. */
    private const val AQI_MAX_AGE_MS = 3 * 60 * 60_000L
    /** 15-minute precipitation at or above this counts as rain. */
    private const val RAIN_MM = 0.1
    private const val RAIN_WINDOW_MIN = 120L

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
        var lastGood: WeatherInfo? = cached?.let { runCatching { parse(it, cachedAqi(prefs, key), place.name) }.getOrNull() }
        emit(lastGood?.let { WeatherState.Ready(it) } ?: WeatherState.Loading)

        var nextFetch = if (lastGood != null) cachedAt + REFRESH_MS else 0L
        while (true) {
            val now = System.currentTimeMillis()
            if (now >= nextFetch) {
                val body = runCatching { fetchForecast(place.lat, place.lon) }
                    .onFailure { Log.w(TAG, "Forecast failed", it) }.getOrNull()
                val info = body?.let { runCatching { parse(it, null, place.name) }.getOrNull() }?.let { w ->
                    // Air quality is a separate API; if it fails, weather still shows (with the last
                    // reading if it's recent enough, else without one).
                    val aqiBody = runCatching { fetchAirQuality(place.lat, place.lon) }
                        .onFailure { Log.w(TAG, "Air quality failed", it) }.getOrNull()
                        ?.takeIf { runCatching { parseAqi(it) }.getOrNull() != null }
                    if (aqiBody != null) {
                        prefs.edit().putString("aqi_json", aqiBody).putString("aqi_key", key).putLong("aqi_at", now).apply()
                    }
                    w.copy(aqi = cachedAqi(prefs, key))
                }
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
                // Re-parse so "next hours" and "rain in…" move on as time passes.
                prefs.getString("json", null)?.let { j -> runCatching { parse(j, cachedAqi(prefs, key), place.name) }.getOrNull() }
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
            // 6 h of 15-minute slots from now: covers the 2 h "rain soon" window even when the
            // cache is re-read between refreshes, without 6 days' worth of slots.
            "&minutely_15=precipitation&forecast_minutely_15=24" +
            "&timezone=auto&forecast_days=6"
        return get(url)
    }

    private fun fetchAirQuality(lat: Double, lon: Double): String =
        get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.2f&longitude=%.2f".format(Locale.US, lat, lon) +
            "&current=european_aqi")

    /** European AQI from an air-quality response, or null if it has none. */
    private fun parseAqi(body: String): Int? {
        val cur = JSONObject(body).optJSONObject("current") ?: return null
        if (cur.isNull("european_aqi")) return null
        return cur.getDouble("european_aqi").roundToInt()
    }

    /** The cached AQI for this place, if it isn't too old. */
    private fun cachedAqi(prefs: android.content.SharedPreferences, key: String): Int? {
        if (prefs.getString("aqi_key", null) != key) return null
        if (System.currentTimeMillis() - prefs.getLong("aqi_at", 0L) > AQI_MAX_AGE_MS) return null
        return prefs.getString("aqi_json", null)?.let { runCatching { parseAqi(it) }.getOrNull() }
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

    private fun parse(body: String, aqi: Int?, place: String): WeatherInfo {
        val j = JSONObject(body)
        // Times come back in the place's own timezone (timezone=auto), which may not be the
        // phone's, so "now" has to be the place's local time too.
        val offset = ZoneOffset.ofTotalSeconds(j.optInt("utc_offset_seconds", 0))
        val now = LocalDateTime.ofEpochSecond(Instant.now().epochSecond, 0, offset)
        val cur = j.getJSONObject("current")
        val curCode = cur.getInt("weather_code")
        val curDay = cur.optInt("is_day", 1) == 1

        val hourly = j.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val temps = hourly.getJSONArray("temperature_2m")
        val codes = hourly.getJSONArray("weather_code")
        val isDay = hourly.getJSONArray("is_day")
        val nowHour = now.withMinute(0).withSecond(0).withNano(0)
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
        val today = now.toLocalDate()
        val days = (0 until dTimes.length())
            .map { i -> WeatherDay(LocalDate.parse(dTimes.getString(i)), dMin.getDouble(i).roundToInt(), dMax.getDouble(i).roundToInt(), condition(dCodes.getInt(i), true)) }
            .filter { !it.date.isBefore(today) }
            .take(5)
        val todayDay = days.firstOrNull { it.date == today } ?: days.first()
        val rain = rainSoon(j.optJSONObject("minutely_15"), now)

        return WeatherInfo(
            place = place,
            tempC = cur.getDouble("temperature_2m").roundToInt(),
            condition = condition(curCode, curDay),
            label = label(curCode),
            highC = todayDay.highC,
            lowC = todayDay.lowC,
            hours = hours,
            days = days,
            rainInMinutes = rain?.first,
            rainStopsInMinutes = rain?.second,
            aqi = aqi,
        )
    }

    /**
     * (minutes until rain starts, minutes until it stops) within the next 2 h, from the 15-minute
     * slots; 0 for the first means it's raining now. null when no rain is expected (or no data).
     */
    private fun rainSoon(m: JSONObject?, now: LocalDateTime): Pair<Int, Int?>? {
        val times = m?.optJSONArray("time") ?: return null
        val precip = m.optJSONArray("precipitation") ?: return null
        val end = now.plusMinutes(RAIN_WINDOW_MIN)
        // Each value is the total of the 15 minutes before its time, so a slot starts 15 min earlier.
        val slots = (0 until minOf(times.length(), precip.length()))
            .map { i ->
                val mm = precip.optDouble(i, 0.0).takeUnless { it.isNaN() } ?: 0.0
                LocalDateTime.parse(times.getString(i)).minusMinutes(15) to (mm >= RAIN_MM)
            }
            .filter { (start, _) -> start.plusMinutes(15).isAfter(now) && start.isBefore(end) }
        fun minutesTo(t: LocalDateTime) = Duration.between(now, t).toMinutes().toInt().coerceAtLeast(1)
        val first = slots.firstOrNull() ?: return null
        if (!first.first.isAfter(now) && first.second) {
            return 0 to slots.firstOrNull { !it.second }?.first?.let(::minutesTo)
        }
        return slots.firstOrNull { it.second }?.first?.let { minutesTo(it) to null }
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
