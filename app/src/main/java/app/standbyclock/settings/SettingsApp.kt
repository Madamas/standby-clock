package app.standbyclock.settings

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.standbyclock.data.SettingsStore
import app.standbyclock.data.rememberPermissions

enum class Screen { Setup, Home, Pages, Appearance, Display, Privacy, Data, ExcludedApps }

private val BackStackSaver = listSaver<List<Screen>, String>(
    save = { stack -> stack.map { it.name } },
    restore = { names -> names.map(Screen::valueOf) },
)

/** Settings navigation: a tiny back stack of screens. */
@Composable
fun SettingsApp(onShowStandBy: (night: Boolean) -> Unit) {
    val settings by SettingsStore.settings.collectAsStateWithLifecycle()
    val permissions = rememberPermissions()
    // Saved so that changing the app language (which recreates the activity) keeps the current screen.
    var backStack by rememberSaveable(stateSaver = BackStackSaver) {
        mutableStateOf(listOf(if (settings.setupDone) Screen.Home else Screen.Setup))
    }

    fun go(screen: Screen) { backStack = backStack + screen }
    fun back() { backStack = backStack.dropLast(1) }

    BackHandler(enabled = backStack.size > 1) { back() }

    when (backStack.last()) {
        Screen.Setup -> SetupScreen(
            permissions = permissions,
            onDone = {
                SettingsStore.update { it.copy(setupDone = true) }
                if (backStack.size > 1) back() else backStack = listOf(Screen.Home)
            },
            onBack = if (backStack.size > 1) ::back else null,
        )
        Screen.Home -> HomeScreen(settings, permissions, onNavigate = ::go, onShowStandBy = { onShowStandBy(false) })
        Screen.Pages -> PagesScreen(settings, onBack = ::back)
        Screen.Appearance -> AppearanceScreen(settings, onBack = ::back, onPreviewNight = { onShowStandBy(true) })
        Screen.Display -> ScreenSettingsScreen(settings, onBack = ::back)
        Screen.Privacy -> PrivacyScreen(settings, permissions, onBack = ::back)
        Screen.Data -> DataScreen(settings, permissions, onBack = ::back)
        Screen.ExcludedApps -> ExcludedAppsScreen(settings, permissions, onBack = ::back)
    }
}
