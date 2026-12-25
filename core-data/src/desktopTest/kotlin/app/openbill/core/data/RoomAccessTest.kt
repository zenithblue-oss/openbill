package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.domain.model.Access
import app.openbill.core.domain.model.Account
import app.openbill.core.domain.model.AccountType
import app.openbill.core.domain.model.AppUser
import app.openbill.core.domain.model.ExportDetails
import app.openbill.core.domain.model.ExportType
import app.openbill.core.domain.model.OpeningBalanceType
import app.openbill.core.domain.model.PaymentMethod
import app.openbill.core.domain.model.PermissionDeniedException
import app.openbill.core.domain.model.Role
import app.openbill.core.domain.model.VoucherCharge
import app.openbill.core.domain.model.VoucherLine
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.report.ReportKind
import app.openbill.core.domain.report.ReportPeriod
import app.openbill.core.domain.report.Reports
import app.openbill.core.domain.report.loadReportData
import app.openbill.core.domain.repository.Repositories
import app.openbill.core.domain.usecase.MoneyVoucherInput
import app.openbill.core.domain.usecase.MoneyVouchers
import app.openbill.core.domain.usecase.PosCheckout
import app.openbill.core.domain.usecase.PosTender
import app.openbill.core.domain.usecase.PostVoucher
import app.openbill.core.model.Money
import app.openbill.core.model.Quantity
import app.openbill.core.model.Rate
import app.openbill.core.tax.TaxMode
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** Roles are enforced in the repositories (not only by hidden buttons) and every write names its user. */
class RoomAccessTest {
    private lateinit var db: OpenBillDatabase
    private lateinit var repos: Repositories
    private val cashier = AppUser("u-cash", "Ravi", Role.CASHIER, pinHash = "1:00:00", createdAt = CREATED_AT)
    private val accountant = AppUser("u-ca", "Meera CA", Role.ACCOUNTANT, pinHash = "1:00:00", createdAt = CREATED_AT)

    @BeforeTest
    fun setUp() = runBlocking {
        Access.current = null
        db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>().setDriver(BundledSQLiteDriver()).build()
        repos = db.roomRepositories()
        repos.firms.saveFirm(testFirm())
        repos.firms.saveSettings(testSettings(negativeStockAllowed = true))
        repos.firms.saveFinancialYear(testFinancialYear())
        repos.parties.saveParty(testParty(addresses = emptyList()))
        repos.catalog.saveCategory(testCategory())
        repos.catalog.saveUnit(testUnit())
        repos.catalog.saveItem(testItem())
        repos.users.saveUser(cashier)
        repos.users.saveUser(accountant)
    }

    @AfterTest
    fun tearDown() {
        Access.current = null
        db.close()
    }

    private fun service(id: String) = testVoucher(id = id, lines = listOf(testLine(id = "$id-l")), charges = emptyList())

