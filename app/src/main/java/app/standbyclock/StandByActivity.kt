package app.standbyclock

import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import app.standbyclock.posture.StandByPolicy
import app.standbyclock.posture.PostureDiagnostics
import app.standbyclock.posture.applyDisplayOrientation
import app.standbyclock.posture.halfOpened
import app.standbyclock.posture.safeBounds
import app.standbyclock.data.BatterySource
import kotlinx.coroutines.launch
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByData
import app.standbyclock.data.StandByDataSource
import app.standbyclock.model.StandByMode
import app.standbyclock.data.DemoData
import app.standbyclock.model.AppSettings
import app.standbyclock.model.ClockStyle
import app.standbyclock.model.DoubleTapAction
import app.standbyclock.model.PageSetting
import app.standbyclock.model.PageType
import app.standbyclock.model.WidgetStack
import app.standbyclock.model.WidgetType
import app.standbyclock.standby.LocalDemo
import app.standbyclock.standby.LocalFixedTime
import app.standbyclock.standby.LocalLastTouch
import app.standbyclock.standby.StandByScreen
import app.standbyclock.standby.widgets.LocalStandByData
import kotlin.math.abs
import kotlin.math.exp

/**
 * Landscape, full-screen StandBy. It closes when the phone is picked up (turned to portrait),
 * goes black when face-down, follows the light sensor for night mode, and on battery lets the
 * screen sleep after the chosen time without a touch.
 */
class StandByActivity : ComponentActivity(), SensorEventListener {

    private val diagnostics by lazy { PostureDiagnostics(this, "activity") }
    private val foldingFeature = mutableStateOf<FoldingFeature?>(null)
    private var transitionUntil = 0L
    private val forceNight = mutableStateOf(false)
    private val darkRoom = mutableStateOf(false)
    private val faceDown = mutableStateOf(false)
    private val lastTouch = mutableLongStateOf(SystemClock.elapsedRealtime())
    /** Last time the phone was moved noticeably (wakes the night blackout). */
    private val lastMotion = mutableLongStateOf(SystemClock.elapsedRealtime())
    private val locked = mutableStateOf(false)
    private val dnd = mutableStateOf(false)
    private var lastAccel: FloatArray? = null

