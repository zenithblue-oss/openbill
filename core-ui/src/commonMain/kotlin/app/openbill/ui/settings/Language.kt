package app.openbill.ui.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App languages. [tag] is the BCP-47 language of the `values-<tag>` resource folder; [native] is the
 * name in its own script (never translated, so a user can always find their language).
 * SYSTEM follows the device. Add a language here, add `values-<tag>/strings_*.xml`, and ship its font (CONTRIBUTING.md).
 */
enum class AppLanguage(val tag: String, val native: String) {
    SYSTEM("", ""),
    ENGLISH("en", "English"),
    // HINDI("hi", "हिन्दी") and the other languages are added here once their reviewed
    // values-<tag>/ files exist; the Settings row stays hidden while English is the only choice.
    ;

    companion object {
        const val KEY = "app.language"

        /** The saved choice; unknown or missing values fall back to the system language. */
        fun read(store: SettingsStore): AppLanguage =
            runCatching { store.getString(KEY) }.getOrNull()?.let { t -> entries.firstOrNull { it.tag == t } } ?: SYSTEM
    }
}

/** The language chosen in Settings (device setting); the shell applies it to the platform locale. */
class LanguageController(private val store: SettingsStore, private val apply: (AppLanguage) -> Unit) {
    private val _language = MutableStateFlow(AppLanguage.read(store))
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    fun set(language: AppLanguage) {
        if (language == _language.value) return
        runCatching { store.putString(AppLanguage.KEY, language.tag) }
        _language.value = language
        apply(language)
    }
}