    @Test
    fun cashierBillsButCannotCancelChangePricesOrSettings(): Unit = runBlocking {
        Access.current = cashier
        repos.vouchers.saveDraft(service("v-1"))
        repos.vouchers.post("v-1", POSTED_AT)
        assertFailsWith<PermissionDeniedException> { repos.vouchers.cancel("v-1", "typo", CANCELLED_AT) }

        val itemLine = testLine(id = "v-2-l", itemId = "item-1")
        repos.vouchers.saveDraft(testVoucher(id = "v-2", lines = listOf(itemLine), charges = emptyList()))
        repos.vouchers.saveDraft(testVoucher(id = "v-3", lines = listOf(itemLine.copy(id = "v-3-l", rate = Money.of(9_500))), charges = emptyList()))
        assertFailsWith<PermissionDeniedException>("a rate other than the item's prices") {
            repos.vouchers.saveDraft(testVoucher(id = "v-4", lines = listOf(itemLine.copy(id = "v-4-l", rate = Money.of(9_000))), charges = emptyList()))
        }
        assertFailsWith<PermissionDeniedException>("a line discount is a price change too") {
            repos.vouchers.saveDraft(testVoucher(id = "v-5", lines = listOf(itemLine.copy(id = "v-5-l", discount = Money.of(100))), charges = emptyList()))
        }
        assertFailsWith<PermissionDeniedException> { repos.catalog.saveItem(testItem().copy(salePrice = Money.of(1))) }
        assertFailsWith<PermissionDeniedException> { repos.firms.saveSettings(testSettings(negativeStockAllowed = false)) }
        assertFailsWith<PermissionDeniedException> { repos.parties.archiveParty("party-1", ARCHIVED_AT) }
        assertFailsWith<PermissionDeniedException> { repos.parties.restoreParty("party-1", ARCHIVED_AT) }
        assertFailsWith<PermissionDeniedException> { repos.catalog.restoreItem("item-1", ARCHIVED_AT) }
        assertFailsWith<PermissionDeniedException> { repos.catalog.saveUnit(testUnit().copy(name = "Tray")) }
        assertFailsWith<PermissionDeniedException> { repos.users.saveUser(cashier.copy(role = Role.MANAGER)) }
        assertFailsWith<PermissionDeniedException> { repos.firms.eraseFirm("firm-1") }
        repos.parties.saveParty(testParty(id = "party-2", addresses = emptyList()).copy(creditLimit = null, openingBalance = Money.ZERO))
        assertFailsWith<PermissionDeniedException>("a new party with a credit limit") { repos.parties.saveParty(testParty(id = "party-3", addresses = emptyList()).copy(openingBalance = Money.ZERO)) }

        Access.current = null
        repos.vouchers.saveDraft(testVoucher(id = "v-6", lines = listOf(itemLine.copy(id = "v-6-l", rate = Money.of(1))), charges = emptyList()))
        repos.vouchers.cancel("v-1", "typo", CANCELLED_AT)
    }

    @Test
    fun cashierKeepsTheItemsTermsUnlessTheOrderHasOthers(): Unit = runBlocking {
        val line = testLine(id = "l", itemId = "item-1")
        val special = mapOf(
            "free quantity" to line.copy(freeQuantity = Quantity.of(1)),
            "tax-inclusive rate" to line.copy(taxMode = TaxMode.INCLUSIVE),
            "GST rate" to line.copy(taxRate = Rate.ofPercent(5)),
        )
        fun voucher(id: String, line: VoucherLine, type: VoucherType = VoucherType.SALE, order: String? = null) =
            testVoucher(id = id, type = type, lines = listOf(line.copy(id = "$id-l")), charges = emptyList()).copy(referenceVoucherId = order)
        special.forEach { (what, changed) -> repos.vouchers.saveDraft(voucher("so $what", changed, VoucherType.SALES_ORDER)) }

        Access.current = cashier
        special.forEach { (what, changed) ->
            assertFailsWith<PermissionDeniedException>(what) { repos.vouchers.saveDraft(voucher("v $what", changed)) }
            repos.vouchers.saveDraft(voucher("v $what", changed, order = "so $what"))
        }
        val untaxed = voucher("v-lut", line.copy(taxRate = Rate.ofPercent(0)))
        assertFailsWith<PermissionDeniedException> { repos.vouchers.saveDraft(untaxed) }
        repos.vouchers.saveDraft(untaxed.copy(export = ExportDetails(ExportType.EXPORT_UNDER_LUT)))

        repos.vouchers.saveDraft(testPaymentVoucher("r-1"))
        assertFailsWith<PermissionDeniedException>("a settlement discount") {
            repos.vouchers.saveDraft(testPaymentVoucher("r-2").copy(discount = Money.of(500)))
        }
    }

    @Test
    fun openingBalanceNeedsMasterRightsAndOpenBooksAndIsAudited(): Unit = runBlocking {
        val party = repos.parties.findParty("party-1")!!
        Access.current = cashier
        repos.parties.saveParty(party.copy(phone = "9000000000"))
        assertFailsWith<PermissionDeniedException> { repos.parties.saveParty(party.copy(openingBalance = Money.ZERO)) }
        assertFailsWith<PermissionDeniedException>("the other side") { repos.parties.saveParty(party.copy(openingBalanceType = OpeningBalanceType.CREDIT)) }

        Access.current = null
        repos.parties.saveParty(party.copy(openingBalance = Money.of(500), openingBalanceType = OpeningBalanceType.CREDIT))
        assertTrue(repos.audit.observeRecent("firm-1", 100).first().any { it.action == "party.updated" && it.detailsJson == """{"openingBalance":-500,"oldOpeningBalance":12345}""" })
        repos.firms.saveSettings(testSettings(negativeStockAllowed = true).copy(lockDate = LocalDate(2026, 4, 30)))
        assertFailsWith<IllegalArgumentException> { repos.parties.saveParty(party) }
        // A party added after the lock still brings its opening balance, given the rights.
        val added = testParty(id = "party-new", addresses = emptyList()).copy(creditLimit = null)
        Access.current = cashier
        assertFailsWith<PermissionDeniedException> { repos.parties.saveParty(added) }
        Access.current = null
        repos.parties.saveParty(added)
        assertEquals(added.openingBalance, repos.parties.findParty("party-new")?.openingBalance)
    }

