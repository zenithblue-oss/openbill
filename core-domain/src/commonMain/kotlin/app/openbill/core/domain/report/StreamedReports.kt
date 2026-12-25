package app.openbill.core.domain.report

import app.openbill.core.domain.model.AccountTransaction
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.repository.Repositories
import app.openbill.core.domain.model.VoucherStatus
import kotlinx.coroutines.flow.first
import app.openbill.core.model.OnProgress
import app.openbill.core.model.Progress

/*
 * Reports whose output grows with the number of vouchers (registers, Tally XML) stream week
 * by week and write straight to [Appendable], so a year at 1M invoices never sits in memory
 * (docs/14-performance.md). Output is identical to the in-memory [Reports] and [TallyXml].
 */

/** Firm masters (active parties plus any deleted ones in [partyIds], items, units, accounts) with no vouchers or history. */
suspend fun Repositories.reportMasters(firmId: String, period: ReportPeriod, partyIds: Iterable<String> = emptyList()): ReportData = ReportData(
    firm = firms.findFirm(firmId) ?: throw IllegalArgumentException("Unknown firm: $firmId"),
    settings = firms.findSettings(firmId),
    period = period,
    vouchers = emptyList(),
    parties = withDeletedParties(parties.observeParties(firmId).first(), partyIds),
    items = catalog.observeItems(firmId).first(),
    units = catalog.observeUnits(firmId).first(),
    accounts = ledger.observeAccounts(firmId).first(),
    journal = emptyList(),
    stock = emptyList(),
    partyMovements = emptyList(),
)

/**
 * Calls [block] for each [days]-day slice of [masters]' period, oldest first, with the slice's
 * non-deleted vouchers and, if [withJournal], their journal lines (in account order, as the
 * full snapshot has them). With a [register], only the vouchers it lists.
 */
suspend fun Repositories.forEachReportSlice(
    masters: ReportData,
    withJournal: Boolean = false,
    days: Int = 7,
    register: Reports.Register? = null,
    block: suspend (ReportData) -> Unit,
) {
    masters.period.slices(days).forEach { block(loadSlice(masters, it, withJournal, register)) }
}

private suspend fun Repositories.loadSlice(masters: ReportData, slice: ReportPeriod, withJournal: Boolean, register: Reports.Register? = null): ReportData {
    val accountOrder = masters.accounts.withIndex().associate { it.value.id to it.index }
    val list = if (register == null) vouchers.observeVouchers(masters.firm.id, slice.from, slice.to).first().filter { it.deletedAt == null }
    else vouchers.observeRegister(masters.firm.id, register.types, register.filter.status, register.filter.partyId, slice.from, slice.to).first()
    val journal = if (!withJournal) emptyList() else {
        val byId = list.associateBy { it.id }
        ledger.journalEntriesForVouchers(list.filter { it.status == VoucherStatus.POSTED }.map { it.id })
            .sortedBy { accountOrder[it.accountId] ?: Int.MAX_VALUE }
            .map { e -> byId.getValue(e.voucherId).let { AccountTransaction(e, it.type, it.number, it.partyId) } }
    }
    // Tally (withJournal) loads deleted parties up front: a namesake found in one slice only would change its ledger names.
    val parties = if (withJournal) masters.parties else withDeletedParties(masters.parties, list.map { it.partyId })
    return ReportData(
        masters.firm, masters.settings, slice, list, parties, masters.items, masters.units,
        masters.accounts, journal, emptyList(), emptyList(),
    )
}

/**
 * Register rows a page at a time for the on-screen table: only the current week's vouchers are
 * loaded, and the rows come out exactly as in [Reports.register]. Not thread-safe.
 */
class RegisterPager internal constructor(private val repos: Repositories, private val masters: ReportData, sales: Boolean, filter: RegisterFilter) {
    private val register = Reports.Register(masters, sales, filter)
    val title get() = register.title
    val columns get() = register.columns
    private val slices = masters.period.slices().iterator()
    private val pending = ArrayDeque<Pair<Voucher, ReportData>>()
    val exhausted get() = pending.isEmpty() && !slices.hasNext()

