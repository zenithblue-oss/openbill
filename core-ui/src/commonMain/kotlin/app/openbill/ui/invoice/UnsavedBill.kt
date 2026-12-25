package app.openbill.ui.invoice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.tax.ChargeTaxBasis
import app.openbill.core.tax.TaxMode
import app.openbill.ui.components.LocalAppMessages
import app.openbill.ui.res.Res
import app.openbill.ui.res.ied_bill_restored
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.getString

/**
 * The unsaved invoice or POS bill on screen. The Android shell keeps it in a private file while the app is in the
 * background, because Android may end the process there. Nothing is saved to the database. Main thread only.
 */
object UnsavedBill {
    /** Set while an editor is on screen; gives null when it has nothing to lose. */
    internal var open: (() -> String?)? = null
    /** What the ended process left, until an editor takes it. */
    private var pending: String? = null

    /** The text to keep in the file, or null to have no file. A bill still waiting behind the app lock is kept. */
    fun onBackground(): String? = open?.invoke() ?: pending

    /** [file] is the kept text; it counts only when no editor is alive, which then still has the bill itself. */
    fun onForeground(file: String?) {
        pending = if (open == null) file ?: pending else null
    }

    fun drop() {
        pending = null
    }

    /** The first editor to open gets the bill if it is its own ([key]); otherwise the bill is dropped. */
    internal fun take(key: String): BillSnapshot? = pending?.let { BillSnapshot.decode(it, key) }.also { pending = null }
}

/** Offers [model]'s bill to [UnsavedBill] while its screen is open, and says so when a bill was restored. */
@Composable
internal fun KeepUnsavedBill(model: InvoiceEditorModel) {
    val messages = LocalAppMessages.current
    DisposableEffect(model) {
        val own: () -> String? = model::snapshot
        UnsavedBill.open = own
        // The next editor may have registered before this one leaves (screens are animated).
        onDispose { if (UnsavedBill.open === own) UnsavedBill.open = null }
    }
    LaunchedEffect(model) { if (model.restored.await()) messages?.show(getString(Res.string.ied_bill_restored)) }
}

