package app.openbill.ui

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * A user-visible message that is chosen outside composition (validation, view-model state, tables)
 * and turned into text in the current app language only when shown: `Text(msg.text())`, or
 * `msg.resolve()` inside a suspend function. [args] are already formatted (Indian money, dates).
 */
class UiText(val res: StringResource, vararg val args: Any) {
    @Composable
    fun text(): String = if (args.isEmpty()) stringResource(res) else stringResource(res, *args.map { if (it is UiText) it.text() else it }.toTypedArray())

    suspend fun resolve(): String = if (args.isEmpty()) getString(res) else getString(res, *args.map { if (it is UiText) it.resolve() else it }.toTypedArray())

    override fun equals(other: Any?) = other is UiText && other.res == res && other.args.contentEquals(args)
    override fun hashCode() = res.hashCode() * 31 + args.contentHashCode()
}
