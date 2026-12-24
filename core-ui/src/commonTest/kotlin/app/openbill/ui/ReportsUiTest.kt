package app.openbill.ui

import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.Role
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.model.permissions
import app.openbill.core.domain.report.ColumnKind
import app.openbill.core.domain.report.ReportColumn
import app.openbill.core.domain.report.ReportTable
import app.openbill.core.model.Money
import app.openbill.ui.components.countLabel
import app.openbill.ui.UiText
import app.openbill.ui.res.Res
import app.openbill.ui.res.misc_progress_count
import app.openbill.ui.nav.Route
import app.openbill.ui.pdf.DrawOp
import app.openbill.ui.reports.ReportPdf
import app.openbill.ui.reports.documentSummary
import app.openbill.ui.reports.reportCell
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

class ReportsUiTest {
    @Test
    fun reportRoutesSurviveTheirKeys() {
        listOf(Route.Reports, Route.AuditLog, Route.BooksLock, Route.Report("gstr1", "2026-10-01", "2026-10-31"), Route.Report("party-statement", "2026-04-01", "2027-03-31", "p1"))
            .forEach { assertEquals(it, Route.fromKey(it.key)) }
    }

    @Test
    fun activityLogNamesTheDocument() {
        val at = Instant.parse("2026-12-24T00:00:00Z")
        val draft = Voucher(
            id = "v", firmId = "f", financialYearId = "fy", type = VoucherType.SALE, date = LocalDate(2026, 12, 24),
            placeOfSupplyStateCode = "27", total = Money.of(50_000), createdAt = at, updatedAt = at,
        )
        assertEquals("Invoice · Draft · Asha · ₹500.00 · 24-12-2026", documentSummary(draft, "Invoice", "Draft", "Asha"))
        assertEquals("Invoice · INV-7 · ₹500.00", documentSummary(draft.copy(number = "INV-7", status = VoucherStatus.POSTED, postedAt = at), "Invoice", "Draft", null))
        // The log names purchase documents and their amounts.
        Role.entries.filter { Permission.VIEW_ACTIVITY in it.permissions }.forEach { assertTrue(Permission.VIEW_PURCHASES in it.permissions, it.name) }
    }

    @Test
    fun cellsUseIndianGroupingAndDisplayDates() {
        assertEquals("1,23,456.50", reportCell(ColumnKind.MONEY, "123456.50"))
        assertEquals("−12.00", reportCell(ColumnKind.MONEY, "-12.00"))
        assertEquals("05-10-2026", reportCell(ColumnKind.DATE, "2026-10-05"))
    }

    @Test
    fun progressCountsUseIndianGrouping() {
        assertEquals(
            UiText(Res.string.misc_progress_count, 43, "17,00,000", "38,95,400"),
            app.openbill.core.model.Progress("x", 1_700_000, 3_895_400).countLabel(),
        )
    }

    @Test
    fun pdfPaginatesLongReports() {
        val t = ReportTable("Day book", listOf(ReportColumn("n", "No"), ReportColumn("a", "Amount", ColumnKind.MONEY)), List(200) { listOf("V$it", "10.00") }, listOf("Total", "2000.00"))
        val layout = ReportPdf.layout(t, "Firm", "Oct 2026") { s, _, size -> s.length * size * 0.5f }
        assertTrue(layout.pages.size > 1)
        assertTrue(layout.pages.last().ops.filterIsInstance<DrawOp.Text>().any { it.text == "2,000.00" })
    }
}
