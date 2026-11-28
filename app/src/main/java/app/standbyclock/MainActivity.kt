package app.standbyclock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.standbyclock.settings.SettingsApp
import app.standbyclock.ui.theme.SettingsTheme

/** The settings app (portrait). */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SettingsTheme {
                SettingsApp(onShowStandBy = { night -> StandByActivity.start(this, night) })
            }
        }
    }
}
