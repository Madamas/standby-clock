package app.standbyclock

import app.standbyclock.data.CalEvent
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByControls
import app.standbyclock.data.StandByData
import app.standbyclock.model.AppSettings
import app.standbyclock.model.ClockFont
import app.standbyclock.model.PauseDuration
import app.standbyclock.model.WidgetType
import app.standbyclock.standby.burnInShift
import app.standbyclock.standby.isNightBySchedule
import app.standbyclock.standby.suggestWidget
import app.standbyclock.update.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

class NightScheduleTest {
    private val overnight = AppSettings(nightStart = LocalTime.of(22, 0), nightEnd = LocalTime.of(7, 0))

    @Test fun overnightWindowWrapsMidnight() {
        assertTrue(isNightBySchedule(overnight, LocalTime.of(23, 30)))
        assertTrue(isNightBySchedule(overnight, LocalTime.of(3, 0)))
        assertFalse(isNightBySchedule(overnight, LocalTime.of(7, 0)))
        assertFalse(isNightBySchedule(overnight, LocalTime.of(12, 0)))
    }

    @Test fun sameDayWindow() {
        val nap = AppSettings(nightStart = LocalTime.of(13, 0), nightEnd = LocalTime.of(15, 0))
        assertTrue(isNightBySchedule(nap, LocalTime.of(14, 0)))
        assertFalse(isNightBySchedule(nap, LocalTime.of(15, 0)))
        assertFalse(isNightBySchedule(nap, LocalTime.of(12, 59)))
    }
}

class BurnInShiftTest {
    @Test fun movesEveryMinuteAndLoopsEveryEight() {
        val t = LocalDateTime.of(2026, 1, 1, 10, 0)
        val shifts = (0 until 8).map { burnInShift(t.plusMinutes(it.toLong())) }
        assertEquals(8, shifts.toSet().size) // all different
        assertEquals(shifts[0], burnInShift(t.plusMinutes(8)))
        assertEquals(burnInShift(t), burnInShift(t.plusSeconds(59))) // steady within a minute
    }

    @Test fun staysWithinFourDp() {
        (0 until 8).forEach {
            val s = burnInShift(LocalDateTime.of(2026, 1, 1, 0, it))
            assertTrue(s.x in -4..4 && s.y in -4..4)
        }
    }
}

class SmartRotateTest {
    private val now = LocalDateTime.of(2026, 6, 16, 9, 41)
    private val stack = listOf(WidgetType.DigitalClock, WidgetType.CalendarToday, WidgetType.WeatherNow, WidgetType.Alarms)

    private fun event(start: LocalDateTime) = CalEvent(1, "x", start, start.plusHours(1), false, 0, null)

    @Test fun eventWithinAnHourShowsCalendar() {
        val data = StandByData(events = listOf(event(now.plusMinutes(30))))
        assertEquals(WidgetType.CalendarToday, suggestWidget(stack, data, now))
    }

    @Test fun morningShowsWeather() {
        assertEquals(WidgetType.WeatherNow, suggestWidget(stack, StandByData(events = emptyList()), now))
    }

    @Test fun lateEveningShowsAlarm() {
        val data = StandByData(nextAlarm = now.plusDays(1).withHour(7))
        assertEquals(WidgetType.Alarms, suggestWidget(stack, data, now.withHour(22)))
    }

    @Test fun otherwiseFirstWidget() {
        assertEquals(WidgetType.DigitalClock, suggestWidget(stack, StandByData(), now.withHour(15)))
    }

    @Test fun onlySuggestsWidgetsInTheStack() {
        val data = StandByData(events = listOf(event(now.plusMinutes(10))))
        assertEquals(WidgetType.DigitalClock, suggestWidget(listOf(WidgetType.DigitalClock), data, now))
    }
}

class PauseTest {
    @Test fun untilTomorrowMeansNextSixAm() {
        val late = LocalDateTime.of(2026, 6, 16, 23, 0)
        val expected = LocalDateTime.of(2026, 6, 17, 6, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(expected, StandByControls.pauseEnd(PauseDuration.UntilTomorrow, late, ZoneOffset.UTC))
        val early = LocalDateTime.of(2026, 6, 16, 2, 0)
        val sameDay = LocalDateTime.of(2026, 6, 16, 6, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(sameDay, StandByControls.pauseEnd(PauseDuration.UntilTomorrow, early, ZoneOffset.UTC))
    }

    @Test fun oneHourAndUntilResumed() {
        val t = LocalDateTime.of(2026, 6, 16, 12, 0)
        assertEquals(t.plusHours(1).toInstant(ZoneOffset.UTC).toEpochMilli(), StandByControls.pauseEnd(PauseDuration.OneHour, t, ZoneOffset.UTC))
        assertEquals(Long.MAX_VALUE, StandByControls.pauseEnd(PauseDuration.UntilResumed, t, ZoneOffset.UTC))
    }
}

class SettingsCompatibilityTest {
    @Test fun roundTrip() {
        val s = AppSettings(clockFont = ClockFont.Serif, worldClocks = listOf("Europe/Kyiv"), sunriseMinutes = 15)
        val back = SettingsStore.json.decodeFromString(AppSettings.serializer(), SettingsStore.json.encodeToString(AppSettings.serializer(), s))
        assertEquals(s, back)
    }

    @Test fun olderSavedSettingsStillLoad() {
        // Saved by v1.0.0: no newer fields, plus an unknown one. New fields must take their defaults.
        val old = """{"mode":"AutoCharging","use24h":false,"someRemovedField":1}"""
        val s = SettingsStore.json.decodeFromString(AppSettings.serializer(), old)
        assertEquals(app.standbyclock.model.StandByMode.AutoCharging, s.mode)
        assertFalse(s.use24h)
        assertEquals(AppSettings().worldClocks, s.worldClocks)
        assertTrue(s.hideDetailsWhenLocked)
    }
}

class VersionCompareTest {
    @Test fun semverOrder() {
        assertTrue(UpdateChecker.isNewer("1.1.0", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("v2.0.0", "1.9.9"))
        assertTrue(UpdateChecker.isNewer("1.0.10", "1.0.9"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0", "1.1.0"))
    }

    @Test fun releaseIsNewerThanDevBuildOfSameVersion() {
        assertTrue(UpdateChecker.isNewer("1.0.0", "1.0.0-dev"))
    }
}
