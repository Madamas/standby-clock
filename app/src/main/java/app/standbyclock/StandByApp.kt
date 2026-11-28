package app.standbyclock

import android.app.Application
import app.standbyclock.data.SettingsStore
import app.standbyclock.service.ServiceController
import app.standbyclock.service.StandByService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

class StandByApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        StandByService.createChannel(this)
        // Keep the service and tile in step with the mode / pause / notification settings.
        scope.launch {
            SettingsStore.settings
                .distinctUntilChangedBy { listOf(it.mode, it.showNotification, it.pausedUntil) }
                .collect { ServiceController.sync(this@StandByApp, it) }
        }
    }
}