    @Test
    fun cashierBillsPartOfAnOrderWithTheFreeQuantityItStillAllows(): Unit = runBlocking {
        fun bill(id: String, quantity: Long, free: Long, type: VoucherType = VoucherType.SALE) = testVoucher(
            id = id,
            type = type,
            lines = listOf(
                testLine(id = "$id-l", itemId = "item-1", quantity = Quantity.of(quantity))
                    .copy(freeQuantity = Quantity.of(free), sourceLineId = "so-l".takeIf { type == VoucherType.SALE }),
            ),
            charges = emptyList(),
        ).copy(referenceVoucherId = "so".takeIf { type == VoucherType.SALE })
        repos.vouchers.saveDraft(bill("so", 10, 3, VoucherType.SALES_ORDER))
        repos.vouchers.post("so", POSTED_AT)

        Access.current = cashier
        repos.vouchers.saveDraft(bill("part-1", 4, 2))
        repos.vouchers.saveDraft(bill("part-1", 3, 2)) // changing the draft does not count its own free units twice
        assertFailsWith<PermissionDeniedException>("only 1 of 3 is left") { repos.vouchers.saveDraft(bill("part-2", 4, 2)) }
        repos.vouchers.saveDraft(bill("part-2", 4, 1))
        assertFailsWith<PermissionDeniedException>("nothing is left") { repos.vouchers.saveDraft(bill("part-3", 2, 1)) }
        repos.vouchers.saveDraft(bill("part-3", 2, 0))
    }

    @Test
    fun cashierReturnsAtTheInvoicesOwnPriceAndDiscountOnly(): Unit = runBlocking {
        repos.catalog.saveItem(testItem(id = "item-s", name = "Fitting", sku = "F-1", trackInventory = false))
        // Off-list price and a discount, as an owner billed it.
        val billed = testLine(id = "inv-l", itemId = "item-s", quantity = Quantity.of(2)).copy(rate = Money.of(9_000), discount = Money.of(1_000))
        repos.vouchers.saveDraft(testVoucher(id = "inv", lines = listOf(billed), charges = emptyList()))
        repos.vouchers.post("inv", POSTED_AT)
        fun note(id: String, change: (VoucherLine) -> VoucherLine = { it }) = testVoucher(
            id = id, type = VoucherType.CREDIT_NOTE, charges = emptyList(),
            lines = listOf(change(billed.copy(id = "$id-l", quantity = Quantity.of(1), discount = Money.of(500), sourceLineId = "inv-l"))),
        ).copy(referenceVoucherId = "inv")

        Access.current = cashier
        assertFailsWith<PermissionDeniedException>("another price") { repos.vouchers.saveDraft(note("r-1") { it.copy(rate = Money.of(9_100)) }) }
        assertFailsWith<PermissionDeniedException>("another discount") { repos.vouchers.saveDraft(note("r-1") { it.copy(discount = Money.ZERO) }) }
        assertFailsWith<PermissionDeniedException>("the list price is another price here") {
            repos.vouchers.saveDraft(note("r-1") { it.copy(rate = Money.of(10_000), discount = Money.ZERO) })
        }
        assertFailsWith<PermissionDeniedException>("another tax mode") { repos.vouchers.saveDraft(note("r-1") { it.copy(taxMode = TaxMode.INCLUSIVE) }) }
        assertFailsWith<PermissionDeniedException>("no invoice line") { repos.vouchers.saveDraft(note("r-1") { it.copy(sourceLineId = null) }) }
        assertFailsWith<PermissionDeniedException>("a sale keeps to the list") { repos.vouchers.saveDraft(note("s-1").copy(type = VoucherType.SALE)) }
        repos.vouchers.saveDraft(note("r-1"))
        repos.vouchers.post("r-1", POSTED_AT)
    }

