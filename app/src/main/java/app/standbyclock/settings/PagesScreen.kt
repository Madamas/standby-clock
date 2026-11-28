package app.standbyclock.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.standbyclock.R
import app.standbyclock.data.SettingsStore
import app.standbyclock.model.AppSettings
import app.standbyclock.model.StackSide
import app.standbyclock.model.WidgetType
import app.standbyclock.ui.ReorderableColumn
import app.standbyclock.ui.moved

@Composable
fun PagesScreen(settings: AppSettings, onBack: () -> Unit) {
    SettingsPage(title = stringResource(R.string.pages_title), onBack = onBack) {
        item {
            Section(stringResource(R.string.pages_section)) {
                ReorderableColumn(
                    items = settings.pages,
                    keyOf = { it.type },
                    itemHeight = 56.dp,
                    spacing = 0.dp,
                    onMove = { from, to -> SettingsStore.update { it.copy(pages = it.pages.moved(from, to)) } },
                ) { page, handle, _ ->
                    Row(Modifier.fillMaxSize().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        DragHandleBox(handle)
                        Text(stringResource(page.type.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = page.enabled,
                            onCheckedChange = { on ->
                                SettingsStore.update { s ->
                                    s.copy(pages = s.pages.map { if (it.type == page.type) it.copy(enabled = on) else it })
                                }
                            },
                        )
                    }
                }
            }
        }

        StackSide.entries.forEach { side ->
            item(key = side) { StackSection(side, settings) }
        }

        item { Hint(stringResource(R.string.pages_tip)) }
    }
}

@Composable
private fun StackSection(side: StackSide, settings: AppSettings) {
    val stack = settings.stack(side)
    var adding by remember { mutableStateOf(false) }
    val available = WidgetType.entries - stack.widgets.toSet()

    Section(stringResource(side.title)) {
        SwitchRow(stringResource(R.string.smart_rotate), stringResource(R.string.smart_rotate_summary), stack.smartRotate, { on ->
            SettingsStore.update { it.withStack(side, stack.copy(smartRotate = on)) }
        })
        RowDivider()
        ReorderableColumn(
            items = stack.widgets,
            keyOf = { it },
            itemHeight = 52.dp,
            spacing = 0.dp,
            onMove = { from, to ->
                SettingsStore.update { it.withStack(side, stack.copy(widgets = stack.widgets.moved(from, to))) }
            },
        ) { type, handle, _ ->
            Row(Modifier.fillMaxSize().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                DragHandleBox(handle)
                val label = stringResource(type.label)
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = {
                    SettingsStore.update { it.withStack(side, stack.copy(widgets = stack.widgets - type)) }
                }) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_remove, label)) }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            TextButton(onClick = { adding = true }, enabled = available.isNotEmpty()) {
                Icon(Icons.Filled.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.action_add_widget))
            }
            DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                available.forEach { type ->
                    DropdownMenuItem(
                        text = { Text(stringResource(type.label)) },
                        onClick = {
                            adding = false
                            SettingsStore.update { it.withStack(side, stack.copy(widgets = stack.widgets + type)) }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DragHandleBox(handle: Modifier) {
    Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.DragHandle, contentDescription = stringResource(R.string.cd_drag_to_reorder), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
