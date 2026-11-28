package app.standbyclock.standby.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.standbyclock.R
import app.standbyclock.data.CalEvent
import app.standbyclock.model.AppSettings
import app.standbyclock.standby.appLocale
import app.standbyclock.standby.clock
import app.standbyclock.standby.standaloneName
import app.standbyclock.standby.upperName
import app.standbyclock.ui.theme.LocalStandByColors
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters

private fun CalEvent.isOn(day: LocalDate) =
    if (allDay) !start.toLocalDate().isAfter(day) && end.toLocalDate().isAfter(day)
    else start.toLocalDate() == day

@Composable
private fun range(e: CalEvent, use24h: Boolean) =
    if (e.allDay) stringResource(R.string.calendar_all_day) else "${e.start.clock(use24h)} – ${e.end.clock(use24h)}"

/** The event's title, "(No title)" for an untitled one, or just "Event" while details are hidden. */
@Composable
fun CalEvent.displayTitle(): String = when {
    LocalPrivate.current -> stringResource(R.string.private_event)
    else -> title.ifBlank { stringResource(R.string.calendar_no_title) }
}

@Composable
private fun NoAccessMessage() = WidgetMessage(Icons.Outlined.CalendarMonth, stringResource(R.string.calendar_no_access))

@Composable
fun CalendarTodayWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    val locale = appLocale()
    val all = LocalStandByData.current.events ?: return NoAccessMessage()
    val today = now.toLocalDate()
    val todays = all.filter { it.isOn(today) }
    val tomorrowCount = all.count { it.isOn(today.plusDays(1)) }
    // Prefer what's still ahead; fill with earlier ones (shown dimmed) if there's room.
    val upcoming = todays.filter { it.allDay || it.end > now }
    val past = todays.filter { !it.allDay && it.end <= now }
    val shown = (past.takeLast((3 - upcoming.size).coerceAtLeast(0)) + upcoming).take(3)
    val more = upcoming.size - shown.count { it in upcoming }

    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 36.dp, end = 36.dp, top = 30.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                SText(today.dayOfWeek.upperName(locale), 22.sp, c.highlight, weight = FontWeight.Bold, letterSpacing = 0.1.em)
                Spacer(Modifier.width(14.dp))
                SText(today.dayOfMonth.toString(), 42.sp, c.text, weight = FontWeight.Bold)
            }
            if (shown.isEmpty()) {
                SText(stringResource(R.string.calendar_no_events_today), 26.sp, c.textSecondary, weight = FontWeight.SemiBold)
            }
            shown.forEach { e ->
                Row(Modifier.alpha(if (e in past) 0.45f else 1f), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier
                            .padding(top = 10.dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(c.event(e.color)),
                    )
                    Spacer(Modifier.width(16.dp))
                    Column {
                        SText(e.displayTitle(), 26.sp, c.text, weight = FontWeight.SemiBold)
                        SText(range(e, settings.use24h), 19.sp, c.textSecondary)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val footer = when {
                more > 0 -> pluralStringResource(R.plurals.calendar_more_today, more, more)
                tomorrowCount == 0 -> stringResource(R.string.calendar_nothing_tomorrow)
                else -> pluralStringResource(R.plurals.calendar_tomorrow_events, tomorrowCount, tomorrowCount)
            }
            SText(footer, 18.sp, c.textTertiary)
        }
    }
}

@Composable
fun CalendarMonthWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    val locale = appLocale()
    val date = now.toLocalDate()
    val firstDay = if (settings.weekStartsMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
    val gridStart = date.withDayOfMonth(1).with(TemporalAdjusters.previousOrSame(firstDay))
    val heads = (0 until 7).map { firstDay.plus(it.toLong()).getDisplayName(TextStyle.NARROW, locale) }
    val month = date.month.standaloneName(locale)
    val weeks = ((date.lengthOfMonth() + java.time.temporal.ChronoUnit.DAYS.between(gridStart, date.withDayOfMonth(1)).toInt() + 6) / 7)

    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row {
                SText(month, 22.sp, c.highlight, weight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                SText(date.year.toString(), 22.sp, c.text, weight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth()) {
                heads.forEach {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        SText(it, 15.sp, c.textTertiary, weight = FontWeight.SemiBold)
                    }
                }
            }
            for (week in 0 until weeks) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (d in 0 until 7) {
                        val day = gridStart.plusDays((week * 7 + d).toLong())
                        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                            if (day.month == date.month) {
                                val isToday = day == date
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (isToday) c.highlight else c.card),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SText(day.dayOfMonth.toString(), 19.sp, if (isToday) c.onAccent else c.text, weight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun NextEventWidget(now: LocalDateTime, settings: AppSettings) {
    val c = LocalStandByColors.current
    val locale = appLocale()
    val events = LocalStandByData.current.events ?: return NoAccessMessage()
    val next = events.firstOrNull { !it.allDay && it.start > now }
    WidgetCard {
        Column(
            Modifier
                .fillMaxSize()
                .padding(36.dp),
        ) {
            if (next == null) {
                SText(stringResource(R.string.next_event_header), 20.sp, c.textSecondary, weight = FontWeight.Bold, letterSpacing = 0.1.em)
                Spacer(Modifier.height(16.dp))
                SText(stringResource(R.string.next_event_none), 30.sp, c.text, weight = FontWeight.SemiBold, maxLines = 2)
                return@Column
            }
            val day = when (next.start.toLocalDate()) {
                now.toLocalDate() -> stringResource(R.string.day_today).uppercase(locale)
                now.toLocalDate().plusDays(1) -> stringResource(R.string.day_tomorrow).uppercase(locale)
                else -> next.start.dayOfWeek.upperName(locale)
            }
            SText("$day · ${next.start.clock(settings.use24h)}", 20.sp, c.event(next.color), weight = FontWeight.Bold, letterSpacing = 0.1.em)
            Spacer(Modifier.height(16.dp))
            SText(next.displayTitle(), 46.sp, c.text, weight = FontWeight.Bold, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            val place = next.location?.takeUnless { LocalPrivate.current }
            SText(range(next, settings.use24h) + (place?.let { " · $it" } ?: ""), 22.sp, c.textSecondary)
            Spacer(Modifier.weight(1f))
            val mins = Duration.between(now, next.start).toMinutes()
            val inText = if (mins < 60) stringResource(R.string.in_minutes, mins.toInt())
            else stringResource(R.string.in_hours_minutes, (mins / 60).toInt(), (mins % 60).toInt())
            SText(inText, 20.sp, c.textSecondary)
        }
    }
}