    @Test
    fun cashierReturnsOnlyWhatTheInvoiceBilled(): Unit = runBlocking {
        val manager = AppUser("u-m", "Asha", Role.MANAGER, pinHash = "1:00:00", createdAt = CREATED_AT)
        repos.users.saveUser(manager)
        // A custom line, 2 x 100.00, and freight of 5.00, both at 18 %.
        repos.vouchers.saveDraft(testVoucher(id = "inv", lines = listOf(testLine(id = "inv-l")), charges = listOf(testCharge("inv-c"))))
        repos.vouchers.post("inv", POSTED_AT)
        fun part(id: String) = testLine(id = "$id-l", quantity = Quantity.of(1)).copy(sourceLineId = "inv-l")
        fun freight(id: String, paise: Long) =
            testCharge("$id-c").copy(amount = Money.of(paise), taxAmount = Money.of(paise * 18 / 100), total = Money.of(paise * 118 / 100))
        fun note(id: String, lines: List<VoucherLine> = listOf(part(id)), charges: List<VoucherCharge> = emptyList()) =
            testVoucher(id = id, type = VoucherType.CREDIT_NOTE, lines = lines, charges = charges).copy(
                referenceVoucherId = "inv", subtotal = Money.of(1_000), taxable = Money.of(1_000), tax = Money.of(180), total = Money.of(1_180),
            )
        fun withCustomLine(id: String) = note(id, listOf(part(id), testLine(id = "$id-x", lineNumber = 2).copy(description = "Goodwill")))
        repos.vouchers.saveDraft(withCustomLine("m-1"))

        Access.current = cashier
        mapOf(
            "a custom line" to withCustomLine("x"),
            "a changed price of a custom line" to note("x", listOf(part("x").copy(rate = Money.of(10_100)))),
            "more freight than billed" to note("x", charges = listOf(freight("x", 600))),
            "freight at another GST rate" to note("x", charges = listOf(freight("x", 100).copy(taxRate = Rate.ofPercent(28)))),
            "no invoice" to note("x").copy(referenceVoucherId = null),
            "another customer" to note("x").copy(partyId = "party-2"),
            "reverse charge changed" to note("x").copy(reverseCharge = true),
        ).forEach { (what, voucher) -> assertFailsWith<PermissionDeniedException>(what) { repos.vouchers.saveDraft(voucher) } }
        val refusal = assertFailsWith<PermissionDeniedException>("a manager's draft") { repos.vouchers.post("m-1", POSTED_AT) }
        assertTrue("A manager or the owner must" in refusal.message.orEmpty(), refusal.message)

        repos.vouchers.saveDraft(note("r-1", charges = listOf(freight("r-1", 300))))
        repos.vouchers.post("r-1", POSTED_AT)
        assertFailsWith<PermissionDeniedException>("more freight than is left") {
            repos.vouchers.saveDraft(note("r-2", emptyList(), listOf(freight("r-2", 300))))
        }
        repos.vouchers.saveDraft(note("r-2", emptyList(), listOf(freight("r-2", 200))))
        PostVoucher(repos.vouchers)("r-2", POSTED_AT)

        Access.current = manager
        repos.vouchers.post("m-1", POSTED_AT)
    }

