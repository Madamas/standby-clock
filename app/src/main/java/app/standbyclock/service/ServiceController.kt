package app.standbyclock.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.content.ContextCompat
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByControls
import app.standbyclock.model.AppSettings

/** Starts or stops the background service to match the settings, and refreshes the tile. */
object ServiceController {

    /** Auto modes need the service; on-demand only runs it to keep the notification up. */
    fun shouldRun(s: AppSettings) = s.isAuto || s.showNotification

    fun sync(ctx: Context, s: AppSettings = SettingsStore.settings.value) {
        val intent = Intent(ctx, StandByService::class.java)
        if (shouldRun(s)) {
            try {
                ContextCompat.startForegroundService(ctx, intent)
            } catch (e: Exception) {
                // Android may refuse a background start; it will be retried next time the app opens.
                Log.w("ServiceController", "Couldn't start service", e)
            }
        } else {
            ctx.stopService(intent)
            ctx.getSystemService(NotificationManager::class.java).cancel(StandByService.NOTIFICATION_ID)
        }
        TileService.requestListeningState(ctx, ComponentName(ctx, StandByTileService::class.java))
    }
}

/** Starts the service after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            SettingsStore.init(context)
            ServiceController.sync(context)
        }
    }
}

/** Handles the notification's Pause/Resume button. */
class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE_PAUSE) StandByControls.togglePause()
    }

    companion object {
        const val ACTION_TOGGLE_PAUSE = "app.standbyclock.TOGGLE_PAUSE"
    }
}
