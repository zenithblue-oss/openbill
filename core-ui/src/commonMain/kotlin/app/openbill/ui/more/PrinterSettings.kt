package app.openbill.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.openbill.ui.PlatformServices
import app.openbill.ui.components.AlertDialog
import app.openbill.ui.res.Res
import app.openbill.ui.res.ipdf_cancel
import app.openbill.ui.res.more_change
import app.openbill.ui.res.more_printer
import app.openbill.ui.res.more_printer_system_default
import app.openbill.ui.settings.KEY_SILENT_PRINTER
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** The printer for printing without a dialog: the system default, or one chosen by name. */
@Composable
internal fun SilentPrinterRow(platform: PlatformServices) {
    val store = platform.settingsStore
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(store.getString(KEY_SILENT_PRINTER).orEmpty()) }
    var choices by remember { mutableStateOf<List<String>?>(null) }
    val systemDefault = stringResource(Res.string.more_printer_system_default)
    ListItem(
        headlineContent = { Text(stringResource(Res.string.more_printer)) },
        supportingContent = { Text(chosen.ifEmpty { systemDefault }) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(role = Role.Button, onClickLabel = stringResource(Res.string.more_change)) {
            scope.launch { choices = listOf("") + runCatching { platform.printers() }.getOrDefault(emptyList()) }
        },
    )
    choices?.let { names ->
        AlertDialog(
            onDismissRequest = { choices = null },
            title = { Text(stringResource(Res.string.more_printer)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    names.forEach { name ->
                        TextButton(onClick = {
                            chosen = name
                            store.putString(KEY_SILENT_PRINTER, name)
                            choices = null
                        }) { Text(name.ifEmpty { systemDefault }) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choices = null }) { Text(stringResource(Res.string.ipdf_cancel)) } },
        )
    }
}
