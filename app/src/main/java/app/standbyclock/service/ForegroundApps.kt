package app.standbyclock.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/**
 * Which apps are on screen right now, worked out from the system's usage events
 * (needs "Usage access"). Reads only the events since the last call, so asking is cheap.
 */
class ForegroundApps(ctx: Context) {
    private val usage = ctx.getSystemService(UsageStatsManager::class.java)
    private val tracker = ResumedActivities()
    private var since = 0L

    fun packages(): Set<String> {
        val now = System.currentTimeMillis()
        // The first time, look back a day: an app opened hours ago can still be on screen.
        val events = usage.queryEvents(if (since == 0L) now - 24 * 60 * 60_000L else since, now) ?: return emptySet()
        since = now
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) tracker.apply(e.eventType, e.packageName, e.className)
        return tracker.packages()
    }
}

/**
 * Activities that are resumed (visible and in front). Tracked per activity, not per app:
 * when an app moves between two of its own screens, the old one stops after the new one resumes.
 */
class ResumedActivities {
    private val resumed = mutableSetOf<String>()

    fun apply(type: Int, pkg: String?, cls: String?) {
        val key = "$pkg/$cls"
        when (type) {
            UsageEvents.Event.ACTIVITY_RESUMED -> resumed += key
            UsageEvents.Event.ACTIVITY_PAUSED,
            UsageEvents.Event.ACTIVITY_STOPPED -> resumed -= key
            // Everything is closed after a restart.
            UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> resumed.clear()
        }
    }

    fun packages(): Set<String> = resumed.mapTo(mutableSetOf()) { it.substringBefore('/') }
}
