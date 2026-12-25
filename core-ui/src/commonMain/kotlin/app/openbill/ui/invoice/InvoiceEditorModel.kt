package app.openbill.ui.invoice

import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.Permission
import app.openbill.core.domain.model.Orders
import app.openbill.core.domain.model.Party
import app.openbill.core.domain.model.ReturnTerms
import app.openbill.core.domain.model.Returns
import app.openbill.core.domain.model.isOrder
import app.openbill.core.domain.model.orderTarget
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.tax.TaxMode
import app.openbill.ui.AppContainer
import app.openbill.ui.notify.ErrorCode
import app.openbill.ui.notify.recorded
import app.openbill.ui.Session
import app.openbill.ui.UiText
import app.openbill.ui.format.Fmt
import app.openbill.ui.format.Parse
import app.openbill.ui.forms.Validation
import app.openbill.ui.res.Res
import app.openbill.ui.res.val_line_description_required
import app.openbill.ui.res.val_line_quantity_positive
import app.openbill.ui.res.val_line_rate_valid
import app.openbill.ui.res.val_line_rate_permission
import app.openbill.ui.res.val_line_discount_permission
import app.openbill.ui.res.val_line_batch_required
import app.openbill.ui.res.val_line_free_qty
import app.openbill.ui.res.val_line_serial_whole_quantity
import app.openbill.ui.res.val_line_serials_count
import app.openbill.ui.res.val_line_serial_repeated
import app.openbill.ui.res.val_line_discount_format
import app.openbill.ui.res.val_line_discount_max
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** The line dialog's text inputs. */
data class LineForm(
    val key: String? = null,
    val itemId: String? = null,
    val description: String = "",
    val hsnSac: String? = null,
    val unit: String? = null,
    val quantity: String = "1",
    val rate: String = "",
    val discount: String = "",
    val gstRate: Rate = Rate.ofPercent(0),
    val inclusive: Boolean = false,
    val trackBatch: Boolean = false,
    val trackSerial: Boolean = false,
    val batchNumber: String = "",
    val expiryDate: LocalDate? = null,
    val serials: String = "",
    /** The item's alternate unit and primary units per one of it, for entering a quantity in it. */
    val altUnit: String? = null,
    val altFactor: Quantity? = null,
    /** [quantity] was just converted from [altUnit], so it is not one to convert again. */
    val altUsed: Boolean = false,
    /** Bonus units given or received free, on top of [quantity]. */
    val freeQuantity: String = "",
    val itcEligible: Boolean = true,
    /** The item's own sale prices; a user who cannot change prices must keep one (also enforced on save). */
    val listPrices: List<Money> = emptyList(),
    /** Read-only note under the rate: the party's special rate and the last rates charged to it. */
    val rateHint: String? = null,
    /** Returns: price and discount of the invoice line taken back. */
    val returnTerms: ReturnTerms? = null,
    /** The discount text that still follows [quantity] by [returnTerms]; another text was typed by hand and stays. */
    val autoDiscount: String? = null,
)

object LineRules {
    /** [partyPrice]: the party's special rate for the item (sales side), used instead of the item price and still overridable. */
    fun fromItem(item: Item, unitSymbol: String?, purchase: Boolean = false, altUnitSymbol: String? = null, partyPrice: Money? = null, rateHint: String? = null): LineForm {
        val price = (if (purchase) null else partyPrice) ?: if (purchase) item.purchasePrice else item.salePrice
        val stock = item.trackInventory && !item.isService
        return LineForm(
            itemId = item.id,
            description = item.name,
            hsnSac = item.hsnSac,
            unit = unitSymbol,
            quantity = "1",
            rate = if (price.paise == 0L) "" else price.format(),
            gstRate = item.taxRate,
            trackBatch = stock && item.trackBatch,
            trackSerial = stock && item.trackSerial,
            altUnit = altUnitSymbol?.takeIf { item.alternateUnitFactor != null },
            altFactor = item.alternateUnitFactor.takeIf { altUnitSymbol != null },
            listPrices = if (purchase) emptyList() else listOfNotNull(item.salePrice, item.wholesalePrice, partyPrice).filter { it.paise != 0L },
            rateHint = rateHint,
        )
    }

    /**
     * The price to offer for [item] after a line billed it at another rate, or null when nothing changed. Item and party
     * prices are always before GST, so a rate that includes it is converted first, for the comparison and for the offer.
     */
    fun changedItemPrice(line: DraftLine, item: Item, purchase: Boolean, listPrices: List<Money>): Money? {
        // One unit without discount; the taxable value does not depend on the state codes.
        val price = InvoiceMath.summarize(listOf(line.copy(quantity = Quantity.of(1), discount = Money.ZERO)), "29", "29", false, app.openbill.core.model.RoundingMode.HALF_UP).taxable
        val master = if (purchase) item.purchasePrice else item.salePrice
        return price.takeIf { it > Money.ZERO && it != master && it !in listPrices }
    }

    /**
     * An item line on a foreign-currency invoice: the rupee rate converted at [exchangeRate], and
     * the list prices too, so a cashier keeping the converted price is not changing it.
     */
    fun inCurrency(form: LineForm, exchangeRate: Quantity): LineForm {
        val inr = Parse.money(form.rate) ?: return form
        return form.copy(
            rate = InvoiceMath.fromInr(inr, exchangeRate).format(),
            listPrices = form.listPrices.map { InvoiceMath.fromInr(it, exchangeRate) },
        )
    }

