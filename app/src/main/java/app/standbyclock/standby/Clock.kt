package app.standbyclock.standby

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** A frozen "now" for demo screenshots; null = the real clock. */
val LocalFixedTime = compositionLocalOf<LocalDateTime?> { null }

/** The current time, updated on every whole second while on screen. */
@Composable
fun rememberNow(): State<LocalDateTime> {
    LocalFixedTime.current?.let { fixed -> return remember(fixed) { mutableStateOf(fixed) } }
    val now = remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            val current = LocalDateTime.now()
            now.value = current
            val nextSecond = current.truncatedTo(ChronoUnit.SECONDS).plusSeconds(1)
            delay(ChronoUnit.MILLIS.between(current, nextSecond).coerceAtLeast(1))
        }
    }
    return now
}

/**
 * The app's current language: the per-app language picked in Android settings (or in the app),
 * otherwise the system one. Dates and day names follow it so they match the rest of the text.
 */
@Composable
@ReadOnlyComposable
fun appLocale(): Locale = LocalConfiguration.current.locales[0]

/** Same as [appLocale] for code outside Compose (notification, tile). */
fun Context.appLocale(): Locale = resources.configuration.locales[0]

private val formatters = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

/** A cached formatter for [pattern] in [locale]; the clock redraws every second. */
fun formatter(pattern: String, locale: Locale): DateTimeFormatter =
    formatters.getOrPut(pattern to locale) { DateTimeFormatter.ofPattern(pattern, locale) }

/** Upper-cases the first letter, for names that some languages write in lower case ("пʼятниця"). */
fun String.capitalized(locale: Locale): String = replaceFirstChar { it.titlecase(locale) }

// Digits and the colon are the same in every language we ship.
private val h24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val h12 = DateTimeFormatter.ofPattern("h:mm", Locale.ROOT)

fun LocalTime.clock(use24h: Boolean): String = format(if (use24h) h24 else h12)
fun LocalDateTime.clock(use24h: Boolean): String = toLocalTime().clock(use24h)

/** "Friday, 28 November" / "Пʼятниця, 28 листопада" (the month is genitive in Ukrainian). */
fun LocalDateTime.longDate(locale: Locale): String = format(formatter("EEEE, d MMMM", locale)).capitalized(locale)

/** "Fri 28 Nov" / "Пт 28 лист." */
fun LocalDateTime.shortDate(locale: Locale): String = format(formatter("EEE d MMM", locale)).capitalized(locale)

/** "Friday" / "Пʼятниця" (capitalised, for the start of a line). */
fun DayOfWeek.fullName(locale: Locale): String = getDisplayName(TextStyle.FULL, locale).capitalized(locale)

/** "FRIDAY" / "ПʼЯТНИЦЯ" for the bold day headers. */
fun DayOfWeek.upperName(locale: Locale): String = getDisplayName(TextStyle.FULL, locale).uppercase(locale)

/** Standalone month name for headers: "November" / "Листопад". */
fun Month.standaloneName(locale: Locale): String = getDisplayName(TextStyle.FULL_STANDALONE, locale).capitalized(locale)

fun Int.toUnit(fahrenheit: Boolean): Int = if (fahrenheit) Math.round(this * 9 / 5f + 32) else this
fun Int.degrees(fahrenheit: Boolean): String = "${toUnit(fahrenheit)}°"
