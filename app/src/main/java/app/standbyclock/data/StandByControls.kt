package app.standbyclock.data

import android.content.Context
import app.standbyclock.R
import app.standbyclock.model.AppSettings
import app.standbyclock.model.PauseDuration
import app.standbyclock.standby.appLocale
import app.standbyclock.standby.formatter
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Pause/resume shared by the settings app, the notification and the Quick Settings tile. */
object StandByControls {

    fun togglePause() = SettingsStore.update { s ->
        if (s.isPaused()) s.copy(pausedUntil = 0L) else s.copy(pausedUntil = pauseEnd(s.pauseDuration))
    }

    internal fun pauseEnd(
        d: PauseDuration,
        now: LocalDateTime = LocalDateTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long = when (d) {
        PauseDuration.OneHour -> now.atZone(zone).toInstant().toEpochMilli() + 60 * 60 * 1000L
        PauseDuration.UntilTomorrow -> {
            // "Tomorrow" means the next 06:00, so pausing at 23:00 covers the night.
            var end = now.toLocalDate().atTime(LocalTime.of(6, 0))
            if (!end.isAfter(now)) end = end.plusDays(1)
            end.atZone(zone).toInstant().toEpochMilli()
        }
        PauseDuration.UntilResumed -> Long.MAX_VALUE
    }

    /** "Paused until 06:00", "Paused" (until resumed) or null when not paused. */
    fun pauseLabel(ctx: Context, s: AppSettings): String? {
        if (!s.isPaused()) return null
        if (s.pausedUntil == Long.MAX_VALUE) return ctx.getString(R.string.paused)
        val end = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(s.pausedUntil), ZoneId.systemDefault())
        val fmt = formatter(if (s.use24h) "HH:mm" else "h:mm a", ctx.appLocale())
        return ctx.getString(R.string.paused_until, end.format(fmt))
    }
}
