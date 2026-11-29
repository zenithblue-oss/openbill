package app.openbill.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.openbill.ui.AppContainer
import app.openbill.ui.components.PickerSheet
import app.openbill.ui.res.Res
import app.openbill.ui.res.language_hint
import app.openbill.ui.res.language_system
import app.openbill.ui.res.language_title
import org.jetbrains.compose.resources.stringResource

/** Settings row for the app language: System default (the default), English, and every shipped translation. */
@Composable
fun LanguageSetting(container: AppContainer, colors: ListItemColors) {
    if (AppLanguage.entries.size <= 2) return // only System default and English: nothing to choose yet
    val language by container.language.language.collectAsState()
    var open by remember { mutableStateOf(false) }
    val system = stringResource(Res.string.language_system)
    val nameOf = { l: AppLanguage -> if (l == AppLanguage.SYSTEM) system else l.native }
    ListItem(
        headlineContent = { Text(stringResource(Res.string.language_title)) },
        supportingContent = { Text(nameOf(language)) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
        colors = colors,
        modifier = Modifier.clickable(role = Role.Button) { open = true },
    )
    if (open) {
        PickerSheet(
            title = stringResource(Res.string.language_title),
            options = AppLanguage.entries.toList(),
            label = nameOf,
            selected = { it == language },
            onSelect = { container.language.set(it); open = false },
            onDismiss = { open = false },
            header = { Text(stringResource(Res.string.language_hint), modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) },
        )
    }
}