    /** [amount] at the rate [from] as an amount at the rate [to] with the same rupee value; null is rupees. */
    fun convert(amount: Money, from: Quantity?, to: Quantity?): Money {
        val inr = if (from == null) amount else InvoiceMath.toInr(amount, from)
        return if (to == null) inr else InvoiceMath.fromInr(inr, to)
    }

    /** An entered [line] in another currency, at the same rupee value. */
    fun convert(line: DraftLine, from: Quantity?, to: Quantity?): DraftLine {
        val next = line.copy(rate = convert(line.rate, from, to))
        // Rounding the rate can take the line's value just below a discount that covers all of it.
        return next.copy(discount = line.discountPercent?.let { InvoiceMath.percentOf(next.gross, it) } ?: minOf(convert(line.discount, from, to), next.gross))
    }

    /** Text for a line whose rupee value moved by more than 1 % because [convert] rounds the unit price to 0.01; null otherwise. */
    fun roundingNote(line: DraftLine, next: DraftLine, from: Quantity?, to: Quantity?): String? {
        val old = convert(line.gross, from, null)
        val new = convert(next.gross, to, null)
        val moved = if (new > old) new - old else old - new
        return if (moved * 100 > old) "${line.description}: ${old.formatInr()} is now ${new.formatInr()}" else null
    }

    /** [text] read as a quantity of the alternate unit, converted to the primary unit; null if not a quantity. */
    fun fromAltUnits(text: String, factor: Quantity): String? {
        val q = Parse.quantity(text) ?: return null
        return Quantity.ofScaledUnits(app.openbill.core.model.Rounding.multiplyDivide(q.scaledUnits, factor.scaledUnits, 10_000L, app.openbill.core.model.RoundingMode.HALF_UP)).format()
    }

    /** Reads the quantity in the alternate unit, once: a second call changes nothing until another quantity is typed. */
    fun useAltUnits(form: LineForm): LineForm {
        val converted = form.altFactor?.takeIf { !form.altUsed }?.let { fromAltUnits(form.quantity, it) } ?: return form
        return withQuantity(form, converted).copy(altUsed = true)
    }

    /** Gives the form of a return line the [terms] of its invoice line. */
    fun asReturn(form: LineForm, line: DraftLine, terms: ReturnTerms?): LineForm =
        form.copy(returnTerms = terms, autoDiscount = form.discount.takeIf { terms?.keeps(line.quantity, line.discount) == true })

    /** Changes the quantity; on a return the invoice's discount goes down with it. */
    fun withQuantity(form: LineForm, text: String): LineForm {
        val next = form.copy(quantity = text, altUsed = false)
        val terms = form.returnTerms?.takeIf { form.discount == form.autoDiscount } ?: return next
        val discount = terms.discountFor(Parse.quantity(text) ?: return next).let { if (it.paise == 0L) "" else it.format() }
        return next.copy(discount = discount, autoDiscount = discount)
    }

    fun fromDraft(line: DraftLine, item: Item? = null, altUnitSymbol: String? = null): LineForm = LineForm(
        altUnit = altUnitSymbol?.takeIf { item?.alternateUnitFactor != null },
        altFactor = item?.alternateUnitFactor.takeIf { altUnitSymbol != null },
        trackBatch = item?.let { it.trackInventory && it.trackBatch } ?: (line.batchNumber != null),
        trackSerial = item?.let { it.trackInventory && it.trackSerial } ?: line.serialNumbers.isNotEmpty(),
        batchNumber = line.batchNumber.orEmpty(),
        expiryDate = line.expiryDate,
        serials = line.serialNumbers.joinToString("\n"),
        freeQuantity = if (line.freeQuantity.scaledUnits == 0L) "" else line.freeQuantity.format(),
        itcEligible = line.itcEligible,
        key = line.key,
        itemId = line.itemId,
        description = line.description,
        hsnSac = line.hsnSac,
        unit = line.unit,
        quantity = line.quantity.format(),
        rate = line.rate.format(),
        discount = when {
            line.discountPercent != null -> Fmt.percent(line.discountPercent!!) + "%"
            line.discount.paise == 0L -> ""
            else -> line.discount.format()
        },
        gstRate = line.gstRate,
        inclusive = line.taxMode == TaxMode.INCLUSIVE,
    )

    /** Discount accepts an amount ("25") or a percentage of the line value ("10%"). */
    fun discountAmount(text: String, gross: Money): Money? {
        val t = text.trim()
        if (t.isEmpty()) return Money.ZERO
        return if (t.endsWith("%")) {
            val pct = Parse.percent(t) ?: return null
            InvoiceMath.percentOf(gross, pct)
        } else {
            Parse.money(t)
        }
    }

    /**
     * Live total for the line editor (taxable value plus GST, no invoice-level rounding), or
     * null while the inputs are incomplete or invalid.
     */
    fun previewTotal(
        form: LineForm,
        firmStateCode: String,
        placeOfSupplyStateCode: String,
        rounding: app.openbill.core.model.RoundingMode,
        export: app.openbill.core.domain.model.ExportType? = null,
    ): Money? {
        val line = validate(form) { "preview" }.first ?: return null
        return runCatching {
            InvoiceMath.summarize(listOf(line), firmStateCode, placeOfSupplyStateCode, false, rounding, export = export).grandTotal
        }.getOrNull()
    }

