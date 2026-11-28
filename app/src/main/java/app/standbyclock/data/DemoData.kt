package app.standbyclock.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import app.standbyclock.R
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Made-up content for README screenshots (debug builds only, see the debug manifest). Nothing
 * here comes from the phone: events, weather, music and photos are all invented or generated.
 */
object DemoData {

    /** The moment every demo screenshot shows: a Tuesday morning in June. */
    val TIME: LocalDateTime = LocalDateTime.of(2026, 6, 16, 9, 41)

    fun data(ctx: Context, now: LocalDateTime = TIME): StandByData {
        val today = now.toLocalDate()
        val events = listOf(
            CalEvent(1, "Morning run", today.atTime(7, 30), today.atTime(8, 15), false, 0xFF5AA9FF.toInt(), "Riverside park"),
            CalEvent(2, "Design review", today.atTime(10, 30), today.atTime(11, 30), false, 0xFFFFB547.toInt(), "Studio 4"),
            CalEvent(3, "Lunch with Sam", today.atTime(13, 0), today.atTime(14, 0), false, 0xFF7BE0A6.toInt(), "Corner café"),
            CalEvent(4, "Yoga", today.atTime(18, 30), today.atTime(19, 30), false, 0xFF5AA9FF.toInt(), null),
            CalEvent(5, "Dentist", today.plusDays(1).atTime(9, 0), today.plusDays(1).atTime(9, 45), false, 0xFFFF7A6B.toInt(), null),
            CalEvent(6, "Flight to Porto", today.plusDays(1).atTime(17, 20), today.plusDays(1).atTime(18, 30), false, 0xFFFFB547.toInt(), null),
        )

        val hour = now.hour
        val weather = WeatherInfo(
            place = "Lisbon",
            tempC = 18,
            condition = Condition.PartlyCloudy,
            label = R.string.weather_partly_cloudy,
            highC = 21,
            lowC = 13,
            hours = (1..5).map { WeatherHour((hour + it) % 24, 18 - it / 2, if ((hour + it) % 24 in 7..18) Condition.Clear else Condition.ClearNight) },
            days = listOf(
                WeatherDay(today, 13, 21, Condition.PartlyCloudy),
                WeatherDay(today.plusDays(1), 14, 23, Condition.Clear),
                WeatherDay(today.plusDays(2), 15, 22, Condition.Clear),
                WeatherDay(today.plusDays(3), 13, 19, Condition.Rain),
                WeatherDay(today.plusDays(4), 12, 18, Condition.Cloudy),
            ),
            aqi = 18,
        )

        return StandByData(
            battery = BatteryInfo(82, charging = true, fullAt = now.toLocalTime().plusMinutes(35)),
            events = events,
            weather = WeatherState.Ready(weather),
            nextAlarm = today.plusDays(1).atTime(7, 0),
            media = media(ctx),
        )
    }

    private var session: MediaSession? = null

    /** A local, silent media session so the Now playing controls have something to talk to. */
    private fun media(ctx: Context): MediaInfo {
        val s = session ?: MediaSession(ctx, "StandByDemo").also { session = it }
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Night Drive").build())
        s.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 96_000, 1f).build())
        return MediaInfo(
            title = "Night Drive",
            artist = "The Placeholders",
            app = "Music",
            art = albumArt,
            playing = true,
            positionMs = 96_000,
            durationMs = 214_000,
            positionAt = SystemClock.elapsedRealtime(),
            speed = 1f,
            controller = s.controller,
        )
    }

    /** Abstract cover: dusk gradient with a glowing sun. */
    val albumArt: Bitmap by lazy {
        val size = 800
        createBitmap(size, size).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, size.toFloat(), intArrayOf(0xFF1B1446.toInt(), 0xFF7A2E7A.toInt(), 0xFFFF7A4D.toInt()), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
            p.shader = RadialGradient(size * 0.5f, size * 0.62f, size * 0.22f, intArrayOf(0xFFFFE3A3.toInt(), 0x00FFB070), null, Shader.TileMode.CLAMP)
            c.drawCircle(size * 0.5f, size * 0.62f, size * 0.22f, p)
            p.shader = null
            p.color = 0xFF120C2E.toInt()
            val hills = Path().apply {
                moveTo(0f, size * 0.78f)
                cubicTo(size * 0.25f, size * 0.66f, size * 0.45f, size * 0.86f, size * 0.7f, size * 0.74f)
                cubicTo(size * 0.85f, size * 0.68f, size * 0.95f, size * 0.72f, size.toFloat(), size * 0.7f)
                lineTo(size.toFloat(), size.toFloat()); lineTo(0f, size.toFloat()); close()
            }
            c.drawPath(hills, p)
        }
    }

    /** Landscape "photo" for the Photos page: layered mountains at sunrise. */
    val photo: Bitmap by lazy {
        val w = 2244
        val h = 1008
        createBitmap(w, h).also { bmp ->
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF2B4C7E.toInt(), 0xFFE8A87C.toInt(), 0xFFF6D6A8.toInt()), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            p.shader = null
            val layers = listOf(0xFF6D6A8C.toInt() to 0.55f, 0xFF4A4868.toInt() to 0.66f, 0xFF2C2A44.toInt() to 0.78f)
            layers.forEachIndexed { i, (color, top) ->
                p.color = color
                val path = Path().apply {
                    moveTo(0f, h * top)
                    var x = 0f
                    var up = i % 2 == 0
                    while (x < w) {
                        val step = w / (6f + i * 2)
                        lineTo(x + step / 2, h * (top + if (up) -0.12f else -0.04f))
                        lineTo(x + step, h * top)
                        x += step
                        up = !up
                    }
                    lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
                }
                c.drawPath(path, p)
            }
        }
    }
}
