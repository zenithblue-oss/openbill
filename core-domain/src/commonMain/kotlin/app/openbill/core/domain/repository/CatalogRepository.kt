package app.openbill.core.domain.repository

import app.openbill.core.domain.model.Godown
import app.openbill.core.domain.model.Item
import app.openbill.core.domain.model.ItemCategory
import app.openbill.core.domain.model.UnitOfMeasure
import app.openbill.core.model.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/** A price edit of one item; a side that did not change has equal old and new values (null when not recorded). */
data class ItemPriceChange(val at: Instant, val actor: String?, val oldSale: Money, val sale: Money, val oldPurchase: Money?, val purchase: Money?)

interface CatalogRepository {
    fun observeItems(firmId: String): Flow<List<Item>>

    /**
     * The first [limit] active items by name ([services] null = all; [categoryId] null = any) whose
     * name, SKU, HSN/SAC, barcode or custom field values contain [query].
     */
    fun observeItemPage(firmId: String, services: Boolean?, query: String, limit: Int, categoryId: String? = null): Flow<List<Item>> =
        observeItems(firmId).map { all ->
            val q = query.trim()
            all.filter {
                it.deletedAt == null && (services == null || it.isService == services) && (categoryId == null || it.categoryId == categoryId) &&
                    (q.isEmpty() || it.name.contains(q, true) || it.sku?.contains(q, true) == true || it.hsnSac?.contains(q) == true || it.barcode?.contains(q, true) == true || it.customFields.any { f -> f.value.contains(q, true) })
            }.take(limit)
        }

    suspend fun findItem(id: String): Item?

    suspend fun saveItem(item: Item)

    /** Bulk edit: saves all of [items] or none, logging a bulk-update event per item. */
    suspend fun saveItems(items: List<Item>) = items.forEach { saveItem(it) }

    /** One item's sale/purchase price changes from the audit trail, newest first. */
    fun observePriceChanges(firmId: String, itemId: String): Flow<List<ItemPriceChange>> = flowOf(emptyList())

    suspend fun archiveItem(id: String, at: Instant)

    /** Removed items for the recycle bin, last removed first. */
    fun observeDeletedItems(firmId: String): Flow<List<Item>>

    /** Brings a removed item back; refused while another active item uses its barcode or SKU. */
    suspend fun restoreItem(id: String, at: Instant)

    suspend fun searchItems(firmId: String, query: String): List<Item>

    /** Another active item than [itemId] that has [sku], ignoring case. */
    suspend fun findSkuOwner(firmId: String, sku: String, itemId: String?): Item? =
        searchItems(firmId, sku).firstOrNull { it.id != itemId && it.sku.equals(sku, ignoreCase = true) }

    /** The check of [restoreItem]: codes freed by the removal may have been given to another item since. */
    suspend fun requireCodesFree(item: Item) {
        item.barcode?.let { code ->
            val clash = findItemByBarcode(item.firmId, code)?.takeIf { it.id != item.id && it.barcode == code }
            require(clash == null) { "Barcode $code is now used by ${clash?.name}. Change it there first, then restore ${item.name}" }
        }
        item.sku?.let { sku ->
            val clash = findSkuOwner(item.firmId, sku, item.id)
            require(clash == null) { "SKU $sku is now used by ${clash?.name}. Change it there first, then restore ${item.name}" }
        }
    }

    /** Exact barcode match (then SKU) among the firm's active items, for scanners. */
    suspend fun findItemByBarcode(firmId: String, code: String): Item?

    fun observeCategories(firmId: String): Flow<List<ItemCategory>>

    suspend fun findCategory(id: String): ItemCategory?

    suspend fun saveCategory(category: ItemCategory)

    suspend fun archiveCategory(id: String, at: Instant)

    fun observeUnits(firmId: String): Flow<List<UnitOfMeasure>>

    suspend fun findUnit(id: String): UnitOfMeasure?

    suspend fun saveUnit(unit: UnitOfMeasure)

    /** Adds a built-in unit when a business is set up: any role may trigger it, and it is not a user's change to log. */
    suspend fun createSystemUnit(unit: UnitOfMeasure) = saveUnit(unit)

    fun observeGodowns(firmId: String): Flow<List<Godown>>

    suspend fun findGodown(id: String): Godown?

    suspend fun saveGodown(godown: Godown)
}