    fun validate(form: LineForm, newKey: () -> String): Pair<DraftLine?, Map<String, UiText>> {
        val errors = mutableMapOf<String, UiText>()
        if (form.description.isBlank()) errors["description"] = UiText(Res.string.val_line_description_required)
        val qty = Parse.quantity(form.quantity)
        val free = if (form.freeQuantity.isBlank()) Quantity.of(0) else Parse.quantity(form.freeQuantity)
        // A return can take back free units alone.
        val freeOnly = qty == Quantity.of(0) && form.returnTerms != null && free != null && free > Quantity.of(0)
        if (!freeOnly && (qty == null || qty <= Quantity.of(0))) errors["quantity"] = UiText(Res.string.val_line_quantity_positive)
        val rate = Parse.money(form.rate)
        if (rate == null || rate.paise < 0) errors["rate"] = UiText(Res.string.val_line_rate_valid)
        // A return that keeps the invoice's own price and discount changes neither.
        val keepsInvoice = qty != null && rate != null && form.returnTerms?.let { t ->
            t.rate == rate && discountAmount(form.discount, InvoiceMath.gross(qty, rate))?.let { t.keeps(qty, it) } == true
        } == true
        val terms = form.returnTerms.takeIf { form.itemId != null }
        if (terms != null && !Access.can(Permission.MANAGE_MASTERS)) {
            if (qty != null && rate != null && !keepsInvoice) {
                if (rate != terms.rate) errors["rate"] = UiText(Res.string.val_line_rate_permission)
                else errors["discount"] = UiText(Res.string.val_line_discount_permission)
            }
        } else if (form.listPrices.isNotEmpty() && !Access.can(Permission.MANAGE_MASTERS)) {
            if (rate != null && rate !in form.listPrices) errors["rate"] = UiText(Res.string.val_line_rate_permission)
            if (form.discount.isNotBlank() && discountAmount(form.discount, Money.of(100_000_00L))?.paise != 0L) errors["discount"] = UiText(Res.string.val_line_discount_permission)
        }
        Validation.hsnError(form.hsnSac.orEmpty())?.let { errors["hsn"] = it }
        if (form.trackBatch && form.batchNumber.isBlank()) errors["batch"] = UiText(Res.string.val_line_batch_required)
        if (free == null || free < Quantity.of(0)) errors["free"] = UiText(Res.string.val_line_free_qty)
        val serials = serialList(form.serials)
        if (form.trackSerial && qty != null && free != null) {
            val units = Quantity.ofScaledUnits(qty.scaledUnits + free.scaledUnits)
            when {
                units.scaledUnits % 10_000L != 0L -> errors[if (free.scaledUnits % 10_000L != 0L) "free" else "quantity"] = UiText(Res.string.val_line_serial_whole_quantity)
                serials.size.toLong() != units.scaledUnits / 10_000L -> errors["serials"] = UiText(Res.string.val_line_serials_count, units.format(), serials.size)
                serials.distinct().size != serials.size -> errors["serials"] = UiText(Res.string.val_line_serial_repeated)
            }
        }
        if (errors.isNotEmpty()) return null to errors
        val gross = InvoiceMath.gross(qty!!, rate!!)
        val discount = discountAmount(form.discount, gross)
        if (discount == null || discount.paise < 0) {
            errors["discount"] = UiText(Res.string.val_line_discount_format)
        } else if (discount > gross) {
            errors["discount"] = UiText(Res.string.val_line_discount_max)
        }
        if (errors.isNotEmpty()) return null to errors
        return DraftLine(
            key = form.key ?: newKey(),
            itemId = form.itemId,
            description = form.description.trim(),
            hsnSac = form.hsnSac?.trim()?.ifBlank { null },
            unit = form.unit,
            quantity = qty,
            rate = rate,
            discount = discount!!,
            gstRate = form.gstRate,
            taxMode = if (form.inclusive) TaxMode.INCLUSIVE else TaxMode.EXCLUSIVE,
            discountPercent = form.discount.trim().takeIf { it.endsWith("%") }?.let { Parse.percent(it) },
            batchNumber = form.batchNumber.trim().takeIf { form.trackBatch && it.isNotEmpty() },
            expiryDate = form.expiryDate.takeIf { form.trackBatch },
            serialNumbers = if (form.trackSerial) serials else emptyList(),
            freeQuantity = free!!,
            itcEligible = form.itcEligible,
        ) to emptyMap()
    }

    fun serialList(text: String): List<String> = text.split('\n', ',', ';').map { it.trim() }.filter { it.isNotEmpty() }
}

