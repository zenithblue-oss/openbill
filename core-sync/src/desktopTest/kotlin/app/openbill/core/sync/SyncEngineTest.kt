package app.openbill.core.sync

import androidx.sqlite.SQLiteException
import app.openbill.core.domain.model.AllocationRequest
import app.openbill.core.domain.model.PartyItemPrice
import app.openbill.core.domain.model.VoucherType
import app.openbill.core.domain.usecase.MoneyVouchers
import app.openbill.core.model.Money
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate

/** Two and three devices through the engine and the in-process server, one conflict rule at a time (docs/10-server.md 6.3-6.5). */
class SyncEngineTest {
    private val root: File = Files.createTempDirectory("openbill-sync").toFile()
    private val server = SyncServer(File(root, "server"))
    private val devices = mutableListOf<SimDevice>()

    @AfterTest
    fun tearDown() = runBlocking {
        devices.forEach { runCatching { it.close() } }
        server.close()
        root.deleteRecursively()
        Unit
    }

    private suspend fun workspace(count: Int): List<SimDevice> {
        val a = SimDevice("A", File(root, "a"), "A", server, 1).also { devices += it }
        a.open()
        seedFirm(a.repos)
        val snapshot = File(root, "seed.db")
        SyncSnapshots.vacuumInto(a.file, snapshot)
        server.createWorkspace(WS, snapshot.readBytes())
        SyncOutbox(a.db).enable("A")
        return listOf(a) + (1 until count).map { i ->
            SimDevice("D$i", File(root, "d$i"), ('A' + i).toString(), server, 10L + i).also { devices += it; it.join() }
        }
    }

    /** Two devices make the same year, account name and recurring invoice offline; with [race] b's changes reach the server before b has pulled a's. */
    private suspend fun sameRowsOnTwoDevices(race: Boolean) {
        val (a, b) = workspace(2)
        a.startSchedule(autoPost = true)
        syncAll(listOf(a, b))
        a.makeSameRows()
        b.makeSameRows()
        a.sync()
        if (race) server.push(WS, SyncOutbox(b.db).pending())
        val refused = mutableListOf<RejectedOp>()
        b.client.onRejected = { refused += it }
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val db = server.database(WS)
        assertEquals(1, db.ids("SELECT id FROM financial_years WHERE startDate = '2027-04-01'").size)
        assertEquals(2, db.ids("SELECT v.id FROM vouchers v JOIN financial_years y ON y.id = v.financialYearId WHERE v.type = 'quotation' AND y.startDate = '2027-04-01'").size)
        // Both accounts stay, each with its own receipt; the second one accepted has a new name.
        assertEquals(1, db.ids("SELECT id FROM accounts WHERE name = 'HDFC Bank'").size)
        assertEquals(listOf("500", "500"), db.ids("SELECT SUM(j.debit) FROM journal_entries j JOIN accounts a ON a.id = j.accountId WHERE a.name LIKE 'HDFC Bank%' GROUP BY a.id"))
        // One recurring invoice, a's: receivable, tax and stock count once, and b is told its copy was refused.
        assertEquals(listOf("INV-A-0002"), db.ids("SELECT number FROM vouchers WHERE id = ?", RENT))
        assertEquals(listOf("1180"), db.ids("SELECT SUM(debit) FROM journal_entries WHERE voucherId = ?", RENT))
        assertEquals(listOf((-app.openbill.core.model.Quantity.of(1).scaledUnits).toString()), db.ids("SELECT SUM(quantity) FROM stock_movements WHERE voucherId = ?", RENT))
        assertTrue(refused.any { it.entity == "vouchers" && it.entityId == RENT }, refused.toString())
        assertEquals(0, b.generateDue(), "nothing is due again")
        assertEquals(emptyList(), b.db.query("PRAGMA foreign_key_check"))
    }

    private suspend fun syncAll(all: List<SimDevice>) = repeat(3) { all.forEach { it.sync() } }