    @Test
    fun cashierTakesPaymentsInButRecordsNoPaymentOutOrExpense(): Unit = runBlocking {
        val manager = AppUser("u-m", "Asha", Role.MANAGER, pinHash = "1:00:00", createdAt = CREATED_AT)
        repos.users.saveUser(manager)
        val ledger = repos.ledger as RoomLedgerRepository
        val cash = ledger.ensureSystemAccounts("firm-1", CREATED_AT).cash
        val rent = Account("rent", "firm-1", "Rent", AccountType.EXPENSE, createdAt = CREATED_AT, updatedAt = CREATED_AT)
        ledger.saveAccount(rent)
        val money = MoneyVouchers(repos.vouchers, repos.payments, repos.ledger)
        fun input(type: VoucherType, id: String) = MoneyVoucherInput(
            type = type, id = id, firmId = "firm-1", financialYearId = "fy-1", stateCode = "27", date = LocalDate(2026, 5, 20), amount = Money.of(100),
            accountId = cash.id, partyId = "party-1".takeIf { type != VoucherType.EXPENSE }, ledgerAccountId = rent.id.takeIf { type == VoucherType.EXPENSE },
        )
        val out = listOf(VoucherType.PAYMENT_OUT, VoucherType.EXPENSE)
        repos.vouchers.saveDraft(testPaymentVoucher("m-draft", type = VoucherType.PAYMENT_OUT))

        Access.current = cashier
        for (type in out) {
            val refused = assertFailsWith<PermissionDeniedException>("$type") { money.record(input(type, "c-$type"), POSTED_AT) }
            assertTrue("A manager or the owner must" in refused.message.orEmpty(), refused.message)
            assertEquals(null, repos.vouchers.findVoucher("c-$type"))
        }
        assertFailsWith<PermissionDeniedException>("a manager's draft") { repos.vouchers.post("m-draft", POSTED_AT) }

        money.record(input(VoucherType.PAYMENT_IN, "c-in"), POSTED_AT)
        // A counter bill of 238.00, paid with 300.00 in cash.
        repos.vouchers.saveDraft(service("pos"))
        val tenders = listOf(PosTender(PaymentMethod.CASH, cash.id, Money.of(30_000)))
        val settlement = PosCheckout.settle(Money.of(23_800), tenders, creditAllowed = false)
        PosCheckout.postAndSettle(repos, PostVoucher(repos.vouchers), "pos", "27", tenders, settlement, { "pos-pay" }, POSTED_AT)
        assertEquals(Money.of(23_900), repos.ledger.observeAccountBalances("firm-1").first()[cash.id])

        Access.current = manager
        for (type in out) money.record(input(type, "m-$type"), POSTED_AT)
        assertEquals(Money.of(23_700), repos.ledger.observeAccountBalances("firm-1").first()[cash.id])
    }

    @Test
    fun cashierGetsSystemDiscountAccountButCannotSaveAccounts(): Unit = runBlocking {
        Access.current = cashier
        val type = app.openbill.core.domain.model.VoucherType.PAYMENT_IN
        val made = app.openbill.core.domain.usecase.MoneyVouchers.discountAccount(repos.ledger, "firm-1", type, { "acc-d" }, CREATED_AT)
        assertEquals("Discount allowed", made.name)
        assertEquals(made.id, app.openbill.core.domain.usecase.MoneyVouchers.discountAccount(repos.ledger, "firm-1", type, { "acc-x" }, CREATED_AT).id, "found, not made twice")
        assertFailsWith<PermissionDeniedException> { repos.ledger.saveAccount(made.copy(name = "Renamed")) }
        assertFailsWith<IllegalArgumentException>("never overwrites") { repos.ledger.createSystemAccount(made.copy(name = "Renamed")) }
    }

    @Test
    fun cashierBillsForeignCurrencyAtConvertedListPrice(): Unit = runBlocking {
        val export = app.openbill.core.domain.model.ExportDetails(
            app.openbill.core.domain.model.ExportType.EXPORT_UNDER_LUT,
            currency = "USD",
            exchangeRate = app.openbill.core.model.Quantity.parse("83.25"),
        )
        // ₹100.00 at ₹83.25 = $1.20 (₹99.90 back in rupees); wholesale ₹95.00 = $1.14.
        fun fx(id: String, usd: Long, rate: String = "83.25", ref: String? = null, type: app.openbill.core.domain.model.VoucherType = app.openbill.core.domain.model.VoucherType.SALE) = testVoucher(
            id = id,
            type = type,
            lines = listOf(testLine(id = "$id-l", itemId = "item-1").copy(rate = Money.of(usd * 8325 / 100), foreignRate = Money.of(usd))),
            charges = emptyList(),
        ).copy(export = export.copy(exchangeRate = app.openbill.core.model.Quantity.parse(rate)), referenceVoucherId = ref)
        // A manager or owner sets the rate on a draft and on an order.
        repos.vouchers.saveDraft(fx("v-usd", 120))
        repos.vouchers.saveDraft(fx("so-usd", 120, type = app.openbill.core.domain.model.VoucherType.SALES_ORDER))

        Access.current = cashier
        repos.vouchers.saveDraft(fx("v-usd", 114))
        assertFailsWith<PermissionDeniedException>("a different dollar rate is a price change") { repos.vouchers.saveDraft(fx("v-usd", 121)) }
        assertFailsWith<PermissionDeniedException>("the exchange rate is a price too") { repos.vouchers.saveDraft(fx("v-usd", 111, rate = "90")) }
        assertFailsWith<PermissionDeniedException>("a cashier sets no rate of their own") { repos.vouchers.saveDraft(fx("v-new", 120)) }
        repos.vouchers.saveDraft(fx("v-from-order", 120, ref = "so-usd"))
        assertFailsWith<PermissionDeniedException>("not another rate than the order's") { repos.vouchers.saveDraft(fx("v-from-order-2", 119, rate = "84", ref = "so-usd")) }
    }

