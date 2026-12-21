package app.standbyclock.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.standbyclock.MainActivity
import app.standbyclock.R
import app.standbyclock.StandByActivity
import app.standbyclock.data.BatterySource
import app.standbyclock.data.Permissions
import app.standbyclock.model.AppPermission
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByControls
import app.standbyclock.model.AppSettings
import app.standbyclock.model.StandByMode
import app.standbyclock.model.StartTrigger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import app.standbyclock.posture.StandByPolicy
import app.standbyclock.posture.PostureDiagnostics

/**
 * Runs in the background while an auto mode is on (or the notification is wanted).
 * Watches the accelerometer and opens StandBy once the phone has been held sideways for
 * the chosen time — only while the screen is on, unless "Also wake the screen" is set.
 */
class StandByService : LifecycleService(), SensorEventListener {

    private lateinit var sensors: SensorManager
    private lateinit var power: PowerManager
    private var registered: Sensor? = null
    private var pauseTimer: Job? = null

    private val diagnostics by lazy { PostureDiagnostics(this, "service") }
    private var landscapeSince = 0L
    /** Becomes false after a launch; re-armed once the phone leaves landscape (or the user wakes it). */
    private var armed = true
    private var launchedAt = 0L

    private val events = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON && !StandByActivity.launchBlocked &&
                SystemClock.elapsedRealtime() - launchedAt > 5_000
            ) {
                // The user woke the phone themselves: let a sideways phone open StandBy again.
                armed = true
                landscapeSince = 0L
            }
            reconfigure(SettingsStore.settings.value)
        }
    }

    override fun onCreate() {
        super.onCreate()
        sensors = getSystemService(SensorManager::class.java)
        power = getSystemService(PowerManager::class.java)
        diagnostics.sensors(sensors)
        createChannel(this)
        startInForeground(SettingsStore.settings.value)

        ContextCompat.registerReceiver(
            this, events,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        lifecycleScope.launch {
            SettingsStore.settings.collect { s ->
                if (!ServiceController.shouldRun(s)) {
                    stopSelf()
                    return@collect
                }
                notificationManager().notify(NOTIFICATION_ID, buildNotification(this@StandByService, s))
                reconfigure(s)
                schedulePauseEnd(s)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    /** The app language changed (or the system one): redo the channel name and notification text. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        landscapeSince = 0L
        diagnostics.event("configuration changed: ${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp")
        createChannel(this)
        notificationManager().notify(NOTIFICATION_ID, buildNotification(this, SettingsStore.settings.value))
    }

    override fun onDestroy() {
        unregisterReceiver(events)
        sensors.unregisterListener(this)
        super.onDestroy()
    }

    private fun startInForeground(s: AppSettings) {
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(this, s), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    /** When a timed pause runs out, refresh so the sensor starts again and the notification updates. */
    private fun schedulePauseEnd(s: AppSettings) {
        pauseTimer?.cancel()
        if (s.isPaused() && s.pausedUntil != Long.MAX_VALUE) {
            pauseTimer = lifecycleScope.launch {
                delay(s.pausedUntil - System.currentTimeMillis() + 1_000)
                SettingsStore.update { it.copy(pausedUntil = 0L) }
            }
        }
    }

    /** Listens to the accelerometer only when a launch could actually happen. */
    private fun reconfigure(s: AppSettings) {
        val screenOn = power.isInteractive
        val chargingOk = s.mode != StandByMode.AutoCharging || BatterySource.isCharging(this)
        val wakeScreen = s.trigger == StartTrigger.WakeScreen
        val want = s.isAuto && !s.isPaused() && chargingOk && (screenOn || wakeScreen)

        val sensor = when {
            !want -> null
            screenOn -> sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            // Screen off: a wake-up sensor delivers events even while the phone sleeps (batched ~1 s).
            else -> sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
        }
        if (sensor == registered) return
        sensors.unregisterListener(this)
        registered = sensor
        landscapeSince = 0L
        if (sensor != null) {
            val latencyUs = if (screenOn) 0 else 1_000_000
            if (!sensors.registerListener(this, sensor, 200_000, latencyUs)) registered = null
            if (screenOn && registered != null) diagnostics.registerHinge(sensors, this)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_HINGE_ANGLE) {
            diagnostics.hinge(event.values[0])
            return
        }
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER || event.sensor != registered) return
        val (x, y, z) = event.values
        val now = SystemClock.elapsedRealtime()
        // Sideways and roughly upright (on a stand or leaning), not flat on a table.
        val landscape = StandByPolicy.canStart(x, y, z)
        diagnostics.sample(x, y, z, "eligible=$landscape armed=$armed blocked=${StandByActivity.launchBlocked}")
        if (!landscape) {
            landscapeSince = 0L
            if (StandByPolicy.canRearm(y, z)) armed = true // picked up or laid flat
            return
        }
        if (StandByActivity.launchBlocked) {
            landscapeSince = 0L
            return
        }
        if (!armed) return
        if (landscapeSince == 0L) landscapeSince = now
        val s = SettingsStore.settings.value
        if (now - landscapeSince >= s.holdSeconds * 1_000L) {
            if (excludedAppOnScreen(s)) {
                landscapeSince = now // ask again after another hold, in case the app was closed
                return
            }
            armed = false
            launchedAt = now
            try {
                diagnostics.event("launch requested")
                StandByActivity.start(this)
            } catch (e: Exception) {
                // Most likely "Display over other apps" isn't allowed.
                Log.w(TAG, "Couldn't open StandBy", e)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private val foreground by lazy { ForegroundApps(this) }

    /** One of the apps the user picked under "Don't start over these apps" is open. */
    private fun excludedAppOnScreen(s: AppSettings): Boolean {
        if (s.excludedApps.isEmpty() || !power.isInteractive) return false
        if (!Permissions.isGranted(this, AppPermission.UsageAccess)) return false
        return runCatching { foreground.packages().any { it in s.excludedApps } }.getOrDefault(false)
    }

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    companion object {
        private const val TAG = "StandByService"
        const val CHANNEL_ID = "standby_status"
        const val NOTIFICATION_ID = 1

        fun createChannel(ctx: Context) {
            // Re-creating an existing channel only updates its name and description (e.g. after a language change).
            val channel = NotificationChannel(CHANNEL_ID, ctx.getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = ctx.getString(R.string.notif_channel_description)
                setShowBadge(false)
            }
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun buildNotification(ctx: Context, s: AppSettings): Notification {
            val pauseLabel = StandByControls.pauseLabel(ctx, s)
            val (title, text) = when {
                !s.isAuto -> ctx.getString(R.string.status_on_demand) to ctx.getString(R.string.notif_on_demand_text)
                pauseLabel != null -> ctx.getString(R.string.notif_paused_title) to ctx.getString(R.string.notif_paused_text, pauseLabel)
                s.mode == StandByMode.AutoCharging -> ctx.getString(R.string.notif_auto_title) to ctx.getString(R.string.notif_auto_charging_text)
                else -> ctx.getString(R.string.notif_auto_title) to ctx.getString(R.string.notif_auto_landscape_text)
            }
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), flags)
            val show = PendingIntent.getActivity(ctx, 1, StandByActivity.intent(ctx), flags)
            val builder = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_standby)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .addAction(0, ctx.getString(R.string.action_show_now), show)
            if (s.isAuto) {
                val toggle = PendingIntent.getBroadcast(
                    ctx, 2, Intent(ctx, ControlReceiver::class.java).setAction(ControlReceiver.ACTION_TOGGLE_PAUSE), flags,
                )
                builder.addAction(0, ctx.getString(if (pauseLabel != null) R.string.action_resume else R.string.action_pause), toggle)
            }
            return builder.build()
        }
    }
}
