package app.standbyclock.service

import android.app.PendingIntent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.standbyclock.R
import app.standbyclock.StandByActivity
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.StandByControls
import app.standbyclock.model.StandByMode

/**
 * Quick Settings tile. In an auto mode a tap pauses or resumes auto-start; in on-demand mode
 * a tap opens StandBy. Long-press opens the app's settings (see the manifest).
 */
class StandByTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val s = SettingsStore.settings.value
        if (s.isAuto) {
            StandByControls.togglePause()
            refresh()
        } else {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val pi = PendingIntent.getActivity(
                    this, 0, StandByActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(StandByActivity.intent(this))
            }
        }
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val s = SettingsStore.settings.value
        val paused = s.isPaused()
        tile.label = getString(R.string.tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_standby)
        when {
            !s.isAuto -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = getString(R.string.tile_tap_to_show)
            }
            paused -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = StandByControls.pauseLabel(this, s) ?: getString(R.string.paused)
            }
            else -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = getString(if (s.mode == StandByMode.AutoCharging) R.string.tile_auto_charging else R.string.tile_auto_landscape)
            }
        }
        tile.updateTile()
    }
}