/** What the user entered, as text. Totals are computed again and the party is read again by its id. */
internal data class BillSnapshot(
    /** The draft this bill was already saved as, so saving it again does not make a second one. */
    val savedId: String?,
    val partyId: String?,
    val zeroRatedCustom: Set<String>,
    val state: InvoiceEditorState,
) {
    fun encode(key: String): String = buildList {
        add(row("bill", FORMAT, key))
        add(row("ids", savedId, partyId, list(zeroRatedCustom)))
        with(state) {
            add(row("head", type.name, referenceNumber, referenceVoucherId, godownId, placeOfSupply, dateText, notes, list(zeroedLines)))
            with(fields) {
                add(
                    row(
                        "fields", reverseCharge.toString(), transporterName, transporterId, transportMode, vehicleNumber, lrNumber,
                        lrDate?.toString(), distance, exportType?.name, shippingBillNumber, shippingBillDate?.toString(), portCode,
                        lutReference, currencyNote, currency, exchangeRate, ecommerceGstin, poNumber, poDate?.toString(), ewayBillNumber,
                    ),
                )
                custom.forEach { (label, value) -> add(row("custom", label, value)) }
            }
            lines.forEach { add(line("line", it)) }
            charges.forEach { add(charge("charge", it)) }
            roundingNotes.forEach { (line, note) -> add(row("note", line, note)) }
            // Needed when the app was left with a half-typed exchange rate: the prices start again from here.
            currencyBase?.let { base ->
                add(row("base", base.exchange?.first, base.exchange?.second?.scaledUnits?.toString(), list(base.zeroedLines)))
                base.lines.forEach { add(line("baseLine", it)) }
                base.charges.forEach { add(charge("baseCharge", it)) }
            }
        }
        add(row("end"))
    }.joinToString(RECORD)

    companion object {
        /** Raise it whenever a row changes: a snapshot of another app version is then dropped. */
        private const val FORMAT = "1"
        private const val RECORD = "\u001E"
        private const val FIELD = "\u001F"
        private const val ITEM = "\u001D"

        /** The bill belongs to one screen of one business and one user. */
        fun key(pos: Boolean, firmId: String, userId: String, voucherId: String?, type: VoucherType, returnOf: String?): String =
            listOf(if (pos) "pos" else "editor", firmId, userId, voucherId.orEmpty(), type.name, returnOf.orEmpty()).joinToString("|")

        /** Null for a bill of another [key], another format or a damaged text. */
        fun decode(text: String, key: String): BillSnapshot? = runCatching {
            val rows = text.split(RECORD).map { r -> r.split(FIELD).map { if (it == "-") null else it.also { v -> require(v.startsWith("+")) }.drop(1) } }
            require(rows.first() == listOf("bill", FORMAT, key) && rows.last() == listOf("end"))
            fun all(tag: String) = rows.filter { it[0] == tag }.map { it.drop(1) }
            val ids = all("ids").single()
            val head = all("head").single()
            val f = all("fields").single()
            BillSnapshot(
                savedId = ids[0],
                partyId = ids[1],
                zeroRatedCustom = items(ids[2]).toSet(),
                state = InvoiceEditorState(
                    type = VoucherType.valueOf(head[0]!!),
                    referenceNumber = head[1]!!,
                    referenceVoucherId = head[2],
                    godownId = head[3],
                    placeOfSupply = head[4]!!,
                    dateText = head[5]!!,
                    notes = head[6]!!,
                    zeroedLines = items(head[7]).toSet(),
                    fields = DocFieldsForm(
                        reverseCharge = f[0]!!.toBooleanStrict(),
                        transporterName = f[1]!!,
                        transporterId = f[2]!!,
                        transportMode = f[3]!!,
                        vehicleNumber = f[4]!!,
                        lrNumber = f[5]!!,
                        lrDate = f[6]?.let { LocalDate.parse(it) },
                        distance = f[7]!!,
                        exportType = f[8]?.let { ExportType.valueOf(it) },
                        shippingBillNumber = f[9]!!,
                        shippingBillDate = f[10]?.let { LocalDate.parse(it) },
                        portCode = f[11]!!,
                        lutReference = f[12]!!,
                        currencyNote = f[13]!!,
                        currency = f[14]!!,
                        exchangeRate = f[15]!!,
                        ecommerceGstin = f[16]!!,
                        poNumber = f[17]!!,
                        poDate = f[18]?.let { LocalDate.parse(it) },
                        ewayBillNumber = f[19]!!,
                        custom = all("custom").map { it[0]!! to it[1]!! },
                    ),
                    lines = all("line").map(::toLine),
                    charges = all("charge").map(::toCharge),
                    roundingNotes = all("note").associate { it[0]!! to it[1]!! },
                    currencyBase = all("base").singleOrNull()?.let { b ->
                        CurrencyBase(
                            exchange = b[0]?.let { it to Quantity.ofScaledUnits(b[1]!!.toLong()) },
                            lines = all("baseLine").map(::toLine),
                            charges = all("baseCharge").map(::toCharge),
                            zeroedLines = items(b[2]).toSet(),
                        )
                    },
                ),
            )
        }.getOrNull()

        private fun clean(text: String) = text.replace(RECORD, " ").replace(FIELD, " ").replace(ITEM, " ")
        private fun row(vararg values: String?): String = values.joinToString(FIELD) { v ->
            // The items of a list are cleaned in [list].
            if (v == null) "-" else "+" + v.replace(RECORD, " ").replace(FIELD, " ")
        }
        private fun list(values: Collection<String>): String? = values.takeIf { it.isNotEmpty() }?.joinToString(ITEM) { clean(it) }
        private fun items(text: String?): List<String> = text?.split(ITEM).orEmpty()

        private fun line(tag: String, l: DraftLine) = row(
            tag, l.key, l.itemId, l.description, l.hsnSac, l.unit, l.quantity.scaledUnits.toString(), l.rate.paise.toString(),
            l.discount.paise.toString(), l.gstRate.units.toString(), l.taxMode.name, l.discountPercent?.units?.toString(), l.batchNumber,
            l.expiryDate?.toString(), list(l.serialNumbers), l.freeQuantity.scaledUnits.toString(), l.itcEligible.toString(), l.sourceLineId,
        )

        private fun toLine(r: List<String?>) = DraftLine(
            key = r[0]!!,
            itemId = r[1],
            description = r[2]!!,
            hsnSac = r[3],
            unit = r[4],
            quantity = Quantity.ofScaledUnits(r[5]!!.toLong()),
            rate = Money.of(r[6]!!.toLong()),
            discount = Money.of(r[7]!!.toLong()),
            gstRate = Rate.ofBasisPointsHundredths(r[8]!!.toLong()),
            taxMode = TaxMode.valueOf(r[9]!!),
            discountPercent = r[10]?.let { Rate.ofBasisPointsHundredths(it.toLong()) },
            batchNumber = r[11],
            expiryDate = r[12]?.let { LocalDate.parse(it) },
            serialNumbers = items(r[13]),
            freeQuantity = Quantity.ofScaledUnits(r[14]!!.toLong()),
            itcEligible = r[15]!!.toBooleanStrict(),
            sourceLineId = r[16],
        )

        private fun charge(tag: String, c: DraftCharge) =
            row(tag, c.key, c.name, c.amount.paise.toString(), c.basis.name, c.gstRate.units.toString(), c.inclusive.toString())

        private fun toCharge(r: List<String?>) = DraftCharge(
            key = r[0]!!,
            name = r[1]!!,
            amount = Money.of(r[2]!!.toLong()),
            basis = ChargeTaxBasis.valueOf(r[3]!!),
            gstRate = Rate.ofBasisPointsHundredths(r[4]!!.toLong()),
            inclusive = r[5]!!.toBooleanStrict(),
        )
    }
}
