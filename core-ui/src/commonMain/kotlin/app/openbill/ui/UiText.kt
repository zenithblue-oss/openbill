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
    fun text(): String = stringResource(res, *args)

    suspend fun resolve(): String = getString(res, *args)

    override fun equals(other: Any?) = other is UiText && other.res == res && other.args.contentEquals(args)
    override fun hashCode() = res.hashCode() * 31 + args.contentHashCode()
}
