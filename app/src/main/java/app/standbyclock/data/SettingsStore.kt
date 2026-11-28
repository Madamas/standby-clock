package app.standbyclock.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.standbyclock.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

/**
 * Single source of truth for settings, shared by the settings app, the StandBy screen,
 * the background service and the Quick Settings tile. Changes apply in memory at once
 * and are written to disk in the background.
 */
object SettingsStore {
    private const val TAG = "SettingsStore"
    private val KEY = stringPreferencesKey("settings_json")
    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saves = Channel<AppSettings>(Channel.CONFLATED)

    private val state = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = state.asStateFlow()

    @Volatile private var store: DataStore<Preferences>? = null

    /** Loads saved settings. Called once from Application.onCreate; the file is tiny. */
    fun init(context: Context) {
        if (store != null) return
        val ds = context.applicationContext.dataStore
        store = ds
        runBlocking {
            val saved = ds.data.first()[KEY]
            if (saved != null) {
                state.value = runCatching { json.decodeFromString<AppSettings>(saved) }
                    .onFailure { Log.w(TAG, "Saved settings unreadable, using defaults", it) }
                    .getOrDefault(AppSettings())
            }
        }
        scope.launch {
            for (s in saves) ds.edit { it[KEY] = json.encodeToString(AppSettings.serializer(), s) }
        }
    }

    fun update(change: (AppSettings) -> AppSettings) {
        state.update(change)
        saves.trySend(state.value)
    }
}
