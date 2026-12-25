package app.openbill.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import app.openbill.core.database.ItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Insert
    suspend fun insert(item: ItemEntity)

    @Update
    suspend fun update(item: ItemEntity)

    @Query(
        "SELECT * FROM items WHERE firmId = :firmId AND deletedAt IS NULL " +
            "AND (barcode = :code OR sku = :code) ORDER BY barcode = :code DESC, id LIMIT 1",
    )
    suspend fun findByBarcode(firmId: String, code: String): ItemEntity?

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): ItemEntity?

    @Query(
        "SELECT * FROM items WHERE firmId = :firmId AND deletedAt IS NULL " +
            "ORDER BY name COLLATE NOCASE, id",
    )
    fun observeActive(firmId: String): Flow<List<ItemEntity>>

    @Query(
        "SELECT * FROM items WHERE firmId = :firmId AND deletedAt IS NULL " +
            "AND (name LIKE '%' || :query || '%' " +
            "OR sku LIKE '%' || :query || '%' " +
            "OR hsnSac LIKE '%' || :query || '%' " +
            "OR barcode LIKE '%' || :query || '%' " +
            "OR customFields LIKE '%' || :query || '%') " +
            "ORDER BY name COLLATE NOCASE, id",
    )
    suspend fun search(firmId: String, query: String): List<ItemEntity>

    /** One list page by name; [services] null for all, matching [query] like [search]. */
    @Query(
        "SELECT * FROM items WHERE firmId = :firmId AND deletedAt IS NULL " +
            "AND (:services IS NULL OR isService = :services) " +
            "AND (:categoryId IS NULL OR categoryId = :categoryId) " +
            "AND (:query = '' OR name LIKE '%' || :query || '%' " +
            "OR sku LIKE '%' || :query || '%' " +
            "OR hsnSac LIKE '%' || :query || '%' " +
            "OR barcode LIKE '%' || :query || '%' " +
            "OR customFields LIKE '%' || :query || '%') " +
            "ORDER BY name COLLATE NOCASE, id LIMIT :limit",
    )
    fun observePage(firmId: String, services: Boolean?, query: String, limit: Int, categoryId: String?): Flow<List<ItemEntity>>

    @Query(
        "UPDATE items SET deletedAt = :deletedAt, updatedAt = :updatedAt, revision = revision + 1 " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    suspend fun softDelete(id: String, deletedAt: Long, updatedAt: Long): Int

    @Query("SELECT * FROM items WHERE firmId = :firmId AND deletedAt IS NOT NULL ORDER BY deletedAt DESC, id")
    fun observeDeleted(firmId: String): Flow<List<ItemEntity>>

    @Query("UPDATE items SET deletedAt = NULL, updatedAt = :at, revision = revision + 1 WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun restore(id: String, at: Long): Int
}