    @Test
    fun managerChangesSettingsOnlyWhenAllowedAndNeverOwnerControls(): Unit = runBlocking {
        val manager = AppUser("u-m", "Asha", Role.MANAGER, pinHash = "1:00:00", createdAt = CREATED_AT)
        repos.users.saveUser(manager)
        try {
            Access.current = manager
            assertFailsWith<PermissionDeniedException> { repos.firms.saveSettings(testSettings(negativeStockAllowed = false)) }
            Access.current = null
            Access.setManagersChangeSettings(true)
            Access.current = manager
            repos.firms.saveSettings(testSettings(negativeStockAllowed = false))
            repos.firms.saveFirm(repos.firms.findFirm("firm-1")!!.copy(name = "Renamed by manager"))
            assertFailsWith<PermissionDeniedException>("adding a business") { repos.firms.saveFirm(testFirm().copy(id = "firm-2")) }
            assertFailsWith<PermissionDeniedException>("erasing a business") { repos.firms.eraseFirm("firm-1") }
            assertFailsWith<PermissionDeniedException>("archiving a business") { repos.firms.archiveFirm("firm-1", ARCHIVED_AT) }
            assertFailsWith<PermissionDeniedException>("users") { repos.users.saveUser(cashier.copy(role = Role.MANAGER)) }
            Access.current = cashier
            assertFailsWith<PermissionDeniedException>("cashiers never") { repos.firms.saveSettings(testSettings(negativeStockAllowed = true)) }
        } finally {
            Access.current = null
            Access.setManagersChangeSettings(false)
        }
    }

    @Test
    fun managersSwitchIsStoredPerBusinessAndOnlyTheOwnerFlipsIt(): Unit = runBlocking {
        val manager = AppUser("u-m", "Asha", Role.MANAGER, pinHash = "1:00:00", createdAt = CREATED_AT)
        repos.users.saveUser(manager)
        try {
            Access.current = null
            repos.firms.saveSettings(testSettings(negativeStockAllowed = true).copy(managersChangeSettings = true))
            assertTrue(repos.firms.findSettings("firm-1")!!.managersChangeSettings, "kept in the database, so backups carry it")
            assertTrue(repos.audit.observeRecent("firm-1", 100).first().any { it.action == "settings.managers_change_settings" })

            // A restored backup with the switch on: the app loads it, the manager edits settings only.
            Access.loadManagersChangeSettings(repos.firms.findSettings("firm-1")!!.managersChangeSettings)
            Access.current = manager
            repos.firms.saveSettings(repos.firms.findSettings("firm-1")!!.copy(negativeStockAllowed = false))
            assertFailsWith<PermissionDeniedException>("the switch itself") {
                repos.firms.saveSettings(repos.firms.findSettings("firm-1")!!.copy(managersChangeSettings = false))
            }
            assertTrue(repos.firms.findSettings("firm-1")!!.managersChangeSettings)
            assertFailsWith<PermissionDeniedException>("erasing a business") { repos.firms.eraseFirm("firm-1") }
            assertFailsWith<PermissionDeniedException>("users") { repos.users.saveUser(cashier.copy(role = Role.MANAGER)) }
            assertTrue(!Access.can(app.openbill.core.domain.model.Permission.BACKUP_RESTORE))
            assertTrue(!Access.can(app.openbill.core.domain.model.Permission.MANAGE_USERS))
            assertTrue(!Access.can(app.openbill.core.domain.model.Permission.OWNER_CONTROLS))
        } finally {
            Access.current = null
            Access.loadManagersChangeSettings(false)
        }
    }

