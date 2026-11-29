package app.standbyclock.settings

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.standbyclock.R
import app.standbyclock.update.InstallError
import app.standbyclock.update.InstallState
import app.standbyclock.update.UpdateCheck
import app.standbyclock.update.UpdateManager

private const val NOTES_COLLAPSED_LINES = 6

/** "Updates": the installed version, a manual check, and a card when a newer release is out. */
@Composable
fun UpdatesSection() {
    val ctx = LocalContext.current
    val state by UpdateManager.state.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(stringResource(R.string.updates_section)) {
            val summary = when {
                state.checking -> stringResource(R.string.updates_checking)
                else -> when (val r = state.checkResult) {
                    UpdateCheck.UpToDate -> stringResource(R.string.updates_up_to_date)
                    is UpdateCheck.Unavailable -> stringResource(R.string.updates_unavailable, reasonText(r.reason))
                    else -> null
                }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.updates_version, state.installed)) },
                supportingContent = summary?.let { { Text(it) } },
                trailingContent = {
                    if (state.checking) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = { UpdateManager.checkNow(ctx) }) { Text(stringResource(R.string.updates_check)) }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
        }

        state.available?.let { UpdateCard(it, state.install) }
    }
}

@Composable
private fun reasonText(reason: UpdateCheck.Reason): String = stringResource(
    when (reason) {
        UpdateCheck.Reason.NotFound -> R.string.updates_reason_not_found
        UpdateCheck.Reason.RateLimited -> R.string.updates_reason_rate_limited
        UpdateCheck.Reason.Network -> R.string.updates_reason_network
        UpdateCheck.Reason.NoApk -> R.string.updates_reason_no_apk
        UpdateCheck.Reason.BadResponse -> R.string.updates_reason_bad_response
    },
)

@Composable
private fun UpdateCard(update: UpdateCheck.Available, install: InstallState) {
    val ctx = LocalContext.current
    val onColor = MaterialTheme.colorScheme.onTertiaryContainer
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.fillMaxWidth().padding(20.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.SystemUpdate, null, tint = onColor)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.updates_available, update.version), style = MaterialTheme.typography.titleMedium, color = onColor)
                    if (update.sizeBytes > 0) {
                        Text(
                            stringResource(R.string.updates_available_size, Formatter.formatShortFileSize(ctx, update.sizeBytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = onColor,
                        )
                    }
                }
            }

            val notes = remember(update.notes) { cleanNotes(update.notes) }
            if (notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                ReleaseNotes(notes, onColor)
            }

            Spacer(Modifier.height(16.dp))
            InstallControls(install, onColor, htmlUrl = update.htmlUrl)
        }
    }
}

@Composable
private fun ReleaseNotes(notes: String, color: Color) {
    var expanded by rememberSaveable(notes) { mutableStateOf(false) }
    var overflows by remember(notes) { mutableStateOf(false) }
    Text(
        notes,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        maxLines = if (expanded) Int.MAX_VALUE else NOTES_COLLAPSED_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
    )
    if (overflows || expanded) {
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(stringResource(if (expanded) R.string.updates_notes_less else R.string.updates_notes_more))
        }
    }
}

@Composable
private fun InstallControls(install: InstallState, color: Color, htmlUrl: String) {
    val ctx = LocalContext.current
    when (install) {
        is InstallState.Downloading -> {
            val p = install.progress
            Text(
                if (p != null) stringResource(R.string.updates_downloading_percent, (p * 100).toInt()) else stringResource(R.string.updates_downloading),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
            Spacer(Modifier.height(8.dp))
            if (p != null) {
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        InstallState.Installing, InstallState.AwaitingConfirmation -> {
            Text(
                stringResource(if (install == InstallState.Installing) R.string.updates_installing else R.string.updates_confirm),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (install == InstallState.AwaitingConfirmation) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = { UpdateManager.reopenConfirmation(ctx) }) { Text(stringResource(R.string.updates_action_update)) }
            }
        }
        InstallState.Installed -> Text(stringResource(R.string.updates_installed), style = MaterialTheme.typography.bodyMedium, color = color)
        InstallState.NeedsPermission -> {
            Text(stringResource(R.string.updates_needs_permission), style = MaterialTheme.typography.bodyMedium, color = color)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { UpdateManager.openUnknownSourcesSettings(ctx) }) { Text(stringResource(R.string.updates_open_settings)) }
        }
        InstallState.Idle, is InstallState.Failed -> {
            if (install is InstallState.Failed) {
                Text(
                    errorText(install),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { UpdateManager.startUpdate(ctx) }) {
                    Text(stringResource(if (install is InstallState.Failed && install.error != InstallError.Signature) R.string.updates_action_retry else R.string.updates_action_update))
                }
                if (htmlUrl.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(htmlUrl))) }
                    }) { Text(stringResource(R.string.updates_release_page)) }
                }
            }
        }
    }
}

@Composable
private fun errorText(failed: InstallState.Failed): String = when (failed.error) {
    InstallError.Download -> stringResource(R.string.updates_error_download)
    InstallError.SizeMismatch -> stringResource(R.string.updates_error_size)
    InstallError.Storage -> stringResource(R.string.updates_error_storage)
    InstallError.NoSpace -> stringResource(R.string.updates_error_no_space)
    InstallError.Signature -> stringResource(R.string.updates_error_signature)
    InstallError.Aborted -> stringResource(R.string.updates_error_aborted)
    InstallError.Blocked -> stringResource(R.string.updates_error_blocked)
    InstallError.Failed -> failed.detail?.takeIf { it.isNotBlank() }
        ?.let { stringResource(R.string.updates_error_failed, it) }
        ?: stringResource(R.string.updates_error_failed_plain)
}

/** Light clean-up of GitHub-flavoured Markdown so the notes read as plain text. */
private fun cleanNotes(md: String): String = md.lines()
    .map { line ->
        val t = line.trimEnd()
        when {
            t.trimStart().startsWith("#") -> t.trimStart().trimStart('#').trim()
            t.trimStart().startsWith("- ") || t.trimStart().startsWith("* ") ->
                t.substring(0, t.length - t.trimStart().length) + "• " + t.trimStart().substring(2)
            else -> t
        }.replace("**", "").replace("__", "").replace("`", "")
    }
    .dropWhile { it.isBlank() }
    .joinToString("\n")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()
