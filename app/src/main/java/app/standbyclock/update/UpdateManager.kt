package app.standbyclock.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Progress of downloading and installing an update. */
sealed interface InstallState {
    data object Idle : InstallState
    /** Sent to "Install unknown apps"; resumes when the user comes back with it allowed. */
    data object NeedsPermission : InstallState
    /** [progress] in 0..1, or null when the size is unknown. */
    data class Downloading(val progress: Float?) : InstallState
    data object Installing : InstallState
    /** The system confirmation dialog is showing. */
    data object AwaitingConfirmation : InstallState
    data object Installed : InstallState
    data class Failed(val error: InstallError, val detail: String?) : InstallState
}

/**
 * App-wide update state: the 12-hour check when the settings app opens, manual checks, and the
 * download + install flow. Kept out of AppSettings, in SharedPreferences "updates".
 */
object UpdateManager {
    private const val TAG = "UpdateManager"
    private const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_LAST_SEEN = "last_seen_version"
    private const val KEY_AVAILABLE = "available"

    data class State(
        val installed: String = "",
        val checking: Boolean = false,
        val available: UpdateCheck.Available? = null,
        /** Outcome of the last check the user asked for (UpToDate or Unavailable), shown under the version. */
        val checkResult: UpdateCheck? = null,
        val install: InstallState = InstallState.Idle,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var app: Context? = null
    private var checkJob: Job? = null
    private var installJob: Job? = null

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private fun init(ctx: Context): Context {
        app?.let { return it }
        val appCtx = ctx.applicationContext
        app = appCtx
        val installed = runCatching { UpdateChecker.installedVersion(appCtx) }.getOrDefault("0.0.0")
        val cached = prefs(appCtx).getString(KEY_AVAILABLE, null)?.let(::decode)
            ?.takeIf { UpdateChecker.isNewer(it.version, installed) }
        _state.update { it.copy(installed = installed, available = cached) }
        return appCtx
    }

    /** Settings app came to the foreground: check at most every 12 h, and resume a pending install. */
    fun onResume(ctx: Context) {
        val appCtx = init(ctx)
        val s = _state.value
        if (s.install == InstallState.NeedsPermission && UpdateInstaller.canInstall(appCtx)) startUpdate(ctx)
        val last = prefs(appCtx).getLong(KEY_LAST_CHECK, 0L)
        val now = System.currentTimeMillis()
        if (checkJob?.isActive != true && (now - last >= CHECK_INTERVAL_MS || now < last)) check(appCtx, manual = false)
    }

    /** "Check for updates". */
    fun checkNow(ctx: Context) {
        val appCtx = init(ctx)
        if (checkJob?.isActive == true) return
        check(appCtx, manual = true)
    }

    private fun check(ctx: Context, manual: Boolean) {
        _state.update { it.copy(checking = true, checkResult = if (manual) null else it.checkResult) }
        checkJob = scope.launch {
            val result = UpdateChecker.check(_state.value.installed)
            val p = prefs(ctx).edit()
            // Offline: try again next time the app opens rather than waiting 12 h.
            if (!(result is UpdateCheck.Unavailable && result.reason == UpdateCheck.Reason.Network)) {
                p.putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            }
            when (result) {
                is UpdateCheck.Available -> p.putString(KEY_LAST_SEEN, result.version).putString(KEY_AVAILABLE, encode(result))
                UpdateCheck.UpToDate -> p.remove(KEY_AVAILABLE)
                is UpdateCheck.Unavailable -> Unit // Keep what we knew.
            }
            p.apply()
            if (result is UpdateCheck.Unavailable) Log.i(TAG, "Update check unavailable: ${result.reason} ${result.detail.orEmpty()}")
            _state.update { s ->
                s.copy(
                    checking = false,
                    available = when (result) {
                        is UpdateCheck.Available -> result
                        UpdateCheck.UpToDate -> null
                        is UpdateCheck.Unavailable -> s.available
                    },
                    // Automatic checks stay quiet unless they find something.
                    checkResult = if (manual && result !is UpdateCheck.Available) result else s.checkResult,
                    install = if (result is UpdateCheck.Available && result.version != s.available?.version) InstallState.Idle else s.install,
                )
            }
        }
    }

    /** "Update": ask for the install permission if needed, then download and install. */
    fun startUpdate(ctx: Context) {
        val appCtx = init(ctx)
        val update = _state.value.available ?: return
        if (installJob?.isActive == true) return
        if (!UpdateInstaller.canInstall(appCtx)) {
            _state.update { it.copy(install = InstallState.NeedsPermission) }
            openUnknownSourcesSettings(ctx)
            return
        }
        _state.update { it.copy(install = InstallState.Downloading(null)) }
        installJob = scope.launch {
            try {
                val apk = UpdateInstaller.download(appCtx, update) { p ->
                    _state.update { s -> if (s.install is InstallState.Downloading) s.copy(install = InstallState.Downloading(p)) else s }
                }
                _state.update { it.copy(install = InstallState.Installing) }
                UpdateInstaller.checkSignature(appCtx, apk)
                UpdateInstaller.install(appCtx, apk)
                // InstallResultReceiver takes it from here.
            } catch (e: InstallException) {
                Log.w(TAG, "Update failed: ${e.error} ${e.message.orEmpty()}", e)
                onInstallFailed(e.error, e.message)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update failed", e)
                onInstallFailed(InstallError.Failed, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun openUnknownSourcesSettings(ctx: Context) {
        val intent = UpdateInstaller.unknownSourcesIntent(ctx)
        if (ctx !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }.onFailure { Log.w(TAG, "No unknown-sources settings screen", it) }
    }

    private var confirmIntent: Intent? = null

    internal fun onAwaitingConfirmation(confirm: Intent) {
        confirmIntent = confirm
        _state.update { it.copy(install = InstallState.AwaitingConfirmation) }
    }

    /** Reopens the system install confirmation, e.g. if it couldn't be shown while the app was in the background. */
    fun reopenConfirmation(ctx: Context) {
        val confirm = confirmIntent ?: return startUpdate(ctx)
        val intent = Intent(confirm)
        if (ctx !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }.onFailure {
            Log.w(TAG, "Couldn't reopen the install confirmation", it)
            confirmIntent = null
            onInstallFailed(InstallError.Failed, it.message)
        }
    }

    internal fun onInstalled() {
        confirmIntent = null
        _state.update { it.copy(install = InstallState.Installed) }
    }

    internal fun onInstallFailed(error: InstallError, detail: String?) {
        confirmIntent = null
        _state.update { it.copy(install = InstallState.Failed(error, detail)) }
    }

    private fun encode(a: UpdateCheck.Available): String = JSONObject()
        .put("version", a.version)
        .put("notes", a.notes)
        .put("apkUrl", a.apkUrl)
        .put("sizeBytes", a.sizeBytes)
        .put("htmlUrl", a.htmlUrl)
        .toString()

    private fun decode(s: String): UpdateCheck.Available? = runCatching {
        val j = JSONObject(s)
        UpdateCheck.Available(
            version = j.getString("version"),
            notes = j.optString("notes"),
            apkUrl = j.getString("apkUrl"),
            sizeBytes = j.optLong("sizeBytes", -1L),
            htmlUrl = j.optString("htmlUrl"),
        )
    }.getOrNull()
}