    @Test
    fun bulkItemEditIsAllOrNothingLoggedPerItemAndNotForCashiers(): Unit = runBlocking {
        repos.catalog.saveItem(testItem(id = "item-2", name = "Bolt", sku = "B-1"))
        val edit = app.openbill.core.domain.usecase.BulkItemEdit(categoryId = app.openbill.core.domain.usecase.BulkItemEdit.NO_CATEGORY, salePrice = app.openbill.core.domain.usecase.PriceChange.parse("+10%"))
        val changed = repos.catalog.observeItems("firm-1").first().mapNotNull { edit.apply(it, ARCHIVED_AT) }
        assertEquals(2, changed.size)
        Access.current = cashier
        assertFailsWith<PermissionDeniedException> { repos.catalog.saveItems(changed) }
        Access.current = null
        // A barcode clash on the second item rolls back the first too.
        repos.catalog.saveItem(testItem(id = "item-3", name = "Nut", sku = "N-1").copy(barcode = "X1"))
        assertTrue(runCatching { repos.catalog.saveItems(listOf(changed[0], changed[1].copy(barcode = "X1"))) }.isFailure)
        assertEquals(testItem().salePrice, repos.catalog.findItem(changed[0].id)!!.salePrice)
        repos.catalog.saveItems(changed)
        assertEquals(changed.map { it.salePrice }, changed.map { repos.catalog.findItem(it.id)!!.salePrice })
        assertEquals(2, repos.audit.observeRecent("firm-1", 100).first().count { it.action == "item.bulk_updated" })
        assertEquals(listOf("item-3"), repos.catalog.observeItemPage("firm-1", null, "", 10, categoryId = "category-1").first().map { it.id }, "the others left the category")
    }

    @Test
    fun partyRatesAndCreditTermsAreForManagersAndTheLimitCanBlockASale(): Unit = runBlocking {
        val p = app.openbill.core.domain.model.PartyItemPrice("party-1", "item-1", Money.of(8_800))
        Access.current = cashier
        assertFailsWith<PermissionDeniedException> { repos.parties.savePrice("firm-1", p) }
        val party = repos.parties.findParty("party-1")!!
        assertFailsWith<PermissionDeniedException>("credit terms are a control") { repos.parties.saveParty(party.copy(creditDays = 30)) }
        repos.parties.saveParty(party.copy(phone = "9876543210")) // contact details stay open to cashiers
        Access.current = null
        repos.parties.savePrice("firm-1", p)
        repos.parties.savePrice("firm-1", p.copy(price = Money.of(8_900))) // replaces, never duplicates
        assertEquals(listOf(Money.of(8_900)), repos.parties.observePrices("party-1").first().map { it.price })

        // A cashier may bill the party's special rate, but no other off-list rate.
        repos.catalog.saveGodown(testGodown())
        Access.current = cashier
        val line = testLine(id = "pr-l", itemId = "item-1", rate = Money.of(8_900), godownId = "godown-1")
        repos.vouchers.saveDraft(testVoucher(id = "pr-1", lines = listOf(line), charges = emptyList()))
        assertFailsWith<PermissionDeniedException> {
            repos.vouchers.saveDraft(testVoucher(id = "pr-2", lines = listOf(line.copy(id = "pr-2-l")), charges = emptyList(), partyId = null))
        }
        Access.current = null

        val owes = repos.ledger.partyBalance("firm-1", "party-1", LocalDate(9999, 12, 31)).net
        repos.parties.saveParty(repos.parties.findParty("party-1")!!.copy(creditLimit = owes + Money.of(10_000), creditDays = 15))
        repos.firms.saveSettings(testSettings(negativeStockAllowed = true).copy(blockOverCreditLimit = true))
        val err = assertFailsWith<IllegalArgumentException> { repos.vouchers.post("pr-1", POSTED_AT) }
        assertTrue("credit limit" in err.message.orEmpty(), err.message)
        repos.firms.saveSettings(testSettings(negativeStockAllowed = true))
        repos.vouchers.post("pr-1", POSTED_AT) // warning only
        assertEquals(listOf(Money.of(8_900)), repos.vouchers.lastSaleRates("party-1", "item-1").map { it.second })
        repos.parties.deletePrice("party-1", "item-1")
        assertTrue(repos.parties.observePrices("party-1").first().isEmpty())
    }

