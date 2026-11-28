package app.standbyclock.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.standbyclock.R
import app.standbyclock.data.ImmichSource
import app.standbyclock.data.PermissionsUi
import app.standbyclock.data.PhotoSource
import app.standbyclock.data.SettingsStore
import app.standbyclock.model.AppPermission
import app.standbyclock.model.AppSettings
import app.standbyclock.model.Albums
import app.standbyclock.model.PhotoSourceType
import app.standbyclock.standby.albumName
import kotlinx.coroutines.launch

/** Photos page settings: a phone album (needs photo access) or one Immich album through its shared link. */
@Composable
fun PhotosSection(settings: AppSettings, permissions: PermissionsUi) {
    val ctx = LocalContext.current
    val photosAllowed = AppPermission.Photos in permissions.granted
    var albums by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(photosAllowed) { albums = PhotoSource.albums(ctx) }

    Section(stringResource(R.string.data_photos)) {
        SegmentedRow(stringResource(R.string.photos_source), PhotoSourceType.entries, settings.photoSource, { stringResource(it.label) }) { t ->
            SettingsStore.update { it.copy(photoSource = t) }
        }
        when (settings.photoSource) {
            PhotoSourceType.Device -> if (!photosAllowed) {
                FilledTonalButton(onClick = { permissions.request(AppPermission.Photos) }, modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.data_allow_photos))
                }
            } else {
                ChoiceRow(stringResource(R.string.data_album), listOf(Albums.FAVOURITES, Albums.ALL) + albums, settings.photoAlbum, { albumName(it) }) { a ->
                    SettingsStore.update { it.copy(photoAlbum = a) }
                }
            }
            PhotoSourceType.Immich -> ImmichFields(settings)
        }
        ChoiceRow(
            stringResource(R.string.data_photo_interval),
            listOf(30, 60, 300),
            settings.photoIntervalSeconds,
            { if (it < 60) stringResource(R.string.unit_seconds, it) else stringResource(R.string.unit_minutes, it / 60) },
        ) { s ->
            SettingsStore.update { it.copy(photoIntervalSeconds = s) }
        }
    }
}

@Composable
private fun ImmichFields(settings: AppSettings) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(settings.immichLink) }
    var password by remember { mutableStateOf(settings.immichPassword) }
    var showPassword by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ImmichSource.Result?>(null) }

    fun connect(refresh: Boolean) {
        val changed = link.trim() != settings.immichLink || password != settings.immichPassword
        if (changed) ImmichSource.clearCache(ctx)
        SettingsStore.update { it.copy(immichLink = link.trim(), immichPassword = password) }
        checking = true
        scope.launch {
            result = ImmichSource.album(ctx, link, password, refresh = refresh || changed)
            checking = false
        }
    }
    // Show the album's status for a link that was saved before.
    LaunchedEffect(Unit) { if (settings.immichLink.isNotBlank()) connect(refresh = false) }

    val parsed = ImmichSource.parse(link)
    OutlinedTextField(
        value = link,
        onValueChange = { link = it; result = null },
        label = { Text(stringResource(R.string.immich_link)) },
        placeholder = { Text("https://photos.example.com/share/…") },
        supportingText = {
            Text(
                when {
                    link.isNotBlank() && parsed == null -> stringResource(R.string.immich_link_invalid)
                    parsed?.server?.startsWith("http://") == true -> stringResource(R.string.immich_link_http)
                    else -> stringResource(R.string.immich_link_hint)
                },
            )
        },
        isError = link.isNotBlank() && parsed == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it; result = null },
        label = { Text(stringResource(R.string.immich_password)) },
        supportingText = { Text(stringResource(R.string.immich_password_hint)) },
        singleLine = true,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { showPassword = !showPassword }) {
                Icon(
                    if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(if (showPassword) R.string.immich_hide_password else R.string.immich_show_password),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalButton(onClick = { connect(refresh = true) }, enabled = parsed != null && !checking) {
            Text(stringResource(R.string.immich_connect))
        }
        if (checking) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
        else result?.let { r ->
            Text(
                resultText(r),
                style = MaterialTheme.typography.bodyMedium,
                color = if (r is ImmichSource.Result.Ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun resultText(r: ImmichSource.Result): String = when (r) {
    is ImmichSource.Result.Ok -> {
        val count = pluralStringResource(R.plurals.immich_photo_count, r.ids.size, r.ids.size)
        if (r.album.isBlank()) count else "${r.album} · $count"
    }
    ImmichSource.Result.BadLink -> stringResource(R.string.immich_link_invalid)
    ImmichSource.Result.NeedsPassword -> stringResource(R.string.immich_needs_password)
    ImmichSource.Result.WrongPassword -> stringResource(R.string.immich_wrong_password)
    ImmichSource.Result.NotFound -> stringResource(R.string.immich_not_found)
    is ImmichSource.Result.Failed -> stringResource(R.string.immich_failed, r.message)
}
