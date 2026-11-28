package app.standbyclock.data

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import app.standbyclock.model.AppPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Reads events from the phone's calendar provider (Google Calendar syncs into it). */
object CalendarSource {

    fun calendars(ctx: Context): List<CalendarInfo> {
        if (!Permissions.isGranted(ctx, AppPermission.Calendar)) return emptyList()
        val cols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
        )
        return ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI, cols, "${CalendarContract.Calendars.VISIBLE} = 1", null,
            "${CalendarContract.Calendars.ACCOUNT_NAME}, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) add(CalendarInfo(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3)))
            }
        } ?: emptyList()
    }

    /** Events from the start of today for [days] days; re-emits when the calendar changes. */
    fun flow(ctx: Context, hidden: Set<Long>, allDay: Boolean, days: Long = 3): Flow<List<CalEvent>?> = callbackFlow {
        if (!Permissions.isGranted(ctx, AppPermission.Calendar)) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }
        fun load() = trySend(events(ctx, hidden, allDay, days))
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                launch(Dispatchers.IO) { load() }
            }
        }
        ctx.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        // Also refresh every 5 minutes so "today" rolls over at midnight.
        val ticker = launch { while (true) { load(); delay(5 * 60_000L) } }
        awaitClose {
            ticker.cancel()
            ctx.contentResolver.unregisterContentObserver(observer)
        }
    }.flowOn(Dispatchers.IO)

    private fun events(ctx: Context, hidden: Set<Long>, allDay: Boolean, days: Long): List<CalEvent> {
        val zone = ZoneId.systemDefault()
        val from = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        val to = LocalDate.now().plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_ID,
        )
        return ctx.contentResolver.query(uri, cols, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.getLong(7) in hidden) continue
                    val isAllDay = c.getInt(4) == 1
                    if (isAllDay && !allDay) continue
                    // All-day events are stored in UTC midnights.
                    val z = if (isAllDay) ZoneOffset.UTC else zone
                    add(
                        CalEvent(
                            id = c.getLong(0),
                            title = c.getString(1).orEmpty(),
                            start = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(2)), z),
                            end = LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(3)), z),
                            allDay = isAllDay,
                            color = c.getInt(5),
                            location = c.getString(6)?.ifBlank { null },
                        ),
                    )
                }
            }
        } ?: emptyList()
    }
}
