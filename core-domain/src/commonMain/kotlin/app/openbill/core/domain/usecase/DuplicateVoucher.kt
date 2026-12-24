package app.openbill.core.domain.usecase

import app.openbill.core.domain.model.OrderFulfilment
import app.openbill.core.domain.model.Voucher
import app.openbill.core.domain.model.VoucherStatus
import app.openbill.core.domain.model.isReturn
import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/**
 * A new unnumbered draft with this document's party, lines and charges, dated [date]. Serial
 * numbers and resolved batch rows are dropped: a unit cannot be sold twice, and the batch is
 * picked again for the new document. So is the reference number: a supplier's bill number or the
 * invoice a note corrects belongs to the old document only. A return keeps its invoice and the lines
 * it takes back, so posting the copy is still limited to what is left there.
 */
fun Voucher.duplicateAsDraft(id: String, date: LocalDate, financialYearId: String, newId: (Int) -> String, at: Instant): Voucher =
    copy(
        id = id, financialYearId = financialYearId, number = null, date = date, dueDate = null,
        referenceVoucherId = referenceVoucherId.takeIf { isReturn() }, referenceNumber = referenceNumber.takeIf { isReturn() },
        status = VoucherStatus.DRAFT, cancellationReason = null, postedAt = null, cancelledAt = null, restoredAt = null,
        createdAt = at, updatedAt = at, deletedAt = null, fulfilment = OrderFulfilment.NONE, heldAt = null, shortClosedAt = null, shortCloseNote = null,
        lines = lines.mapIndexed { i, l -> l.copy(id = newId(i), batchId = null, serialNumbers = emptyList(), sourceLineId = l.sourceLineId.takeIf { isReturn() }) },
        charges = charges.mapIndexed { i, c -> c.copy(id = newId(lines.size + i)) },
    )
