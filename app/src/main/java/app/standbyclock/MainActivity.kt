package app.standbyclock

import android.os.Bundle
import android.content.pm.ActivityInfo
import app.standbyclock.posture.applyDisplayOrientation
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.standbyclock.settings.SettingsApp
import app.standbyclock.ui.theme.SettingsTheme

/** The settings app (portrait). */
class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        applyDisplayOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyDisplayOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        enableEdgeToEdge()
        setContent {
            SettingsTheme {
                SettingsApp(onShowStandBy = { night -> StandByActivity.start(this, night) })
            }
        }
    }
}