    /** Lock state, Do Not Disturb and screen on/off changes. */
    private val systemEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = readSystemState()
    }

    private lateinit var sensors: SensorManager
    /** Same mechanism phone calls use: the screen turns off while the proximity sensor is covered. */
    private var proximityLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val allowSleep = Runnable { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private var sawLandscape = false
    private var portraitSince = 0L
    private var darkSince = 0L
    private var brightSince = 0L
    private var charging: Boolean? = null
    private var sleepDeadline = 0L
    private var restoringSleep = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyDisplayOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        enableEdgeToEdge()
        sensors = getSystemService(SensorManager::class.java)
        val power = getSystemService(PowerManager::class.java)
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximityLock = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "StandByClock:faceDown")
                .apply { setReferenceCounted(false) }
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        readIntent(intent)
        savedInstanceState?.let { state ->
            lastTouch.longValue = state.getLong("lastTouch", lastTouch.longValue)
            lastMotion.longValue = state.getLong("lastMotion", lastMotion.longValue)
            sawLandscape = state.getBoolean("sawLandscape")
            darkRoom.value = state.getBoolean("darkRoom")
            sleepDeadline = state.getLong("sleepDeadline")
            restoringSleep = sleepDeadline > 0L
            if (demo.value == null) charging = BatterySource.isCharging(this)
        }
        readSystemState()
        diagnostics.sensors(sensors)
        diagnostics.event("create display=${display?.displayId} rotation=${display?.rotation} restored=${savedInstanceState != null}")
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@StandByActivity)
                    .windowLayoutInfo(this@StandByActivity)
                    .collect { info ->
                        val next = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                        if (next != foldingFeature.value) {
                            transitionUntil = SystemClock.elapsedRealtime() + 2_000
                            portraitSince = 0L
                            lastAccel = null
                            setFaceDown(false)
                        }
                        foldingFeature.value = next
                        diagnostics.event("fold=$next display=${display?.displayId} rotation=${display?.rotation} window=${resources.configuration.screenWidthDp}x${resources.configuration.screenHeightDp}dp")
                    }
            }
        }

        setContent {
            val saved by SettingsStore.settings.collectAsStateWithLifecycle()
            val live by remember { StandByDataSource.flow(applicationContext, SettingsStore.settings) }
                .collectAsStateWithLifecycle(StandByData())
            val demoSpec = demo.value
            val settings = demoSpec?.let { demoSettings(saved, it) } ?: saved
            val data = if (demoSpec != null) remember(demoSpec) { DemoData.data(applicationContext) } else live

            LaunchedEffect(data.battery.charging) {
                onChargingChanged(if (demoSpec != null) data.battery.charging else BatterySource.isCharging(this@StandByActivity))
            }

            CompositionLocalProvider(
                LocalStandByData provides data,
                LocalLastTouch provides lastTouch.longValue,
                LocalDemo provides (demoSpec != null),
                LocalFixedTime provides (if (demoSpec != null) DemoData.TIME else null),
            ) {
                StandByScreen(
                    settings = settings,
                    forceNight = forceNight.value,
                    darkRoom = darkRoom.value,
                    dnd = dnd.value,
                    locked = locked.value,
                    faceDown = faceDown.value,
                    lastActivity = maxOf(lastTouch.longValue, lastMotion.longValue),
                    onBrightness = ::setBrightness,
                    onIdle = ::setLowRefresh,
                    fold = foldingFeature.value?.safeBounds(),
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        portraitSince = 0L
        readIntent(intent)
    }

    private fun readIntent(intent: Intent) {
        forceNight.value = intent.getBooleanExtra(EXTRA_NIGHT, false)
        sawLandscape = false
        demo.value = if (intent.getBooleanExtra("demo", false)) {
            DemoSpec(
                page = intent.getStringExtra("page")?.let { PageType.valueOf(it) } ?: PageType.Widgets,
                left = intent.getStringExtra("left")?.let { WidgetType.valueOf(it) } ?: WidgetType.DigitalClock,
                right = intent.getStringExtra("right")?.let { WidgetType.valueOf(it) } ?: WidgetType.CalendarToday,
                style = intent.getStringExtra("style")?.let { ClockStyle.valueOf(it) },
            )
        } else null
    }

    /** Screenshot setup (debug builds): a fixed page and widgets, nothing personal, no timers. */
    private data class DemoSpec(val page: PageType, val left: WidgetType, val right: WidgetType, val style: ClockStyle?)

    private val demo = mutableStateOf<DemoSpec?>(null)

    private fun demoSettings(base: AppSettings, d: DemoSpec) = base.copy(
        pages = listOf(PageSetting(d.page)),
        leftStack = WidgetStack(listOf(d.left), smartRotate = false),
        rightStack = WidgetStack(listOf(d.right), smartRotate = false),
        clockStyle = d.style ?: base.clockStyle,
        burnInProtection = false,
        nightBlackout = false,
        notificationBanners = false,
        hideDetailsWhenLocked = false,
        doubleTap = DoubleTapAction.None,
        city = "Lisbon",
    )

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("lastTouch", lastTouch.longValue)
        outState.putLong("lastMotion", lastMotion.longValue)
        outState.putBoolean("sawLandscape", sawLandscape)
        outState.putBoolean("darkRoom", darkRoom.value)
        outState.putLong("sleepDeadline", sleepDeadline)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        pauseGraceUntil = 0L
        applyDisplayOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        diagnostics.event("resume display=${display?.displayId} rotation=${display?.rotation}")
        keepAwake(resetTimer = !restoringSleep)
        restoringSleep = false
        readSystemState()
        ContextCompat.registerReceiver(
            this, systemEvents,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        diagnostics.registerHinge(sensors, this)
        sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onPause() {
        super.onPause()
        visible = false
        pauseGraceUntil = if (isFinishing) 0L else SystemClock.elapsedRealtime() + 2_000L
        diagnostics.event("pause finishing=$isFinishing changing=$isChangingConfigurations")
        portraitSince = 0L
        lastAccel = null
        runCatching { unregisterReceiver(systemEvents) }
        sensors.unregisterListener(this)
        handler.removeCallbacks(allowSleep)
        setFaceDown(false)
    }

    override fun onDestroy() {
        handler.removeCallbacks(allowSleep)
        if (proximityLock?.isHeld == true) proximityLock?.release()
        diagnostics.event("destroy finishing=$isFinishing changing=$isChangingConfigurations")
        super.onDestroy()
    }

    /**
     * Face-down turns the screen fully off via the proximity sensor (it's covered by the table).
     * On the charger the phone stays awake so it lights up again as soon as it's turned over;
     * on battery the normal screen timeout is allowed to put it to sleep.
     */
    private fun setFaceDown(down: Boolean) {
        if (down == faceDown.value) return
        faceDown.value = down
        val lock = proximityLock
        if (down) {
            lock?.acquire(12 * 60 * 60 * 1000L)
            if (lock == null || charging == false) {
                handler.removeCallbacks(allowSleep)
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        } else {
            if (lock?.isHeld == true) lock.release()
            if (visible) keepAwake()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            lastTouch.longValue = SystemClock.elapsedRealtime()
            keepAwake()
        }
        return super.dispatchTouchEvent(ev)
    }

    /** Keeps the screen on; on battery, hands control back to the system timeout after the chosen time. */
    private fun keepAwake(resetTimer: Boolean = true) {
        if (faceDown.value && (proximityLock == null || charging == false)) return
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(allowSleep)
        val minutes = SettingsStore.settings.value.batterySleepMinutes
        if (charging == false && minutes != null) {
            val now = SystemClock.elapsedRealtime()
            if (resetTimer || sleepDeadline == 0L) sleepDeadline = now + minutes * 60_000L
            if (sleepDeadline <= now) allowSleep.run()
            else handler.postDelayed(allowSleep, sleepDeadline - now)
        } else sleepDeadline = 0L
    }

    private fun onChargingChanged(now: Boolean) {
        val was = charging
        charging = now
        if (was == now) return
        // In "charging + landscape" mode, unplugging ends StandBy, like on iPhone.
        if (was == true && !now && SettingsStore.settings.value.mode == StandByMode.AutoCharging) {
            finish()
            return
        }
        keepAwake()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val t = SystemClock.elapsedRealtime()
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val (x, y, z) = event.values
                // A noticeable nudge (not sensor noise) counts as activity, at most once a second.
                lastAccel?.let { p ->
                    val change = abs(x - p[0]) + abs(y - p[1]) + abs(z - p[2])
                    if (change > 1.5f && t - lastMotion.longValue > 1_000) lastMotion.longValue = t
                }
                lastAccel = floatArrayOf(x, y, z)
                // Hysteresis so a phone resting at an angle doesn't flicker on and off.
                val suppress = StandByPolicy.suppressPhysicalExit(
                    foldingFeature.value?.halfOpened == true, t < transitionUntil,
                )
                diagnostics.sample(x, y, z, "suppressExit=$suppress visible=$visible")
                if (suppress) {
                    portraitSince = 0L
                    sawLandscape = false
                    setFaceDown(false)
                    return
                }
                val faceDownOff = SettingsStore.settings.value.faceDownScreenOff
                if (z < -8.5f && faceDownOff) setFaceDown(true) else if (z > -6f || !faceDownOff) setFaceDown(false)
                if (StandByPolicy.sawLandscape(x, y)) sawLandscape = true
                val portrait = StandByPolicy.isPortrait(x, y)
                if (portrait && sawLandscape) {
                    if (portraitSince == 0L) portraitSince = t
                    if (t - portraitSince > 1_000) finish()
                } else {
                    portraitSince = 0L
                }
            }
            Sensor.TYPE_HINGE_ANGLE -> diagnostics.hinge(event.values[0])
            Sensor.TYPE_LIGHT -> {
                val lux = event.values[0]
                // Hysteresis: needs ~8 s of darkness (or light) before switching.
                if (lux < 4f) { brightSince = 0L; if (darkSince == 0L) darkSince = t } else darkSince = 0L
                if (lux > 15f) { if (brightSince == 0L) brightSince = t } else brightSince = 0L
                if (!darkRoom.value && darkSince != 0L && t - darkSince > 8_000) darkRoom.value = true
                if (darkRoom.value && brightSince != 0L && t - brightSince > 8_000) darkRoom.value = false
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun readSystemState() {
        locked.value = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        dnd.value = getSystemService(NotificationManager::class.java).currentInterruptionFilter !=
            NotificationManager.INTERRUPTION_FILTER_ALL
    }

    /**
     * When nothing on screen moves, let the display refresh as slowly as it can (down to 1 Hz on
     * LTPO panels like the Pixel's) — the closest an app can get to the always-on display's
     * low-power mode. Lifted again as soon as something animates or the screen is touched.
     */
    private fun setLowRefresh(idle: Boolean) {
        // Android 15+ frame-rate hint; on adaptive-refresh panels "low" lets it drop to 1 Hz.
        if (android.os.Build.VERSION.SDK_INT < 35) return
        window.decorView.requestedFrameRate =
            if (idle) View.REQUESTED_FRAME_RATE_CATEGORY_LOW else View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
    }

    /**
     * [level] is a slider position (0..1) like Android's own brightness slider, which is
     * perceptual. The window wants a linear value, so convert with the same HLG curve
     * Android uses; otherwise "40%" ends up near full brightness.
     */
    private fun setBrightness(level: Float) {
        val v = level.coerceIn(0f, 1f)
        val ratio = if (v <= 0.5f) (v / 0.5f).let { it * it } else exp((v - 0.55991073f) / 0.17883277f) + 0.28466892f
        window.attributes = window.attributes.apply {
            // Small floor so the screen never goes fully dark.
            screenBrightness = (ratio / 12f).coerceIn(0.001f, 1f)
        }
    }

    companion object {
        private const val EXTRA_NIGHT = "force_night"

        /** True while StandBy is on screen; the background service checks it before launching. */
        @Volatile var visible = false
            private set

        @Volatile private var pauseGraceUntil = 0L
        internal val launchBlocked: Boolean
            get() = visible || SystemClock.elapsedRealtime() < pauseGraceUntil

        fun intent(context: Context, night: Boolean = false): Intent =
            Intent(context, StandByActivity::class.java)
                .putExtra(EXTRA_NIGHT, night)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun start(context: Context, night: Boolean = false) = context.startActivity(intent(context, night))
    }
}
