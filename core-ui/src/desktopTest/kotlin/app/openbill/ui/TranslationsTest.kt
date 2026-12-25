package app.openbill.ui

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Guards the string resources (CONTRIBUTING.md, "Translating"): every `values-<tag>` file has the same
 * keys and placeholders as the English base, and screens already moved to resources stay free of
 * hardcoded text. Reads the sources directly, so it needs no Compose runtime.
 */
class TranslationsTest {
    private val resources = File("src/commonMain/composeResources")
    private val kotlinRoot = File("src/commonMain/kotlin")

    private val entry = Regex("""<(string|plurals)\s+name="([^"]+)"[^>]*>(.*?)</\1>""", RegexOption.DOT_MATCHES_ALL)
    private val placeholder = Regex("""%\d\$[sd]""")

    /** key -> sorted placeholders of every text it holds (plural items are joined into one key). */
    private fun parse(dir: File): Map<String, List<String>> = buildMap {
        dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().sortedBy { it.name }.forEach { f ->
            entry.findAll(f.readText()).forEach { m ->
                val (_, name, body) = m.destructured
                val ph = placeholder.findAll(body).map { it.value }.toSortedSet().toList()
                assertTrue(put(name, ph) == null, "duplicate key $name (${f.name})")
            }
        }
    }

    @Test
    fun everyLanguageMatchesTheEnglishKeysAndPlaceholders() {
        val base = parse(File(resources, "values"))
        assertTrue(base.isNotEmpty(), "no English strings found under ${resources.absolutePath}")
        resources.listFiles { f -> f.isDirectory && f.name.startsWith("values-") }.orEmpty().forEach { dir ->
            val lang = parse(dir)
            assertEquals(base.keys, lang.keys, "${dir.name}: keys differ from values/ (missing ${base.keys - lang.keys}, extra ${lang.keys - base.keys})")
            base.forEach { (k, ph) -> assertEquals(ph, lang.getValue(k), "${dir.name}: placeholders of $k") }
        }
    }

    /** Screens migrated to resources: a literal in Text(...) fails the build. Add a file here when it is migrated. */
    private val migrated = listOf(
        "invoice/InvoiceEditorScreen.kt", "invoice/InvoiceDetailScreen.kt", "invoice/InvoiceListScreen.kt", "invoice/DocumentFieldsEditor.kt",
        "invoice/ChargesEditor.kt", "parties/PartyScreens.kt", "items/ItemScreens.kt", "inventory/InventoryScreens.kt",
        "sync/SyncServerScreen.kt", "pos/PosScreen.kt", "more/MoreScreen.kt", "money/MoneyEditorScreen.kt", "money/MoneyScreen.kt",
        "reports/ReportScreens.kt", "reports/BooksScreens.kt", "recurring/RecurringScreens.kt", "more/CsvSection.kt", "more/RecycleBin.kt", "more/BackupSection.kt",
    )

    @Test
    fun migratedScreensHaveNoHardcodedText() {
        val literalText = Regex("""\bText\(\s*"[^"]*[A-Za-z]{2}""")
        val offenders = migrated.flatMap { rel ->
            File(kotlinRoot, "app/openbill/ui/$rel").readLines().withIndex()
                // r.entity is stored sync data (a table name), not interface text.
                .filter { (_, line) -> literalText.containsMatchIn(line) && !line.trim().startsWith("//") && "r.entity" !in line }
                .map { (i, line) -> "$rel:${i + 1}: ${line.trim()}" }
        }
        assertTrue(offenders.isEmpty(), "Hardcoded text in migrated screens; use stringResource:\n" + offenders.joinToString("\n"))
    }
}