    private suspend fun assertConverged(all: List<SimDevice>) {
        val expected = server.database(WS).canonicalDump(BlobRefs.None)
        all.forEach { d -> assertEquals("", dumpDiff(expected, d.db.canonicalDump(d.blobs)), "device ${d.name} matches the server") }
    }

    @Test
    fun postsDraftsAndNumbersStayConsistentAcrossDevices(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.repos.vouchers.saveDraft(bill("s-a", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 2L, 1_000L))))
        b.repos.vouchers.saveDraft(bill("s-b", VoucherType.SALE, "cust-1", b.today(), b.now(), listOf(Triple("item-bolt", 1L, 2_000L))))
        a.repos.vouchers.post("s-a", a.now())
        b.repos.vouchers.post("s-b", b.now())
        b.repos.vouchers.saveDraft(bill("draft-b", VoucherType.SALE, "cust-2", b.today(), b.now(), listOf(Triple("item-bolt", 1L, 2_000L))))
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("INV-A-0001", "INV-B-0001"), server.database(WS).ids("SELECT number FROM vouchers WHERE status = 'posted' ORDER BY number"))
        assertEquals(emptyList(), a.db.ids("SELECT id FROM vouchers WHERE id = 'draft-b'"), "drafts stay on their device")
        // Both devices created the system accounts on their first post, offline from each other: one set, same ids.
        assertEquals(8, server.database(WS).ids("SELECT id FROM accounts").size)
        assertEquals(2, a.db.ids("SELECT id FROM voucher_lines WHERE voucherId IN ('s-a', 's-b')").size)
    }

    @Test
    fun concurrentCancelsKeepOneReversalAndTheLoserGetsCorrected(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 3L, 1_000L))))
        a.repos.vouchers.post("s-1", a.now())
        syncAll(listOf(a, b))
        a.repos.vouchers.cancel("s-1", "Wrong rate", a.now())
        b.repos.vouchers.cancel("s-1", "Duplicate", b.now())
        a.sync()
        val refused = mutableListOf<RejectedOp>()
        b.client.onRejected = { refused += it }
        val report = b.sync()!!
        assertTrue(report.rejected > 0, "the second cancel is refused")
        // The refused ops reach the user's review list with the server's reason, never silently dropped.
        assertEquals(report.rejected, refused.size)
        assertTrue(refused.all { !it.reason.isNullOrBlank() && it.entityId.isNotEmpty() }, refused.toString())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val db = server.database(WS)
        assertEquals(listOf("0"), db.ids("SELECT COALESCE(SUM(debit), 0) - COALESCE(SUM(credit), 0) FROM journal_entries WHERE voucherId = 's-1'"))
        assertEquals(listOf("Wrong rate"), db.ids("SELECT cancellationReason FROM vouchers WHERE id = 's-1'"))
        assertEquals(1, db.ids("SELECT id FROM audit_events WHERE action = 'sync.rejected'").size, "the refused cancel leaves a review event")
        // Every account nets to zero: exactly one reversal.
        assertTrue(db.ids("SELECT SUM(debit) - SUM(credit) FROM journal_entries WHERE voucherId = 's-1' GROUP BY accountId").all { it == "0" })
    }

    @Test
    fun twoRestoresAtOneClockTimeRepostOnce(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 2L, 1_000L))))
        a.repos.vouchers.post("s-1", a.now())
        val cancelledAt = a.now()
        a.repos.vouchers.cancel("s-1", "Wrong rate", cancelledAt)
        syncAll(listOf(a, b))
        // Equal clocks write equal voucher rows; only the revision tells the second restore apart.
        a.repos.vouchers.restoreCancelled("s-1", "Wrong rate", "Cancelled by mistake", cancelledAt)
        b.repos.vouchers.restoreCancelled("s-1", "Wrong rate", "Cancelled by mistake", cancelledAt)
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val db = server.database(WS)
        assertEquals(listOf("posted"), db.ids("SELECT status FROM vouchers WHERE id = 's-1'"))
        // Post, reversal, one re-post: 3 x 2360 of debits (a second re-post would make 4).
        assertEquals(listOf("7080"), db.ids("SELECT SUM(debit) FROM journal_entries WHERE voucherId = 's-1'"))
        assertEquals(1, db.ids("SELECT id FROM audit_events WHERE action = 'sync.rejected'").size)
    }

    @Test
    fun returnsOfTwoOfflineDevicesBothStandAndNoMoreCanBePosted(): Unit = runBlocking {
        val (a, b) = workspace(2)
        val lines = listOf(Triple("item-widget", 3L, 1_000L))
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), lines))
        a.repos.vouchers.post("s-1", a.now())
        syncAll(listOf(a, b))

        suspend fun draftReturn(d: SimDevice, id: String) = d.repos.vouchers.saveDraft(
            bill(id, VoucherType.CREDIT_NOTE, "cust-1", d.today(), d.now(), lines).copy(referenceVoucherId = "s-1"),
        )
        for ((d, id) in listOf(a to "r-a", b to "r-b")) {
            draftReturn(d, id)
            d.repos.vouchers.post(id, d.now())
        }
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("r-a", "r-b"), a.db.ids("SELECT id FROM vouchers WHERE type = 'credit_note' AND status = 'posted' ORDER BY id"))

        draftReturn(a, "r-c")
        assertFailsWith<IllegalArgumentException> { a.repos.vouchers.post("r-c", a.now()) }
        // One of the two can be cancelled to put it right, and then not come back.
        a.repos.vouchers.cancel("r-b", "Returned twice", a.now())
        assertFailsWith<IllegalArgumentException> { a.repos.vouchers.restoreCancelled("r-b", "Returned twice", "Back", a.now()) }
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
    }

    @Test
    fun aReturnAndTheCancellationOfItsInvoiceMadeApartBothApply(): Unit = runBlocking {
        val (a, b) = workspace(2)
        val lines = listOf(Triple("item-widget", 3L, 1_000L))
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), lines))
        a.repos.vouchers.post("s-1", a.now())
        syncAll(listOf(a, b))

        a.repos.vouchers.saveDraft(bill("r-a", VoucherType.CREDIT_NOTE, "cust-1", a.today(), a.now(), lines).copy(referenceVoucherId = "s-1"))
        a.repos.vouchers.post("r-a", a.now())
        b.repos.vouchers.cancel("s-1", "Wrong customer", b.now())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("cancelled", "posted"), b.db.ids("SELECT status FROM vouchers WHERE id IN ('r-a', 's-1') ORDER BY id DESC"))

        // Cancelling the return puts stock and balance right.
        b.repos.vouchers.cancel("r-a", "Invoice cancelled", b.now())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
    }

    @Test
    fun overAllocationIsDroppedButThePaymentStands(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 1L, 1_000L))))
        a.repos.vouchers.post("s-1", a.now())
        syncAll(listOf(a, b))
        receive(a.repos, "p-a", "cust-1", 1_180L, "s-1", a.today(), a.now(), together = true)
        receive(b.repos, "p-b", "cust-1", 1_180L, "s-1", b.today(), b.now(), together = true)
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val db = server.database(WS)
        assertEquals(listOf("p-a", "p-b"), db.ids("SELECT id FROM vouchers WHERE type = 'payment_in' AND status = 'posted' ORDER BY id"), "both receipts are kept")
        assertEquals(listOf("1180"), db.ids("SELECT SUM(amount) FROM payment_allocations WHERE invoiceVoucherId = 's-1'"))
    }

    @Test
    fun anInvoiceIsNotRestoredOnceItsMoneySettledAnother(): Unit = runBlocking {
        val (a, b) = workspace(2)
        for (id in listOf("s-1", "s-2")) {
            a.repos.vouchers.saveDraft(bill(id, VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 1L, 1_000L))))
            a.repos.vouchers.post(id, a.now())
        }
        receive(a.repos, "p-1", "cust-1", 1_180L, "s-1", a.today(), a.now(), together = true)
        a.repos.vouchers.cancel("s-1", "Wrong item", a.now())
        syncAll(listOf(a, b))
        // Offline: a restores the invoice while b uses the freed money for the other one.
        a.repos.vouchers.restoreCancelled("s-1", "Wrong item", "Right after all", a.now())
        b.repos.payments.allocate("p-1", listOf(AllocationRequest("s-2", Money.of(1_180L))), b.now())
        b.sync()
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("cancelled"), a.db.ids("SELECT status FROM vouchers WHERE id = 's-1'"))
    }

    @Test
    fun sameNaturalKeysOfflineMergeIntoOneRow(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.repos.parties.savePrice(FIRM, PartyItemPrice("cust-1", "item-bolt", Money.of(1_900L)))
        b.repos.parties.savePrice(FIRM, PartyItemPrice("cust-1", "item-bolt", Money.of(1_800L)))
        a.repos.vouchers.saveDraft(bill("pur-a", VoucherType.PURCHASE, "supp-1", a.today(), a.now(), listOf(Triple("item-syrup", 5L, 800L)), batch = "LOT-7"))
        b.repos.vouchers.saveDraft(bill("pur-b", VoucherType.PURCHASE, "supp-1", b.today(), b.now(), listOf(Triple("item-syrup", 4L, 800L)), batch = "LOT-7"))
        a.repos.vouchers.post("pur-a", a.now())
        b.repos.vouchers.post("pur-b", b.now())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val db = server.database(WS)
        assertEquals(1, db.ids("SELECT id FROM party_item_prices").size)
        assertEquals(1, db.ids("SELECT id FROM batches WHERE batchNumber = 'LOT-7'").size)
        assertEquals(listOf(app.openbill.core.model.Quantity.of(9).scaledUnits.toString()), db.ids("SELECT SUM(quantity) FROM stock_movements WHERE batchId IS NOT NULL"))
    }

    @Test
    fun sameRowsOfTwoDevicesConvergeWhenPulled(): Unit = runBlocking { sameRowsOnTwoDevices(race = false) }

    @Test
    fun sameRowsOfTwoDevicesConvergeWhenPushedFirst(): Unit = runBlocking { sameRowsOnTwoDevices(race = true) }

    @Test
    fun onlyTheChosenDeviceMakesRecurringInvoicesAndTheRoleMoves(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.startSchedule(autoPost = true, maxCount = 3)
        syncAll(listOf(a, b))
        assertEquals(0, b.generateIfChosen())
        assertEquals(1, a.generateIfChosen(), "until one is chosen: the first device, series A")
        syncAll(listOf(a, b))

        // July and August are missed; the role moves to b, but only once the server has it.
        val august = LocalDate(2026, 8, 1)
        SyncOutbox(b.db).chooseForRecurring()
        assertEquals(0, b.generateIfChosen(august), "not accepted by the server yet")
        syncAll(listOf(a, b))
        assertEquals(0, a.generateIfChosen(august))
        assertEquals(2, b.generateIfChosen(august), "both missed dates")
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val numbers = server.database(WS).ids("SELECT number FROM vouchers WHERE type = 'sale' AND id != 'tpl' ORDER BY date")
        assertEquals(listOf("INV-A-0002", "INV-B-0001", "INV-B-0002"), numbers)
    }

    @Test
    fun choicesMadeOfflineEndWithOneDevice(): Unit = runBlocking {
        val all = workspace(3)
        val (a, b, c) = all
        a.startSchedule(autoPost = true)
        syncAll(all)
        SyncOutbox(b.db).chooseForRecurring()
        SyncOutbox(c.db).chooseForRecurring()
        syncAll(all)
        assertConverged(all)
        val chosen = all.map { SyncOutbox(it.db).recurringDevice() }.distinct().single()
        assertTrue(chosen in listOf(b, c).map { SyncOutbox(it.db).deviceId() })
        assertEquals(1, all.sumOf { it.generateIfChosen() })
    }

    @Test
    fun aStandaloneInstallMakesItsRecurringInvoices(): Unit = runBlocking {
        val a = SimDevice("A", File(root, "alone"), "A", server, 1).also { devices += it }
        a.open()
        seedFirm(a.repos)
        a.startSchedule(autoPost = true)
        assertEquals(1, a.generateIfChosen())
    }

    @Test
    fun cancellingARecurringInvoiceAnotherDeviceMadeFirstIsRefusedByName(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.startSchedule(autoPost = true)
        syncAll(listOf(a, b))
        a.generateDue()
        b.generateDue()
        b.repos.vouchers.cancel(RENT, "Not owed", b.now())
        a.sync()
        val refused = mutableListOf<RejectedOp>()
        b.client.onRejected = { refused += it }
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        val cancel = refused.filter { it.action == "voucher.cancel" }
        assertTrue(cancel.isNotEmpty() && cancel.all { it.reason!!.startsWith("Posted voucher INV-A-0002 cannot be altered") }, refused.toString())
        val db = server.database(WS)
        assertEquals(listOf(RENT, RENT), db.ids("SELECT voucherId FROM audit_events WHERE action = 'sync.rejected'"), "its post and its cancel")
        assertEquals(listOf("posted"), db.ids("SELECT status FROM vouchers WHERE id = ?", RENT))
        // Cancelled again after syncing, it goes through.
        b.repos.vouchers.cancel(RENT, "Not owed", b.now())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("cancelled"), a.db.ids("SELECT status FROM vouchers WHERE id = ?", RENT))
    }

    @Test
    fun onlyTheOpsOwnFaultIsARejection() {
        fun sqlite(code: Int) = SQLiteException("Error code: $code, message: from SQLite")
        assertTrue(SyncServer.isRejection(sqlite(787)), "foreign key")
        assertTrue(SyncServer.isRejection(sqlite(2067)), "unique")
        assertFalse(SyncServer.isRejection(sqlite(5)), "busy: the device retries")
    }

    @Test
    fun aRecurringDraftGivesWayToTheCopyPostedElsewhere(): Unit = runBlocking {
        val (a, b) = workspace(2)
        a.startSchedule(autoPost = false)
        syncAll(listOf(a, b))
        assertEquals(1, a.generateDue())
        assertEquals(1, b.generateDue())
        a.repos.vouchers.post(RENT, a.now())
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        assertEquals(listOf("posted"), b.db.ids("SELECT status FROM vouchers WHERE id = ?", RENT))
        assertEquals(1, b.db.ids("SELECT id FROM voucher_lines WHERE voucherId = ?", RENT).size)
    }

    @Test
    fun systemAccountsMadeOnFirstUseHaveOneIdEverywhere(): Unit = runBlocking {
        val (a, b) = workspace(2)
        suspend fun account(d: SimDevice) = MoneyVouchers.discountAccount(d.repos.ledger, FIRM, VoucherType.PAYMENT_IN, { newId(d) }, d.now())
        val made = account(a)
        assertEquals(made.id, account(b).id)
        syncAll(listOf(a, b))
        assertConverged(listOf(a, b))
        // Renamed by the user: the next discount makes a new account and leaves the renamed one alone.
        a.repos.ledger.saveAccount(made.copy(name = "Rebates"))
        assertTrue(account(a).id != made.id)
        assertEquals("Rebates", a.repos.ledger.findAccountById(made.id)!!.name)
    }

    @Test
    fun aRestoredServerIsRefilledFromTheDevices(): Unit = runBlocking {
        val (a, b, c) = workspace(3)
        a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 1L, 1_000L))))
        a.repos.vouchers.post("s-1", a.now())
        syncAll(listOf(a, b, c))
        server.backup(WS)
        b.repos.vouchers.saveDraft(bill("s-2", VoucherType.SALE, "cust-2", b.today(), b.now(), listOf(Triple("item-bolt", 1L, 2_000L))))
        b.repos.vouchers.post("s-2", b.now())
        b.sync()
        c.sync()
        b.online = false
        server.restore(WS)
        // b is away; c pulled b's invoice before the restore and puts it back.
        c.sync()
        assertEquals(listOf("s-1", "s-2"), server.database(WS).ids("SELECT id FROM vouchers WHERE status = 'posted' ORDER BY id"))
        b.online = true
        syncAll(listOf(a, b, c))
        assertConverged(listOf(a, b, c))
    }

    @Test
    fun aCopiedDataFolderIsRefused(): Unit = runBlocking {
        val (a) = workspace(1)
        a.repos.parties.saveParty(parties(a.repos).first().copy(phone = "1"))
        a.sync()
        a.close()
        val clone = SimDevice("clone", File(root, "clone"), "A", server, 99).also { devices += it }
        a.file.copyTo(clone.file)
        a.open()
        clone.open()
        a.repos.parties.saveParty(parties(a.repos).first().copy(phone = "2"))
        clone.repos.parties.saveParty(parties(clone.repos).first().copy(phone = "3"))
        a.sync()
        assertFailsWith<SyncRefusedException> { clone.sync() }
        assertTrue(clone.client.refused != null)
    }

    @Test
    fun logoTravelsAsAContentReference(): Unit = runBlocking {
        val (a, b) = workspace(2)
        val logo = File(a.dir, "logo.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        a.repos.firms.saveFirm(a.repos.firms.findFirm(FIRM)!!.copy(logoPath = logo.path))
        syncAll(listOf(a, b))
        val ref = server.database(WS).ids("SELECT logoPath FROM firms").single()
        assertTrue(ref.startsWith("blob:sha256:"), ref)
        assertEquals(listOf(ref), b.db.ids("SELECT logoPath FROM firms"), "b has no copy yet: it keeps the reference")
        assertTrue(File(a.db.ids("SELECT logoPath FROM firms").single()).readBytes().contentEquals(byteArrayOf(1, 2, 3)), "a resolves its own blob")
        assertConverged(listOf(a, b))
    }

    /** The log append is durable but the database commit is lost (power cut): the tail is replayed, the device's retry is a duplicate. */
    @Test
    fun aLostDatabaseCommitIsReplayedFromTheLog(): Unit = runBlocking {
        var cut = false
        val crashing = SyncServer(File(root, "crash")) { file ->
            val real = SqliteSyncLog(file)
            object : SyncLog by real {
                override fun append(ops: List<SyncOperation>) = real.append(ops).also { if (cut) { cut = false; error("power cut") } }
            }
        }
        try {
            val a = SimDevice("A", File(root, "ca"), "A", crashing, 7).also { devices += it }
            a.open()
            seedFirm(a.repos)
            val snapshot = File(root, "crash-seed.db")
            SyncSnapshots.vacuumInto(a.file, snapshot)
            crashing.createWorkspace(WS, snapshot.readBytes())
            SyncOutbox(a.db).enable("A")
            a.repos.vouchers.saveDraft(bill("s-1", VoucherType.SALE, "cust-1", a.today(), a.now(), listOf(Triple("item-widget", 1L, 1_000L))))
            a.repos.vouchers.post("s-1", a.now())
            cut = true
            assertFailsWith<IllegalStateException> { crashing.push(WS, SyncOutbox(a.db).pending()) }
            assertEquals(listOf("s-1"), crashing.database(WS).ids("SELECT id FROM vouchers WHERE status = 'posted'"), "replayed from the log")
            a.sync()
            assertEquals(0L, SyncOutbox(a.db).size())
            assertEquals("", dumpDiff(crashing.database(WS).canonicalDump(BlobRefs.None), a.db.canonicalDump(a.blobs)))
            crashing.restart(WS)
            assertEquals(crashing.head(WS), crashing.database(WS).syncDao().state()!!.cursor, "the database records the seq it holds")
        } finally {
            crashing.close()
        }
    }
}
