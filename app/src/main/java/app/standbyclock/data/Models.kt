package app.standbyclock.data

import android.graphics.Bitmap
import androidx.annotation.StringRes
import android.media.session.MediaController
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class BatteryInfo(val percent: Int, val charging: Boolean, val fullAt: LocalTime?)

data class CalendarInfo(val id: Long, val name: String, val account: String, val color: Int)

data class CalEvent(
    val id: Long,
    /** Blank for an untitled event; the UI shows "(No title)" then. */
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val color: Int,
    val location: String?,
)

enum class Condition { Clear, ClearNight, PartlyCloudy, Cloudy, Fog, Rain, Snow, Storm }

data class WeatherHour(val hour: Int, val tempC: Int, val condition: Condition)
data class WeatherDay(val date: LocalDate, val lowC: Int, val highC: Int, val condition: Condition)

data class WeatherInfo(
    /** Blank when the device location has no name; the UI shows "Current location" then. */
    val place: String,
    val tempC: Int,
    val condition: Condition,
    @StringRes val label: Int,
    val highC: Int,
    val lowC: Int,
    val hours: List<WeatherHour>,
    val days: List<WeatherDay>,
    /** Minutes until precipitation starts within the next 2 h; 0 = falling now, null = none expected. */
    val rainInMinutes: Int? = null,
    /** When it's falling now: minutes until it stops, if that's within the next 2 h. */
    val rainStopsInMinutes: Int? = null,
    /** Current European AQI (0 = clean, >100 = extremely poor); null when unknown. */
    val aqi: Int? = null,
)

sealed interface WeatherState {
    data object Loading : WeatherState
    /** Nothing to show yet, with a hint for the user (no city set, no permission, offline…). */
    data class Unavailable(@StringRes val message: Int) : WeatherState
    data class Ready(val info: WeatherInfo) : WeatherState
}

data class MediaInfo(
    val title: String,
    val artist: String,
    val app: String,
    val art: Bitmap?,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** SystemClock.elapsedRealtime() when [positionMs] was measured. */
    val positionAt: Long,
    val speed: Float,
    val controller: MediaController,
)

/** Everything the StandBy widgets show. null lists mean "no permission". */
data class StandByData(
    val battery: BatteryInfo = BatteryInfo(0, false, null),
    val events: List<CalEvent>? = null,
    val weather: WeatherState = WeatherState.Loading,
    val nextAlarm: LocalDateTime? = null,
    val media: MediaInfo? = null,
)
