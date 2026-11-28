package app.standbyclock.data

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Emits whenever any of [actions] is broadcast, plus once at start. */
fun broadcasts(ctx: Context, vararg actions: String): Flow<Intent?> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(intent)
        }
    }
    val filter = IntentFilter().apply { actions.forEach(::addAction) }
    val sticky = ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    trySend(sticky)
    awaitClose { ctx.unregisterReceiver(receiver) }
}

object BatterySource {
    fun flow(ctx: Context): Flow<BatteryInfo> = callbackFlow {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        fun read(intent: Intent?) {
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val remaining = if (charging) bm.computeChargeTimeRemaining() else -1L
            val fullAt = if (remaining > 0) LocalTime.now().plusSeconds(remaining / 1000) else null
            val pct = if (level >= 0) level * 100 / scale.coerceAtLeast(1) else bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            trySend(BatteryInfo(pct, charging, fullAt))
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = read(intent)
        }
        // ACTION_BATTERY_CHANGED is sticky: registering returns the current state immediately.
        read(ContextCompat.registerReceiver(ctx, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED))
        awaitClose { ctx.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    /** One-off check, used by the service. */
    fun isCharging(ctx: Context): Boolean {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }
}

/**
 * Android only exposes the *next* alarm (from any clock app), not the full alarm list,
 * so the alarm widget shows that one.
 */
object AlarmSource {
    fun flow(ctx: Context): Flow<LocalDateTime?> = callbackFlow {
        val am = ctx.getSystemService(AlarmManager::class.java)
        fun read() = am.nextAlarmClock?.triggerTime?.let {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault())
        }
        trySend(read())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(read())
            }
        }
        ContextCompat.registerReceiver(
            ctx, receiver, IntentFilter(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        awaitClose { ctx.unregisterReceiver(receiver) }
    }.distinctUntilChanged()
}
