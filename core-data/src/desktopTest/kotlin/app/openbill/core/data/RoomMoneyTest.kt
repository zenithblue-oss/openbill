package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.AllocationRequest
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.service.PartyAgeing
import app.openbill.core.domain.usecase.MoneyVoucherInput
import app.openbill.core.domain.usecase.MoneyVouchers
import app.openbill.core.model.Money
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

class RoomMoneyTest {
    private lateinit var db: OpenBillDatabase
    private lateinit var ledger: RoomLedgerRepository
    private lateinit var payments: RoomPaymentRepository
    private lateinit var vouchers: RoomVoucherRepository

    @BeforeTest
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>().setDriver(BundledSQLiteDriver()).build()
        val runner = DatabaseTransactionRunner(db)
        ledger = RoomLedgerRepository(db, runner)
        payments = RoomPaymentRepository(db, runner)
        vouchers = RoomVoucherRepository(db, runner, ledger)
        val firms = RoomFirmRepository(db, runner)
        firms.saveFirm(testFirm())
        firms.saveSettings(testSettings())
        firms.saveFinancialYear(testFinancialYear())
        RoomPartyRepository(db, runner).saveParty(testParty(addresses = emptyList()))
    }

    @AfterTest
    fun tearDown() = db.close()

    private fun input(type: VoucherType, id: String, amount: Long, account: String) = MoneyVoucherInput(
        type = type, id = id, firmId = "firm-1", financialYearId = "fy-1", stateCode = "27",
        date = LocalDate(2026, 5, 20), amount = Money.of(amount), accountId = account,
    )

    @Test
    fun paymentExpenseContraAndReconciliationThroughRoom(): Unit = runBlocking {
        val money = MoneyVouchers(vouchers, payments, ledger)
        val cash = ledger.ensureSystemAccounts("firm-1", CREATED_AT).cash
        val bank = Account("bank", "firm-1", "HDFC", AccountType.BANK, openingBalance = Money.of(50_000), createdAt = CREATED_AT, updatedAt = CREATED_AT)
        val rent = Account("rent", "firm-1", "Rent", AccountType.EXPENSE, createdAt = CREATED_AT, updatedAt = CREATED_AT)
        ledger.saveAccount(bank)
        ledger.saveAccount(rent)
        val line = testLine(id = "l1", rate = Money.of(10_000)).copy(taxable = Money.of(10_000), tax = Money.ZERO, total = Money.of(10_000))
        vouchers.saveDraft(
            testVoucher(id = "s1", lines = listOf(line), charges = emptyList())
                .copy(subtotal = Money.of(10_000), taxable = Money.of(10_000), tax = Money.ZERO, total = Money.of(10_000)),
        )
        vouchers.post("s1", POSTED_AT)

        val alloc = MoneyVouchers.fifo(payments.outstandingInvoices("firm-1", "party-1", VoucherType.SALE), Money.of(4_000))
        money.record(
            input(VoucherType.PAYMENT_IN, "r1", 4_000, bank.id).copy(
                partyId = "party-1", method = PaymentMethod.UPI, instrumentNumber = "UTR9", allocations = alloc,
            ),
            POSTED_AT,
        )
        money.record(input(VoucherType.EXPENSE, "e1", 1_180, cash.id).copy(ledgerAccountId = rent.id, inputTax = Money.of(180)), POSTED_AT)
        money.record(input(VoucherType.CONTRA, "c1", 2_000, bank.id).copy(ledgerAccountId = cash.id), POSTED_AT)

        assertEquals(Money.of(6_000), payments.invoiceOutstanding("s1"))
        val balances = ledger.observeAccountBalances("firm-1").first()
        assertEquals(Money.of(50_000 + 4_000 - 2_000), balances["bank"])
        assertEquals(Money.of(2_000 - 1_180), balances[cash.id])
        assertEquals(Money.of(1_000), balances["rent"])

        // Party: opening 12,345 debit + sale 10,000 - receipt 4,000.
        val movements = ledger.observePartyMovements("firm-1").first()
        val ageing = PartyAgeing.of(Money.of(12_345), movements.filter { it.partyId == "party-1" }, LocalDate(2026, 5, 31))
        assertEquals(ledger.partyBalance("firm-1", "party-1", LocalDate(2026, 5, 31)).net, ageing.total)
        assertEquals(Money.of(18_345), ageing.total)

        val txns = ledger.observeAccountTransactions("bank").first()
        // Same date and millisecond: order between them follows random ULID ids.
        assertEquals(setOf(VoucherType.PAYMENT_IN, VoucherType.CONTRA), txns.map { it.voucherType }.toSet())
        ledger.setCleared(txns.first().entry.id, LocalDate(2026, 5, 22))
        assertEquals(LocalDate(2026, 5, 22), ledger.observeAccountTransactions("bank").first().first().entry.clearedOn)
        ledger.setCleared(txns.first().entry.id, null)
        assertNull(ledger.observeAccountTransactions("bank").first().first().entry.clearedOn)
        assertEquals(balances, ledger.observeAccountBalances("firm-1").first())

        // Clearing is logged with the document it belongs to; repeating it is not.
        ledger.setCleared(txns.first().entry.id, null)
        assertFailsWith<IllegalArgumentException> { ledger.setCleared("unknown", null) }
        val log = db.auditDao().observeForEntity("firm-1", "bank_entry", txns.first().entry.id).first()
        assertEquals(setOf("bank_entry.cleared", "bank_entry.uncleared"), log.map { it.action }.toSet())
        assertEquals(2, log.size)
        assertEquals(setOf<String?>(txns.first().entry.voucherId), log.map { it.voucherId }.toSet())
    }

    @Test
    fun accountChangesAreLoggedOnce(): Unit = runBlocking {
        val cash = ledger.ensureSystemAccounts("firm-1", CREATED_AT).cash
        val rent = Account("rent", "firm-1", "Rent", AccountType.EXPENSE, createdAt = CREATED_AT, updatedAt = CREATED_AT)
        ledger.saveAccount(rent)
        ledger.saveAccount(rent.copy(updatedAt = POSTED_AT)) // nothing changed
        ledger.saveAccount(rent.copy(name = "Shop rent"))
        val log = db.auditDao().observeForEntity("firm-1", "account", "rent").first()
        assertEquals(listOf("account.created", "account.updated"), log.map { it.action }.sorted())
        assertTrue(log.all { it.detailsJson == null })
        assertTrue(db.auditDao().observeForEntity("firm-1", "account", cash.id).first().isEmpty(), "built-in accounts are not a user's change")
    }

    @Test
    fun settlementDiscountSettlesInvoicesAndPostsToDiscountAllowed(): Unit = runBlocking {
        val money = MoneyVouchers(vouchers, payments, ledger)
        val cash = ledger.ensureSystemAccounts("firm-1", CREATED_AT).cash
        listOf("s1" to 10_000L, "s2" to 5_000L).forEach { (id, amt) ->
            val line = testLine(id = "$id-l", rate = Money.of(amt)).copy(taxable = Money.of(amt), tax = Money.ZERO, total = Money.of(amt))
            vouchers.saveDraft(testVoucher(id = id, lines = listOf(line), charges = emptyList()).copy(subtotal = Money.of(amt), taxable = Money.of(amt), tax = Money.ZERO, total = Money.of(amt)))
            vouchers.post(id, POSTED_AT)
        }
        val discount = MoneyVouchers.discountAccount(ledger, "firm-1", VoucherType.PAYMENT_IN, { "disc" }, CREATED_AT)
        assertEquals(AccountType.EXPENSE, discount.type)
        assertEquals(discount, MoneyVouchers.discountAccount(ledger, "firm-1", VoucherType.PAYMENT_IN, { "other" }, CREATED_AT), "reused")

        // 9,000 received + 1,000 discount settles s1 in full.
        val v = money.record(
            input(VoucherType.PAYMENT_IN, "r1", 9_000, cash.id).copy(
                partyId = "party-1", allocations = listOf(AllocationRequest("s1", Money.of(10_000))), discount = Money.of(1_000), discountAccountId = discount.id,
            ),
            POSTED_AT,
        )
        assertEquals(Money.of(10_000), v.total)
        assertEquals(Money.ZERO, payments.invoiceOutstanding("s1"))
        // Write off s2 entirely with a discount and no money.
        money.record(
            input(VoucherType.PAYMENT_IN, "r2", 0, cash.id).copy(
                partyId = "party-1", allocations = listOf(AllocationRequest("s2", Money.of(5_000))), discount = Money.of(5_000), discountAccountId = discount.id,
            ),
            POSTED_AT,
        )
        assertEquals(Money.ZERO, payments.invoiceOutstanding("s2"))
        val balances = ledger.observeAccountBalances("firm-1").first()
        assertEquals(Money.of(9_000), balances[cash.id])
        assertEquals(Money.of(6_000), balances[discount.id])
        assertEquals(Money.of(12_345), ledger.partyBalance("firm-1", "party-1", LocalDate(2026, 5, 31)).net, "only the opening balance is left")

        // A negative discount is only for an exchange difference.
        assertFailsWith<IllegalArgumentException> {
            money.record(input(VoucherType.PAYMENT_IN, "r4", 100, cash.id).copy(partyId = "party-1", discount = Money.of(-50), discountAccountId = discount.id), POSTED_AT)
        }
        // A discount must settle invoices; it is never an advance.
        assertFailsWith<IllegalArgumentException> {
            money.record(input(VoucherType.PAYMENT_IN, "r3", 100, cash.id).copy(partyId = "party-1", discount = Money.of(50), discountAccountId = discount.id), POSTED_AT)
        }
    }

    @Test
    fun exchangeDifferenceSettlesForeignInvoicesAsGainOrLoss(): Unit = runBlocking {
        val money = MoneyVouchers(vouchers, payments, ledger)
        val cash = ledger.ensureSystemAccounts("firm-1", CREATED_AT).cash
        suspend fun sale(id: String, amt: Long, usd: Boolean) {
            val line = testLine(id = "$id-l", rate = Money.of(amt)).copy(taxable = Money.of(amt), tax = Money.ZERO, total = Money.of(amt))
            val v = testVoucher(id = id, lines = listOf(line), charges = emptyList()).copy(subtotal = Money.of(amt), taxable = Money.of(amt), tax = Money.ZERO, total = Money.of(amt))
            vouchers.saveDraft(
                if (!usd) v else v.copy(
                    placeOfSupplyStateCode = "96",
                    export = app.openbill.core.domain.model.ExportDetails(
                        app.openbill.core.domain.model.ExportType.EXPORT_UNDER_LUT, currency = "USD",
                        exchangeRate = app.openbill.core.model.Quantity.parse("83"),
                    ),
                ),
            )
            vouchers.post(id, POSTED_AT)
        }
        sale("usd1", 10_000, usd = true)
        sale("usd2", 10_000, usd = true)
        sale("inr", 10_000, usd = false)
        // Cashier-safe: the account is a system account, created on first use and reused.
        val fx = MoneyVouchers.exchangeAccount(ledger, "firm-1", { "fx" }, CREATED_AT)
        assertEquals(AccountType.INCOME, fx.type)
        assertEquals(fx, MoneyVouchers.exchangeAccount(ledger, "firm-1", { "other" }, CREATED_AT))
        suspend fun pay(id: String, amount: Long, invoice: String) = money.record(
            input(VoucherType.PAYMENT_IN, id, amount, cash.id).copy(partyId = "party-1", exchangeInvoiceId = invoice, discountAccountId = fx.id),
            POSTED_AT,
        )

        // Received ₹9,700 for ₹10,000: a ₹300 loss, debited to the exchange account; invoice settled.
        val loss = pay("r1", 9_700, "usd1")
        assertEquals(Money.of(10_000), loss.total)
        assertEquals(Money.ZERO, payments.invoiceOutstanding("usd1"))
        assertEquals(false, MoneyVouchers.isExchangeGain(VoucherType.PAYMENT_IN, loss.discount))
        // Received ₹10,400 for ₹10,000: a ₹400 gain, credited.
        val gain = pay("r2", 10_400, "usd2")
        assertEquals(true, MoneyVouchers.isExchangeGain(VoucherType.PAYMENT_IN, gain.discount))
        assertEquals(Money.ZERO, payments.invoiceOutstanding("usd2"))
        val entries = ledger.journalEntriesForVoucher("r2").associate { it.accountId to (it.debit to it.credit) }
        assertEquals(Money.of(10_400) to Money.ZERO, entries[cash.id])
        assertEquals(Money.ZERO to Money.of(400), entries[fx.id])

        val balances = ledger.observeAccountBalances("firm-1").first()
        assertEquals(Money.of(9_700 + 10_400), balances[cash.id])
        // Income account balance is credit-positive or debit-positive per the ledger; either way net 100 gain.
        assertEquals(Money.of(100), balances[fx.id]?.let { if (it < Money.ZERO) -it else it })
        assertEquals(Money.of(12_345 + 10_000), ledger.partyBalance("firm-1", "party-1", LocalDate(2026, 5, 31)).net, "only the opening and the rupee invoice remain")

        // Rupee invoices, no difference and differences above 10% are refused.
        assertFailsWith<IllegalArgumentException> { pay("r3", 9_900, "inr") }
        sale("usd3", 10_000, usd = true)
        assertFailsWith<IllegalArgumentException> { pay("r4", 10_000, "usd3") }
        assertFailsWith<IllegalArgumentException> { pay("r5", 8_999, "usd3") }
        assertFailsWith<IllegalArgumentException> { pay("r6", 11_001, "usd3") }
        pay("r7", 9_000, "usd3")
        assertEquals(Money.ZERO, payments.invoiceOutstanding("usd3"), "exactly 10% is allowed")
        // Cancelling a settlement reverses the exchange posting and reopens the invoice.
        vouchers.cancel("r7", "wrong", POSTED_AT)
        assertEquals(Money.of(10_000), payments.invoiceOutstanding("usd3"))
    }
}