    @Test
    fun draftCreationIsLoggedOnce(): Unit = runBlocking {
        Access.current = cashier
        repos.vouchers.saveDraft(service("v-1"))
        repos.vouchers.saveDraft(service("v-1"))
        Access.current = null
        val events = repos.audit.observeRecent("firm-1", 100).first().filter { it.action == "voucher.draft_created" }
        assertEquals(listOf("u-cash"), events.map { it.actor })
        assertEquals("v-1", events.single().voucherId)
    }

    @Test
    fun accountantIsReadOnly(): Unit = runBlocking {
        Access.current = accountant
        assertFailsWith<PermissionDeniedException> { repos.vouchers.saveDraft(service("v-1")) }
        assertFailsWith<PermissionDeniedException> { repos.parties.saveParty(testParty(id = "party-2", addresses = emptyList())) }
        assertFailsWith<PermissionDeniedException> { repos.ledger.saveAccount(app.openbill.core.domain.model.Account("a", "firm-1", "Bank", app.openbill.core.domain.model.AccountType.BANK, createdAt = CREATED_AT, updatedAt = CREATED_AT)) }
        val data = repos.loadReportData("firm-1", ReportPeriod(LocalDate(2026, 4, 1), LocalDate(2027, 3, 31)), ReportKind.DAY_BOOK)
        assertTrue(Reports.dayBook(data).rows.isEmpty(), "reads still work")
    }

    @Test
    fun auditNamesTheUserAndSalesByUserGroupsByPoster(): Unit = runBlocking {
        repos.vouchers.saveDraft(service("v-own"))
        repos.vouchers.post("v-own", POSTED_AT)
        Access.current = cashier
        repos.vouchers.saveDraft(service("v-1"))
        repos.vouchers.post("v-1", POSTED_AT)
        repos.vouchers.saveDraft(service("v-2"))
        repos.vouchers.post("v-2", POSTED_AT)
        Access.current = null

        val events = repos.audit.observeRecent("firm-1", 100).first()
        assertEquals(listOf("owner", "u-cash", "u-cash"), events.filter { it.action == "voucher.posted" }.map { it.actor.orEmpty() }.sorted())
        assertTrue(events.filter { it.action == "party.created" }.all { it.actor == "owner" })

        val period = ReportPeriod(LocalDate(2026, 4, 1), LocalDate(2027, 3, 31))
        val sales = Reports.run(ReportKind.SALES_BY_USER, repos.loadReportData("firm-1", period, ReportKind.SALES_BY_USER))
        assertEquals(listOf("Owner" to "1", "Ravi" to "2"), sales.rows.map { it[0] to it[1] })
        assertEquals("3", sales.totals!![1])
        assertEquals(sales.rows.last().last(), "476.00", "Ravi: two of 238.00")
        val book = Reports.run(ReportKind.DAY_BOOK_BY_USER, repos.loadReportData("firm-1", period, ReportKind.DAY_BOOK_BY_USER))
        assertEquals(listOf("Owner", "Ravi", "Ravi"), book.rows.map { it[0] })
    }

    @Test
    fun oneFixedOwnerThatStaysActive(): Unit = runBlocking {
        val owner = repos.users.observeUsers().first().first()
        assertEquals(Access.OWNER_ID, owner.id)
        assertEquals(Role.OWNER, owner.role)
        assertFailsWith<IllegalArgumentException> { repos.users.saveUser(owner.copy(active = false)) }
        assertFailsWith<IllegalArgumentException> { repos.users.saveUser(cashier.copy(id = "u-2", role = Role.OWNER)) }
        assertFailsWith<IllegalArgumentException> { repos.users.saveUser(cashier.copy(id = "u-3", pinHash = null)) }
        repos.users.saveUser(cashier.copy(active = false))
        assertEquals(false, repos.users.observeUsers().first().single { it.id == "u-cash" }.active)
        // A hand-edited row cannot mint a second owner.
        db.userDao().upsert(app.openbill.core.database.UserEntity("u-x", "X", "owner", true, "1:00:00", 0, 0))
        assertEquals(Role.ACCOUNTANT, repos.users.observeUsers().first().single { it.id == "u-x" }.role)
    }
}
