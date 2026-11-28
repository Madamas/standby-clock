package app.standbyclock

import android.content.Context
import android.content.Intent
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

    private val forceNight = mutableStateOf(false)
    private val darkRoom = mutableStateOf(false)
    private val faceDown = mutableStateOf(false)
    private val lastTouch = mutableLongStateOf(SystemClock.elapsedRealtime())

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        setContent {
            val settings by SettingsStore.settings.collectAsStateWithLifecycle()
            val data by remember { StandByDataSource.flow(applicationContext, SettingsStore.settings) }
                .collectAsStateWithLifecycle(StandByData())

            LaunchedEffect(data.battery.charging) { onChargingChanged(data.battery.charging) }

            CompositionLocalProvider(
                LocalStandByData provides data,
                LocalLastTouch provides lastTouch.longValue,
            ) {
                StandByScreen(
                    settings = settings,
                    forceNight = forceNight.value,
                    darkRoom = darkRoom.value,
                    blank = faceDown.value,
                    onBrightness = ::setBrightness,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent) {
        forceNight.value = intent.getBooleanExtra(EXTRA_NIGHT, false)
        sawLandscape = false
    }

    override fun onResume() {
        super.onResume()
        visible = true
        keepAwake()
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onPause() {
        super.onPause()
        visible = false
        sensors.unregisterListener(this)
        handler.removeCallbacks(allowSleep)
        setFaceDown(false)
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
    private fun keepAwake() {
        if (faceDown.value && (proximityLock == null || charging == false)) return
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(allowSleep)
        val minutes = SettingsStore.settings.value.batterySleepMinutes
        if (charging == false && minutes != null) handler.postDelayed(allowSleep, minutes * 60_000L)
    }

    private fun onChargingChanged(now: Boolean) {
        val was = charging
        charging = now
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
                // Hysteresis so a phone resting at an angle doesn't flicker on and off.
                if (z < -8.5f) setFaceDown(true) else if (z > -6f) setFaceDown(false)
                if (abs(x) > 6.5f && abs(y) < 4f) sawLandscape = true
                val portrait = abs(y) > 7f && abs(x) < 4f
                if (portrait && sawLandscape) {
                    if (portraitSince == 0L) portraitSince = t
                    if (t - portraitSince > 1_000) finish()
                } else {
                    portraitSince = 0L
                }
            }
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

        fun intent(context: Context, night: Boolean = false): Intent =
            Intent(context, StandByActivity::class.java)
                .putExtra(EXTRA_NIGHT, night)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun start(context: Context, night: Boolean = false) = context.startActivity(intent(context, night))
    }
}