data class InvoiceEditorState(
    val loaded: Boolean = false,
    val voucherId: String? = null,
    val type: VoucherType = VoucherType.SALE,
    /** Supplier's bill number (purchases) or the party's document number. */
    val referenceNumber: String = "",
    /** The bill or invoice a return (debit/credit note) reverses. */
    val referenceVoucherId: String? = null,
    val godownId: String? = null,
    val party: Party? = null,
    val placeOfSupply: String,
    val dateText: String,
    val notes: String = "",
    /** Reverse charge, export/SEZ, transport and the other optional header fields. */
    val fields: DocFieldsForm = DocFieldsForm(),
    val lines: List<DraftLine> = emptyList(),
    val charges: List<DraftCharge> = emptyList(),
    /** Totals in the document currency ([currency], or rupees). */
    val summary: TaxSummary? = null,
    /** Foreign-currency invoices: ISO code, and the rupee totals that are saved, posted and filed. */
    val currency: String? = null,
    val inrSummary: TaxSummary? = null,
    val calcError: String? = null,
    val errors: Map<String, String> = emptyMap(),
    val saving: Boolean = false,
    val failure: String? = null,
    /** Bumped on each rejected save so the screen can scroll the first error into view. */
    val rejectedSaves: Int = 0,
    /** True once the user has changed anything since the editor opened or last saved. */
    val dirty: Boolean = false,
    /** Shown once when leaving zero-rated export with custom lines still at the stored 0%. */
    val rateNotice: String? = null,
    /** Lines and charges from before the currency and rate fields were touched; null once something else changes. */
    val currencyBase: CurrencyBase? = null,
    /** By line key, the [LineRules.roundingNote] texts not shown yet. */
    val roundingNotes: Map<String, String> = emptyMap(),
    /** Keys of lines whose price became 0 by conversion, until the user saves the line; a price entered or loaded as 0 is never here. */
    val zeroedLines: Set<String> = emptySet(),
) {
    val zeroPriced: List<DraftLine> get() = lines.filter { it.key in zeroedLines && it.rate == Money.ZERO }

    /** The foreign currency and rupees per unit that [lines] and [charges] are in, or null for rupees. */
    fun exchange(): Pair<String, Quantity>? = DocFieldRules.exchange(fields).takeIf { DocFieldRules.supportsExport(type) }

    /**
     * Keeps the rupee value of the lines and charges when the currency is set, changed or removed since [before]. A new
     * rate for the same currency leaves the foreign prices alone. A rate is typed digit by digit, so every
     * keystroke starts from [currencyBase], not from amounts converted at a half-typed rate. The notice about
     * rounded prices waits for the end of the typing, too.
     */
    internal fun repriced(before: InvoiceEditorState): InvoiceEditorState =
        converted(before).let { if (it.currencyBase == null) it.withRoundingNotice() else it }

    /** Adds or replaces a line saved in the line form; a 0 the user saves there is meant. */
    internal fun withLine(line: DraftLine): InvoiceEditorState {
        val idx = lines.indexOfFirst { it.key == line.key }
        // The line form does not carry the order or invoice link; keep it across edits.
        val next = if (idx >= 0) lines.toMutableList().also { it[idx] = line.copy(sourceLineId = lines[idx].sourceLineId) } else lines + line
        return copy(lines = next, errors = errors - "lines", zeroedLines = zeroedLines - line.key)
    }

    /** Moves [roundingNotes] into the [rateNotice] dialog. */
    internal fun withRoundingNotice(): InvoiceEditorState = if (roundingNotes.isEmpty()) this else copy(
        rateNotice = listOfNotNull(
            rateNotice,
            "Prices are rounded to 0.01, so the value of these lines changed by more than 1%. Open each line and check its price.\n" +
                roundingNotes.values.joinToString("\n"),
        ).joinToString("\n\n"),
        roundingNotes = emptyMap(),
    )

    private fun converted(before: InvoiceEditorState): InvoiceEditorState {
        val typing = fields != before.fields &&
            fields.copy(currency = before.fields.currency, exchangeRate = before.fields.exchangeRate) == before.fields
        val to = exchange()
        if (!typing && to == before.exchange()) {
            // A line edited or removed just now needs no notice any more.
            val untouched = lines.filter { it in before.lines }.map { it.key }.toSet()
            return copy(currencyBase = null, roundingNotes = roundingNotes.filterKeys { it in untouched })
        }
        // Editing the currency code after a new rate for the same currency starts from that new rate.
        val settled = before.exchange()
        val rateDone = fields.currency != before.fields.currency && settled != null && settled.first == before.currencyBase?.exchange?.first
        val base = before.currencyBase?.takeIf { typing && !rateDone } ?: CurrencyBase(settled, before.lines, before.charges, before.zeroedLines)
        val from = base.exchange
        val same = from?.first == to?.first
        val next = if (same) base.lines else base.lines.map { LineRules.convert(it, from?.second, to?.second) }
        val pairs = base.lines.zip(next)
        return copy(
            lines = next,
            roundingNotes = if (same) emptyMap() else pairs.mapNotNull { (a, b) -> LineRules.roundingNote(a, b, from?.second, to?.second)?.let { a.key to it } }.toMap(),
            zeroedLines = base.zeroedLines + pairs.filter { (a, b) -> a.rate != Money.ZERO && b.rate == Money.ZERO }.map { it.first.key },
            charges = if (same) base.charges else base.charges.map { it.copy(amount = LineRules.convert(it.amount, from?.second, to?.second)) },
            currencyBase = base.takeIf { typing },
        )
    }
}

data class CurrencyBase(val exchange: Pair<String, Quantity>?, val lines: List<DraftLine>, val charges: List<DraftCharge>, val zeroedLines: Set<String>)

