package app.standbyclock.posture

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import androidx.window.layout.FoldingFeature

internal val FoldingFeature.halfOpened: Boolean
    get() = state == FoldingFeature.State.HALF_OPENED

internal fun FoldingFeature.safeBounds(): FoldBounds? {
    if (!isSeparating && !halfOpened && occlusionType != FoldingFeature.OcclusionType.FULL) return null
    return FoldBounds(bounds.left, bounds.top, bounds.right, bounds.bottom,
        orientation == FoldingFeature.Orientation.HORIZONTAL)
}

/** Keep the original phone orientation on compact displays. Never identify a model by name. */
internal fun Activity.applyDisplayOrientation(legacy: Int) {
    val target = if (resources.configuration.smallestScreenWidthDp >= 600)
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else legacy
    if (requestedOrientation != target) requestedOrientation = target
}

internal class PostureDiagnostics(private val context: Context, private val source: String) {
    private val enabled = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var lastSample = -2_000L
    private var lastHinge = -2_000L

    fun event(message: String) {
        if (enabled) Log.d("StandByPosture", "$source $message")
    }

    fun sensors(manager: SensorManager) {
        if (!enabled) return
        event("accelerometer=${manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.name} " +
            "wakeAccelerometer=${manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)?.name} " +
            "hinge=${manager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.name}")
    }

    fun sample(x: Float, y: Float, z: Float, extra: String) {
        if (!enabled) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastSample < 2_000L) return
        lastSample = now
        event("accel=[$x,$y,$z] $extra")
    }

    fun hinge(angle: Float) {
        if (!enabled) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastHinge < 1_000L) return
        lastHinge = now
        event("hingeAngle=$angle")
    }

    fun registerHinge(manager: SensorManager, listener: android.hardware.SensorEventListener) {
        if (!enabled) return
        manager.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)?.let {
            manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }
}
