package app.openbill.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ChoosePrinterTest {
    private fun choose(chosen: String, default: String? = "Office") =
        DesktopPlatformServices.choosePrinter(chosen, { listOf("Office", "Counter") }, { it }, { default })

    @Test
    fun blankMeansTheDefaultAndANameMeansThatPrinter() {
        assertEquals("Office", choose(""))
        assertEquals("Counter", choose("Counter"))
        assertEquals("Counter", choose("Counter", default = null))
    }

    @Test
    fun aMissingPrinterIsAnErrorAndNeverTheDefault() {
        assertTrue("Attic" in assertFailsWith<IllegalStateException> { choose("Attic") }.message.orEmpty())
        assertFailsWith<IllegalStateException> { choose("", default = null) }
    }
}