class InvoiceEditorModel(
    private val container: AppContainer,
    private val session: Session,
    private val voucherId: String?,
    private val scope: CoroutineScope,
    private val newType: VoucherType = VoucherType.SALE,
    /** A posted purchase bill or sale to prefill a return (debit/credit note) from, or a document to convert. */
    private val returnOf: String? = null,
    private val pos: Boolean = false,
) {
    private val firm = session.firm
    private val labels get() = CustomFieldLabels.load(container.platform.settingsStore, firm.id)
    private val _state = MutableStateFlow(
        InvoiceEditorState(
            loaded = voucherId == null && returnOf == null,
            type = newType,
            godownId = session.settings.defaultGodownId,
            placeOfSupply = firm.stateCode,
            dateText = container.today().toString(),
            fields = DocFieldsForm(custom = labels.map { it to "" }),
        ).recalculated(),
    )
    val state: StateFlow<InvoiceEditorState> = _state
    private var existing: Voucher? = null
    /** Keys of custom lines loaded from a zero-rated draft (their real rate was not stored). */
    private var zeroRatedCustom: Set<String> = emptySet()
    /** Returns only: the invoice or bill, and the returns already made from it. */
    private var returned: Pair<Voucher, List<Voucher>>? = null

    /** Read once: the bill stays with the user who opened it, also after the app lock signs them out. */
    private val snapshotKey = BillSnapshot.key(pos, firm.id, Access.actorId, voucherId, newType, returnOf)
    /** Done once the document is loaded; true if the bill of an ended process was laid over it. */
    internal val restored = CompletableDeferred<Boolean>()

    init {
        val snapshot = UnsavedBill.take(snapshotKey)
        val source = voucherId ?: returnOf
        if (source == null && snapshot == null) {
            restored.complete(false)
        } else {
            _state.update { it.copy(loaded = false) }
            scope.launch {
                if (source != null) load(source, asReturn = voucherId == null)
                val done = snapshot != null && runCatching { restore(snapshot) }.getOrDefault(false)
                _state.update { it.copy(loaded = true) }
                restored.complete(done)
            }
        }
    }

    /** The unsaved bill as text for [UnsavedBill], or null when there is nothing to lose. */
    internal fun snapshot(): String? = _state.value
        // A bill being saved is left out: the save may still finish, and restoring it would make it twice.
        .takeIf { it.loaded && it.dirty && !it.saving && (!pos || it.lines.isNotEmpty()) }
        ?.let { BillSnapshot(existing?.id, it.party?.id, zeroRatedCustom, it).encode(snapshotKey) }

    private suspend fun restore(snapshot: BillSnapshot): Boolean {
        // The document cannot be edited any more (posted meanwhile, nothing left to return): the reason stays on screen.
        if (_state.value.failure != null) return false
        val repos = container.repositories
        val saved = if (voucherId != null || snapshot.savedId == null) existing
        else repos.vouchers.findVoucher(snapshot.savedId)?.takeIf { it.status == VoucherStatus.DRAFT && it.deletedAt == null } ?: return false
        val party = snapshot.partyId?.let { repos.parties.findParty(it) }
        existing = saved
        zeroRatedCustom = snapshot.zeroRatedCustom
        _state.update { snapshot.state.copy(voucherId = saved?.id, party = party, errors = it.errors, dirty = true).recalculated() }
        return true
    }

    private suspend fun load(id: String, asReturn: Boolean = false) {
        val repos = container.repositories
        val found = repos.vouchers.findVoucher(id)
        var linesNotice: String? = null
        val v = if (asReturn && found != null) {
            // A quotation/proforma/challan converts to an invoice (a quotation also to a sales
            // order), an order to its invoice or bill for what is still pending; a bill or
            // invoice to its return.
            val convert = found.type.isIssueOnly()
            if (found.status != VoucherStatus.POSTED) {
                _state.update { it.copy(loaded = true, failure = if (convert) "Issue the document before converting it" else "Only posted documents can be returned") }
                return
            }
            val order = found.type.isOrder()
            val earlier = if (order || !convert) repos.vouchers.observeConversions(found.id).first() else emptyList()
            val lines = if (order) {
                Orders.conversionLines(found, earlier, container::newId) ?: run {
                    _state.update { it.copy(loaded = true, failure = "Nothing is pending on this order: it is fully invoiced, or a draft already holds the rest") }
                    return
                }
            } else if (convert) {
                found.lines.map { it.copy(id = container.newId()) }
            } else {
                Returns.remainingLines(found, earlier, container::newId) ?: run {
                    val left = Returns.valueLeft(found, earlier)
                    if (left == Money.ZERO) {
                        val type = if (found.type == VoucherType.PURCHASE) VoucherType.DEBIT_NOTE else VoucherType.CREDIT_NOTE
                        _state.update { it.copy(loaded = true, type = type, failure = "Nothing is left to return: everything on ${found.number} has already been returned") }
                        return
                    }
                    linesNotice = "All items on ${found.number} have been returned, but ${left.formatInr()} is not credited yet. " +
                        "To credit it (freight or another charge), add it under Additional charges with its GST rate."
                    emptyList()
                }
            }
            // Charges (freight, packing) are billed once, with the first conversion of an order.
            val chargesOnce = !order || earlier.none { it.status != VoucherStatus.CANCELLED }
            found.copy(
                type = when {
                    order -> found.type.orderTarget()!!
                    convert && found.type == VoucherType.QUOTATION && newType == VoucherType.SALES_ORDER -> VoucherType.SALES_ORDER
                    convert -> VoucherType.SALE
                    found.type == VoucherType.PURCHASE -> VoucherType.DEBIT_NOTE
                    else -> VoucherType.CREDIT_NOTE
                },
                referenceVoucherId = found.id,
                referenceNumber = if (convert) null else found.number,
                status = VoucherStatus.DRAFT,
                number = null,
                date = container.today(),
                lines = lines,
                charges = if (convert && chargesOnce) found.charges.map { it.copy(id = container.newId()) } else emptyList(),
                notes = if (convert) found.notes else null,
                fulfilment = app.openbill.core.domain.model.OrderFulfilment.NONE,
                // A bill made from our purchase order quotes it.
                poNumber = if (found.type == VoucherType.PURCHASE_ORDER) found.number else found.poNumber,
                poDate = if (found.type == VoucherType.PURCHASE_ORDER) found.date else found.poDate,
            )
        } else {
            found
        }
        if (v == null || v.status != VoucherStatus.DRAFT) {
            _state.update { it.copy(loaded = true, failure = "Only drafts can be edited") }
            return
        }
        if (!asReturn) existing = v
        loadReturned(v.type, v.referenceVoucherId)
        val party = v.partyId?.let { repos.parties.findParty(it) }
        val units = repos.catalog.observeUnits(firm.id).first().associateBy { it.id }
        // Zero-rated exports store 0% lines; reload the item's own rate so switching back to a
        // regular supply taxes them again. Custom lines have no master rate: [setFields] prompts.
        val zeroRated = v.export?.type?.withTax == false
        val lines = v.lines.map { line ->
            val item = line.itemId?.let { repos.catalog.findItem(it) }
            val draft = InvoiceMath.fromVoucherLine(line, item?.let { units[it.unitId]?.symbol })
            if (zeroRated && item != null) draft.copy(gstRate = item.taxRate) else draft
        }
        zeroRatedCustom = if (zeroRated) lines.filter { it.itemId == null }.map { it.key }.toSet() else emptySet()
        _state.value = InvoiceEditorState(
            loaded = true,
            voucherId = if (asReturn) null else v.id,
            type = v.type,
            referenceNumber = v.referenceNumber.orEmpty(),
            referenceVoucherId = v.referenceVoucherId,
            godownId = v.lines.firstNotNullOfOrNull { it.godownId } ?: session.settings.defaultGodownId,
            party = party,
            placeOfSupply = v.placeOfSupplyStateCode,
            dateText = v.date.toString(),
            notes = v.notes.orEmpty(),
            // A return keeps the tax flags of what it reverses, not its transport or PO.
            fields = DocFieldRules.from(v, labels, keepShipping = !asReturn || found?.type?.isIssueOnly() == true),
            lines = lines,
            charges = v.charges.sortedBy { it.sortOrder }.map(InvoiceMath::fromVoucherCharge),
            errors = linesNotice?.let { mapOf("lines" to it) }.orEmpty(),
        ).recalculated()
    }

    private suspend fun loadReturned(type: VoucherType, invoiceId: String?) {
        if (type != VoucherType.CREDIT_NOTE && type != VoucherType.DEBIT_NOTE) return
        val vouchers = container.repositories.vouchers
        returned = invoiceId?.let { vouchers.findVoucher(it) }?.let { it to vouchers.observeConversions(it.id).first() }
    }

    /** A return's round-off makes several part returns add up to the invoice, see [Returns.total]. */
    private fun TaxSummary.withinInvoice(roundToRupee: Boolean): TaxSummary {
        val (invoice, returns) = returned ?: return this
        val exact = grandTotal - roundOff
        // The draft being edited is not posted, so it is never among the returns that count.
        val total = Returns.total(invoice, returns, exact) { if (roundToRupee) it.roundToRupee(session.settings.roundingMode) else it }
        return copy(roundOff = total - exact, grandTotal = total)
    }

    private fun InvoiceEditorState.recalculated(): InvoiceEditorState = runCatching {
        val export = fields.exportType.takeIf { DocFieldRules.supportsExport(type) }
        val fx = exchange()
        // Foreign-currency invoices are not rounded to the rupee: the buyer pays the exact amount.
        val round = session.settings.roundToRupee && fx == null
        fun calc(rate: app.openbill.core.model.Quantity?) = InvoiceMath.summarize(
            lines, firm.stateCode, placeOfSupply, round, session.settings.roundingMode, charges,
            reverseCharge = fields.reverseCharge && DocFieldRules.supportsReverseCharge(type),
            export = export,
            exchangeRate = rate,
        )
        Triple(calc(null).let { if (fx == null) it.withinInvoice(round) else it }, fx?.first, fx?.let { calc(it.second).withinInvoice(round) })
    }.fold(
        onSuccess = { (s, code, inr) -> copy(summary = s, currency = code, inrSummary = inr, calcError = null) },
        onFailure = { copy(summary = null, currency = null, inrSummary = null, calcError = it.message ?: "Cannot compute totals") },
    )

    private fun mutate(transform: (InvoiceEditorState) -> InvoiceEditorState) {
        _state.update { transform(it).repriced(it).copy(dirty = true).recalculated() }
    }

    fun setParty(party: Party) = mutate {
        val pos = if (it.fields.exportType?.sez == false) EXPORT_POS
        else party.shipToStateCode() ?: party.stateCode ?: Validation.stateFromGstin(party.gstin.orEmpty()) ?: firm.stateCode
        val f = if (party.id != it.party?.id) withPartyCurrency(it, it.fields, party) else it.fields
        it.copy(party = party, placeOfSupply = pos, fields = f, errors = it.errors - "party" - "reverseCharge" - "export")
    }

    /**
     * A new export/SEZ invoice takes the party's default currency when none is set yet; the
     * exchange rate is still entered. Applied only when the party is chosen or export is turned
     * on, so clearing the currency afterwards sticks.
     */
    private fun withPartyCurrency(s: InvoiceEditorState, f: DocFieldsForm, party: Party?): DocFieldsForm {
        val code = party?.defaultCurrency ?: return f
        val applies = voucherId == null && f.exportType != null && f.currency.isBlank() &&
            DocFieldRules.supportsExport(s.type) && Access.can(Permission.MANAGE_MASTERS)
        return if (applies) f.copy(currency = code) else f
    }

    fun setPlaceOfSupply(code: String) = mutate { it.copy(placeOfSupply = code) }

    /** Exports take place of supply 96 (other countries); leaving export goes back to the party's state. */
    fun setFields(form: DocFieldsForm) = mutate { s ->
        val f = if (s.fields.exportType == null) withPartyCurrency(s, form, s.party) else form
        val wasExport = s.fields.exportType?.sez == false
        val isExport = f.exportType?.sez == false
        val pos = when {
            isExport -> EXPORT_POS
            wasExport -> s.party?.let { p -> p.shipToStateCode() ?: p.stateCode } ?: firm.stateCode
            else -> s.placeOfSupply
        }
        val stillZero = s.lines.filter { it.key in zeroRatedCustom && it.gstRate.units == 0L }
        val notice = if (f.exportType?.withTax != false && stillZero.isNotEmpty()) {
            zeroRatedCustom = emptySet()
            "These custom lines were saved zero-rated for export and are still at 0% GST: " +
                stillZero.joinToString { it.description } + ". Open each line and set its GST rate."
        } else {
            s.rateNotice
        }
        s.copy(fields = f, placeOfSupply = pos, errors = s.errors - FIELD_ERRORS, rateNotice = notice)
    }

    fun dismissRateNotice() = _state.update { it.copy(rateNotice = null) }

    fun setCustomLabels(labels: List<String>) = CustomFieldLabels.save(container.platform.settingsStore, firm.id, labels)
    fun setDate(text: String) = mutate { it.copy(dateText = text, errors = it.errors - "date") }
    fun setNotes(text: String) = mutate { it.copy(notes = text) }
    fun setReferenceNumber(text: String) = mutate { it.copy(referenceNumber = text) }
    fun setGodown(id: String) = mutate { it.copy(godownId = id) }

    fun upsertLine(line: DraftLine) = mutate { it.withLine(line) }

    /** The line form of a return knows the invoice line's price and discount. */
    fun returnForm(form: LineForm, line: DraftLine): LineForm =
        returned?.let { (invoice, returns) -> LineRules.asReturn(form, line, Returns.terms(invoice, returns, line.sourceLineId)) } ?: form

    fun removeLine(key: String) = mutate { s -> s.copy(lines = s.lines.filterNot { it.key == key }) }

    fun newCharge(): ChargeForm = returned?.let { (invoice, _) -> ChargeRules.forReturn(invoice, _state.value) } ?: ChargeForm()

    fun upsertCharge(charge: DraftCharge) = mutate { s ->
        val idx = s.charges.indexOfFirst { it.key == charge.key }
        s.copy(charges = if (idx >= 0) s.charges.toMutableList().also { it[idx] = charge } else s.charges + charge)
    }

    fun removeCharge(key: String) = mutate { s -> s.copy(charges = s.charges.filterNot { it.key == key }) }

    fun newKey(): String = container.newId()

    fun previewTotal(form: LineForm): Money? = _state.value.let { s ->
        LineRules.previewTotal(form, firm.stateCode, s.placeOfSupply, session.settings.roundingMode, s.fields.exportType.takeIf { DocFieldRules.supportsExport(s.type) })
    }

    fun validateForSave(post: Boolean): Map<String, String> {
        val s = _state.value
        return DocFieldRules.validate(s.fields, s.type, s.party, post) + buildMap {
            val date = Parse.date(s.dateText)
            if (date == null) put("date", "Use YYYY-MM-DD, e.g. ${container.today()}")
            else if (session.financialYearFor(date) == null) put("date", "No financial year covers this date")
            if (post && s.party == null) put("party", "Choose a party")
            // After all goods came back, the freight can still be credited alone.
            if (post && s.lines.isEmpty() && (returned == null || s.charges.isEmpty())) put("lines", "Add at least one item")
            if (s.summary == null) put("lines", s.calcError ?: "Totals could not be computed")
            // A return of free units, or of a few paise, can come to zero.
            else if (post && (s.summary.grandTotal < Money.ZERO || (s.summary.grandTotal == Money.ZERO && returned == null))) put("lines", "Invoice total must be above zero")
            // Drafts too: a reopened draft no longer knows that the price was not typed as 0.
            if (s.zeroPriced.isNotEmpty()) put("lines", "Converting the currency rounded these prices to 0: ${s.zeroPriced.joinToString { it.description }}. Open each line and set its price, or save it at 0 if that is meant.")
        }
    }

    /** False until an existing draft has loaded (or if it could not be), so a save never forks a new voucher. */
    fun canSave(s: InvoiceEditorState = _state.value): Boolean = s.loaded && (voucherId == null || existing != null) &&
        // The source could not be used (nothing left, not posted): the empty form must not become an unlinked document.
        (returnOf == null || s.referenceVoucherId != null)

    /**
     * Saves the draft, and posts it (allocating the number) when [post] is true. [hold] parks the
     * draft as a POS held bill; otherwise a held draft stays held until it is posted. [poster]
     * replaces the plain post (POS posts and records payments in one transaction).
     */
    fun save(
        post: Boolean,
        hold: Boolean = false,
        poster: suspend (voucherId: String) -> Unit = { container.postVoucher(it, container.now()) },
        onDone: (voucherId: String, posted: Boolean) -> Unit,
    ) {
        // A second press before the button is redrawn as busy must not save a second voucher.
        if (!canSave() || _state.value.saving) return
        // Saved right after typing the rate: show the rounded prices first; the next press saves.
        if (_state.value.roundingNotes.isNotEmpty()) {
            _state.update { it.withRoundingNotice() }
            return
        }
        val errors = validateForSave(post)
        if (errors.isNotEmpty()) {
            _state.update { it.copy(errors = errors, rejectedSaves = it.rejectedSaves + 1) }
            return
        }
        val s = _state.value
        _state.update { it.copy(saving = true, failure = null) }
        scope.launch {
            val now = container.now()
            val date = Parse.date(s.dateText)!!
            val fy = session.financialYearFor(date)!!
            // Rupee totals are what is stored; a foreign-currency invoice keeps its entered rates beside them.
            val summary = s.inrSummary ?: s.summary!!
            val id = existing?.id ?: container.newId()
            val f = s.fields
            val export = DocFieldRules.export(f).takeIf { DocFieldRules.supportsExport(s.type) }
            val fxRate = export?.exchangeRate
            val voucher = Voucher(
                reverseCharge = f.reverseCharge && DocFieldRules.supportsReverseCharge(s.type),
                transport = DocFieldRules.transport(f),
                export = export,
                ecommerceGstin = DocFieldRules.ecommerceGstin(f).takeIf { DocFieldRules.supportsEcommerce(s.type) },
                poNumber = DocFieldRules.clean(f.poNumber).ifEmpty { null },
                poDate = f.poDate,
                ewayBillNumber = f.ewayBillNumber.filterNot { it == ' ' }.ifEmpty { null },
                customFields = DocFieldRules.custom(f),
                id = id,
                firmId = firm.id,
                financialYearId = fy.id,
                type = s.type,
                date = date,
                // A sale's due date follows the party's credit terms; otherwise a draft keeps the one it had.
                dueDate = (if (s.type == VoucherType.SALE) s.party?.dueDateFor(date) else null)
                    ?: existing?.dueDate?.takeIf { it >= date },
                referenceVoucherId = s.referenceVoucherId,
                referenceNumber = s.referenceNumber.trim().ifBlank { null },
                partyId = s.party?.id,
                status = VoucherStatus.DRAFT,
                placeOfSupplyStateCode = s.placeOfSupply,
                lines = InvoiceMath.toVoucherLines(s.lines, summary, s.godownId, export?.type, fxRate) { it.key },
                charges = InvoiceMath.toVoucherCharges(s.charges, summary, fxRate) { it.key },
                subtotal = summary.gross,
                discount = summary.discount,
                // Header taxable value and tax include charges, so total = taxable + tax + roundOff.
                taxable = summary.taxable + summary.chargesTaxable,
                tax = summary.totalTax,
                roundOff = summary.roundOff,
                total = summary.grandTotal,
                notes = s.notes.trim().ifBlank { null },
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                // Kept through a failed post so the bill stays in the held list.
                heldAt = if (hold) now else existing?.heldAt,
            )
            val saved = runCatching { container.repositories.vouchers.saveDraft(voucher) }
            if (saved.isFailure) {
                _state.update { it.copy(saving = false, failure = saved.exceptionOrNull()?.message ?: "Could not save") }
                return@launch
            }
            existing = voucher
            _state.update { it.copy(voucherId = id, dirty = false) }
            if (!post) {
                onDone(id, false)
                return@launch
            }
            runCatching { poster(id) }.recorded(container, ErrorCode.POST_DOCUMENT)
                .onSuccess { onDone(id, true) }
                .onFailure { e ->
                    // Another return may have been posted since this one was opened.
                    loadReturned(s.type, s.referenceVoucherId)
                    _state.update { it.copy(saving = false, failure = "Saved as draft, but posting failed: ${e.message}").recalculated() }
                }
        }
    }

    fun parsedDate(): LocalDate? = Parse.date(_state.value.dateText)

    /** Records that the user went ahead despite the filing-period warning. */
    fun acknowledgeFilingPeriod(voucherId: String?, action: String) {
        scope.launch {
            runCatching {
                container.repositories.audit.record(
                    app.openbill.core.domain.model.AuditEvent(
                        id = container.newId(), firmId = firm.id, entityType = "voucher", entityId = voucherId ?: "new",
                        voucherId = voucherId, action = "filing_period_warning_acknowledged",
                        detailsJson = "{\"action\":\"$action\",\"date\":\"${_state.value.dateText}\"}", createdAt = container.now(),
                    ),
                )
            }
        }
    }

    private companion object {
        /** GSTR-1 place of supply for exports: other countries. */
        const val EXPORT_POS = "96"
        val FIELD_ERRORS = setOf("eco", "transporterId", "vehicle", "distance", "eway", "port", "reverseCharge", "export", "currency", "exchangeRate")
    }
}
