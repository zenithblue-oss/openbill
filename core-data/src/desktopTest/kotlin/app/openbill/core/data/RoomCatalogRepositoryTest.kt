package app.openbill.core.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.openbill.core.database.DatabaseTransactionRunner
import app.openbill.core.database.OpenBillDatabase
import app.openbill.core.model.Money
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RoomCatalogRepositoryTest {
    private lateinit var db: OpenBillDatabase
    private lateinit var repository: RoomCatalogRepository

    @BeforeTest
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder<OpenBillDatabase>()
            .setDriver(BundledSQLiteDriver())
            .build()
        repository = RoomCatalogRepository(db, DatabaseTransactionRunner(db))
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun roundTripsCatalogEntitiesAndSearchesItems(): Unit = runBlocking {
        db.firmDao().insert(testFirm().toEntity(null))
        val unit = testUnit()
        val category = testCategory()
        val godown = testGodown()
        val item = testItem().copy(
            alternateUnitId = "unit-box",
            alternateUnitFactor = app.openbill.core.model.Quantity.of(12),
            customFields = listOf(app.openbill.core.domain.model.DocumentField("Brand", "Tata"), app.openbill.core.domain.model.DocumentField("Part no", "PX-9")),
        )

        repository.saveUnit(unit)
        repository.saveCategory(category)
        repository.saveGodown(godown)
        repository.saveItem(item)

        assertEquals(unit, repository.findUnit(unit.id))
        assertEquals(category, repository.findCategory(category.id))
        assertEquals(godown, repository.findGodown(godown.id))
        assertEquals(item, repository.findItem(item.id))

        assertEquals(listOf(unit), repository.observeUnits(item.firmId).first())
        assertEquals(listOf(category), repository.observeCategories(item.firmId).first())
        assertEquals(listOf(godown), repository.observeGodowns(item.firmId).first())
        assertEquals(listOf(item), repository.observeItems(item.firmId).first())
        assertEquals(listOf(item), repository.searchItems(item.firmId, "WID-001"))
        assertEquals(listOf(item), repository.searchItems(item.firmId, "7326"))
        assertTrue(repository.searchItems(item.firmId, "  ").isEmpty())
        // Custom field values are searchable in both search paths.
        assertEquals(listOf(item), repository.searchItems(item.firmId, "px-9"))
        assertEquals(listOf(item), repository.observeItemPage(item.firmId, null, "Tata", 10).first())
        assertTrue(repository.observeItemPage(item.firmId, null, "Nike", 10).first().isEmpty())
    }

    @Test
    fun archivesItemsAndCategoriesOutOfObservations(): Unit = runBlocking {
        db.firmDao().insert(testFirm().toEntity(null))
        repository.saveUnit(testUnit())
        repository.saveCategory(testCategory())
        repository.saveItem(testItem())

        repository.archiveItem("item-1", ARCHIVED_AT)
        assertTrue(repository.observeItems("firm-1").first().isEmpty())
        assertTrue(repository.searchItems("firm-1", "Steel").isEmpty())
        val item = assertNotNull(repository.findItem("item-1"))
        assertEquals(ARCHIVED_AT, item.deletedAt)
        assertEquals(ARCHIVED_AT, item.updatedAt)

        repository.archiveCategory("category-1", ARCHIVED_AT)
        assertTrue(repository.observeCategories("firm-1").first().isEmpty())
        val category = assertNotNull(repository.findCategory("category-1"))
        assertEquals(ARCHIVED_AT, category.deletedAt)
    }

    @Test
    fun categoryUnitAndGodownChangesAreLoggedOnce(): Unit = runBlocking {
        db.firmDao().insert(testFirm().toEntity(null))
        suspend fun log(type: String, id: String) = db.auditDao().observeForEntity("firm-1", type, id).first().map { it.action }.sorted()
        val category = testCategory()
        val unit = testUnit()
        val godown = testGodown()
        repository.saveCategory(category)
        repository.saveCategory(category.copy(updatedAt = POSTED_AT)) // nothing changed
        repository.saveCategory(category.copy(name = "Renamed"))
        repository.archiveCategory(category.id, ARCHIVED_AT)
        repository.archiveCategory(category.id, ARCHIVED_AT)
        assertEquals(listOf("category.created", "category.deleted", "category.updated"), log("category", category.id))

        repository.saveUnit(unit)
        repository.saveUnit(unit.copy(updatedAt = POSTED_AT))
        repository.saveUnit(unit.copy(name = "Renamed"))
        assertEquals(listOf("unit.created", "unit.updated"), log("unit", unit.id))
        repository.createSystemUnit(unit.copy(id = "unit-system", name = "Built in"))
        assertEquals("Built in", repository.findUnit("unit-system")?.name)
        assertTrue(log("unit", "unit-system").isEmpty(), "built-in units are not a user's change")

        repository.saveGodown(godown)
        repository.saveGodown(godown.copy(updatedAt = POSTED_AT))
        repository.saveGodown(godown.copy(name = "Renamed"))
        assertEquals(listOf("godown.created", "godown.updated"), log("godown", godown.id))
    }

    @Test
    fun removedItemsComeBackUnlessTheirCodesAreTaken(): Unit = runBlocking {
        db.firmDao().insert(testFirm().toEntity(null))
        repository.saveUnit(testUnit())
        repository.saveCategory(testCategory())
        val item = testItem().copy(sku = "WID-001", barcode = "890100", mrp = Money.parse("120"), wholesalePrice = Money.parse("90"))
        repository.saveItem(item)
        repository.archiveItem(item.id, ARCHIVED_AT)
        assertEquals(listOf(item.id), repository.observeDeletedItems("firm-1").first().map { it.id })

        // Another item got the SKU, then the barcode, in the meantime.
        val other = item.copy(id = "item-2", name = "Other", sku = "wid-001", barcode = null)
        repository.saveItem(other)
        assertEquals("item-2", repository.findSkuOwner("firm-1", "WID-001", item.id)?.id)
        assertEquals(null, repository.findSkuOwner("firm-1", "WID-001", "item-2"))
        assertTrue(assertFailsWith<IllegalArgumentException> { repository.restoreItem(item.id, POSTED_AT) }.message!!.contains("Other"))
        repository.saveItem(other.copy(sku = null, barcode = "890100"))
        assertFailsWith<IllegalArgumentException> { repository.restoreItem(item.id, POSTED_AT) }
        assertEquals(ARCHIVED_AT, repository.findItem(item.id)?.deletedAt)

        // The same name alone is no obstacle.
        repository.saveItem(other.copy(name = item.name, sku = null, barcode = null))
        repository.restoreItem(item.id, POSTED_AT)
        assertEquals(item.copy(updatedAt = POSTED_AT), repository.findItem(item.id))
        assertTrue(repository.observeDeletedItems("firm-1").first().isEmpty())
        assertFailsWith<IllegalArgumentException>("not in the bin any more") { repository.restoreItem(item.id, POSTED_AT) }
    }

    @Test
    fun priceEditsBecomeTheItemsPriceHistory(): Unit = runBlocking {
        db.firmDao().insert(testFirm().toEntity(null))
        repository.saveUnit(testUnit())
        repository.saveCategory(testCategory())
        val item = testItem()
        repository.saveItem(item)
        repository.saveItem(item.copy(name = "Renamed")) // not a price change
        val m = app.openbill.core.model.Money::parse
        repository.saveItem(item.copy(salePrice = m("150"), purchasePrice = m("90")))
        repository.saveItems(listOf(item.copy(salePrice = m("165"), purchasePrice = m("90"))))
        // Saves within one millisecond have no fixed order, so compare by price.
        val history = repository.observePriceChanges("firm-1", item.id).first().sortedByDescending { it.sale }
        assertEquals(2, history.size)
        assertEquals(listOf(m("165"), m("150")), history.map { it.sale })
        assertEquals(m("150"), history[0].oldSale)
        assertEquals(null, history[0].purchase) // bulk edits change only the sale price
        assertEquals(item.salePrice, history[1].oldSale)
        assertEquals(item.purchasePrice to m("90"), history[1].oldPurchase to history[1].purchase)
    }
}