    suspend fun next(limit: Int = REGISTER_PAGE): List<List<String>> {
        while (pending.size < limit && slices.hasNext()) {
            val slice = repos.loadSlice(masters, slices.next(), false, register)
            register.vouchers(slice).mapTo(pending) { it to slice }
        }
        return List(minOf(limit, pending.size)) { pending.removeFirst().let { (v, slice) -> register.row(v, slice) } }
    }
}

suspend fun Repositories.registerPager(firmId: String, period: ReportPeriod, sales: Boolean, filter: RegisterFilter = RegisterFilter()) =
    RegisterPager(this, reportMasters(firmId, period, listOfNotNull(filter.partyId)), sales, filter)

/**
 * Totals row of the register without keeping any rows; same figures as [Reports.register].
 * shortcut: tax heads are derived per voucher (rounding, place of supply), so this walks the
 * period week by week instead of one SQL SUM; swap for SQL if heads are ever stored.
 */
suspend fun Repositories.registerTotals(firmId: String, period: ReportPeriod, sales: Boolean, filter: RegisterFilter = RegisterFilter()): List<String> {
    val masters = reportMasters(firmId, period)
    val r = Reports.Register(masters, sales, filter)
    forEachReportSlice(masters, register = r) { slice -> r.vouchers(slice).forEach { r.row(it, slice) } }
    return r.totals()
}

/** The sales or purchase register of [period] as CSV, exactly as `Reports.register(...).toCsv()`; progress counts weeks. */
suspend fun Repositories.writeRegisterCsv(firmId: String, period: ReportPeriod, sales: Boolean, out: Appendable, onProgress: OnProgress = {}, filter: RegisterFilter = RegisterFilter()) {
    onProgress(Progress("Reading masters"))
    val masters = reportMasters(firmId, period)
    val r = Reports.Register(masters, sales, filter)
    val weeks = period.slices().size.toLong()
    var done = 0L
    out.append(ReportTable.csvRow(r.columns.map { it.label })).append("\r\n")
    onProgress(Progress(REGISTER_STAGE, 0, weeks))
    forEachReportSlice(masters, register = r) { slice ->
        r.vouchers(slice).forEach { out.append(ReportTable.csvRow(r.row(it, slice))).append("\r\n") }
        onProgress(Progress(REGISTER_STAGE, ++done, weeks))
    }
    out.append(ReportTable.csvRow(r.totals())).append("\r\n")
}

/**
 * Tally XML of [period], exactly as `TallyXml.export(loadReportData(...))`. Two passes, since
 * ledger masters come first; progress counts weeks over both passes.
 */
suspend fun Repositories.writeTallyXml(firmId: String, period: ReportPeriod, out: Appendable, onProgress: OnProgress = {}) {
    onProgress(Progress("Reading masters"))
    // Every deleted party, not only those in [period]: a namesake's ledger name must be the same in every export.
    val masters = reportMasters(firmId, period, parties.deletedPartyIds(firmId))
    val total = 2L * period.slices().size
    var done = 0L
    onProgress(Progress(TALLY_STAGE, 0, total))
    val ledgers = LinkedHashMap<String, TallyXml.Ledger>()
    forEachReportSlice(masters, withJournal = true) {
        TallyXml.collectMasters(TallyXml.vouchersOf(it), ledgers)
        onProgress(Progress(TALLY_STAGE, ++done, total))
    }
    TallyXml.appendHeader(out, masters, ledgers.values)
    forEachReportSlice(masters, withJournal = true) { slice ->
        TallyXml.vouchersOf(slice).forEach { (v, lines) -> TallyXml.appendVoucher(out, slice, v, lines) }
        onProgress(Progress(TALLY_STAGE, ++done, total))
    }
    TallyXml.appendFooter(out)
}

const val REGISTER_PAGE = 200
private const val REGISTER_STAGE = "Writing register (weeks)"
private const val TALLY_STAGE = "Writing Tally XML (weeks, two passes)"
