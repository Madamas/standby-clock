package app.standbyclock.data

import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import java.time.ZoneId
import java.util.Locale

/** City time zones for the world clock, with names in the app's language. */
object WorldClocks {

    /** "Europe/Kyiv" → "Kyiv" / "Київ", using Android's built-in ICU city names. */
    fun cityName(zoneId: String, locale: Locale): String =
        runCatching { TimeZoneNames.getInstance(ULocale.forLocale(locale)).getExemplarLocationName(zoneId) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: zoneId.substringAfterLast('/').replace('_', ' ')

    /** Every city-style zone (Region/City), for the picker. Skips "Etc/GMT+3"-style ids. */
    fun allZones(): List<String> = ZoneId.getAvailableZoneIds()
        .filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && it.first().isUpperCase() }
        .sorted()

    fun search(query: String, locale: Locale): List<Pair<String, String>> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return allZones()
            .map { it to cityName(it, locale) }
            .filter { (id, name) -> name.contains(q, ignoreCase = true) || id.contains(q.replace(' ', '_'), ignoreCase = true) }
            .distinctBy { it.second }
            .take(8)
    }
}
