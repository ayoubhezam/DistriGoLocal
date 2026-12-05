package com.distrigo.app.data.local.dao

import androidx.room.Dao
import com.distrigo.app.data.model.PaymentState
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.distrigo.app.data.model.NUMBER_LABEL_SQL
import com.distrigo.app.data.local.entity.PriceHistoryEntity
import com.distrigo.app.data.local.entity.PurchaseOrderEntity
import com.distrigo.app.data.local.entity.PurchaseOrderItemEntity
import com.distrigo.app.data.local.entity.SupplierEntity
import kotlinx.coroutines.flow.Flow

/** The supplier's name as the Achats list shows it; the same expression as `PurchaseOrderListSql.SUPPLIER_NAME`. */
const val PURCHASE_LIST_SUPPLIER_NAME = "COALESCE(o.supplier_name, s.name, 'Fournisseur supprimé')"

/** One row of the Achats list: the bon, the name to show for its supplier, and how many lines it has. */
data class PurchaseOrderListRow(
    @Embedded val order: PurchaseOrderEntity,
    val display_supplier_name: String,
    val items_count: Int,
)

/** A choice in the Achats supplier filter. */
data class OrderSupplierChoice(val id: Int, val name: String)

@Dao
interface PurchaseDao {

    // ── Orders ──
    @Insert
    suspend fun insertOrder(order: PurchaseOrderEntity): Long

    /** Every bon. No screen reads this — the Achats list is paged, see [pageOrders] — but the database tests do. */
    @Query("SELECT * FROM purchase_orders ORDER BY id DESC")
    suspend fun getAllOrders(): List<PurchaseOrderEntity>

    /**
     * A page of the Achats list — see `PurchaseOrderListSql` for the SQL and why it is built per request.
     *
     * One query per page: the bon, its supplier's name and its line count come back together, where the
     * list used to load every bon and then run two more queries for each of them.
     */
    @RawQuery
    suspend fun pageOrders(query: SupportSQLiteQuery): List<PurchaseOrderListRow>

    /** How many bons a `PurchaseOrderListSql.count` query matches, re-counted whenever a bon changes. */
    @RawQuery(observedEntities = [PurchaseOrderEntity::class, SupplierEntity::class])
    fun observeOrderCount(query: SupportSQLiteQuery): Flow<Int>

    /**
     * Every supplier that has at least one bon, once, by the name its bons show: the Achats supplier
     * filter's choices. Read from the table, since the list no longer holds every bon.
     */
    @Query("""
        SELECT o.supplier_id AS id, MIN(${PURCHASE_LIST_SUPPLIER_NAME}) AS name
        FROM purchase_orders o LEFT JOIN suppliers s ON s.id = o.supplier_id
        GROUP BY o.supplier_id
        ORDER BY name
    """)
    fun observeOrderSuppliers(): Flow<List<OrderSupplierChoice>>

    /** One bon, live: the detail screen's subject, now that it is not taken from a loaded list. */
    @Query("SELECT * FROM purchase_orders WHERE id = :id")
    fun observeOrderById(id: Int): Flow<PurchaseOrderEntity?>

    /** The supplier's purchase orders counted, with totals and amounts paid summed: its detail screen's figures. */
    @Query("""
        SELECT COUNT(*) AS count, COALESCE(SUM(total), 0.0) AS total, COALESCE(SUM(montant_paye), 0.0) AS paid
        FROM purchase_orders
        WHERE supplier_id = :supplierId
    """)
    suspend fun getInvoiceTotalsForSupplier(supplierId: Int): InvoiceTotals

    @Query("SELECT * FROM purchase_orders WHERE id = :id")
    suspend fun getOrderById(id: Int): PurchaseOrderEntity?

    @Query("UPDATE purchase_orders SET status = :status WHERE id = :id")
    suspend fun updateOrderStatus(id: Int, status: String)

    @Query("""
        UPDATE purchase_orders
        SET note = :note, montant_paye = :montantPaye, total = :total, remise = :remise, remise_pct = :remisePct
        WHERE id = :id
    """)
    suspend fun updateOrderFields(id: Int, note: String?, montantPaye: Double, total: Double, remise: Double, remisePct: Double?)

    @Query("DELETE FROM purchase_orders WHERE id = :id")
    suspend fun deleteOrderById(id: Int)

    // ── Items ──
    @Insert
    suspend fun insertItems(items: List<PurchaseOrderItemEntity>)

    @Query("SELECT * FROM purchase_order_items WHERE purchase_order_id = :orderId")
    suspend fun getItemsForOrder(orderId: Int): List<PurchaseOrderItemEntity>

    /** What a line's receipt did to its product's cost (FIN-04); nulls when undone. */
    @Query("UPDATE purchase_order_items SET cost_before = :before, cost_after = :after WHERE id = :itemId")
    suspend fun setItemCost(itemId: Int, before: Double?, after: Double?)

    @Query("DELETE FROM purchase_order_items WHERE purchase_order_id = :orderId")
    suspend fun deleteItemsForOrder(orderId: Int)

    // ── Price History ──
    @Insert
    suspend fun insertPriceHistory(entries: List<PriceHistoryEntity>)

    /** A bon's prices, as it is deleted or its lines rewritten (DB-01). */
    @Query("DELETE FROM price_history WHERE purchase_order_id = :orderId")
    suspend fun deletePriceHistoryForOrder(orderId: Int)

    /**
     * The unit price of [productId]'s latest bon line, as the supplier charged it (before the bon's remise): [supplierId]'s
     * latest first, else any supplier's; null if it was never on a bon. A bon from before instants is dated by its day.
     */
    @Query(
        "SELECT i.unit_cost FROM purchase_order_items i JOIN purchase_orders o ON o.id = i.purchase_order_id " +
            "WHERE i.product_id = :productId " +
            "ORDER BY (o.supplier_id = :supplierId) DESC, " +
            "CASE WHEN COALESCE(o.created_at, '') GLOB '????-??-??T*' THEN o.created_at ELSE o.date END DESC, o.id DESC, i.id DESC " +
            "LIMIT 1"
    )
    suspend fun lastLinePrice(productId: Int, supplierId: Int): Double?

    @Query("SELECT * FROM price_history WHERE product_id = :productId ORDER BY created_at DESC")
    suspend fun getPriceHistoryForProduct(productId: Int): List<PriceHistoryEntity>

    // ── Historique paginé (Achats & Paiements — Supplier Detail) ──
    @Query("""
        SELECT * FROM purchase_orders
        WHERE supplier_id = :supplierId
        AND (:cursorCreatedAt IS NULL OR created_at < :cursorCreatedAt
             OR (created_at = :cursorCreatedAt AND id < :cursorId))
        AND (:s1 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s1 || '%' OR note LIKE '%' || :s1 || '%')
        AND (:s2 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s2 || '%' OR note LIKE '%' || :s2 || '%')
        AND (:s3 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s3 || '%' OR note LIKE '%' || :s3 || '%')
        AND (
            :statusFilter = 'TOUTES'
            OR (:statusFilter = 'PAYEE' AND ${PaymentState.SQL_PAID})
            OR (:statusFilter = 'PARTIELLE' AND ${PaymentState.SQL_PARTIAL})
            OR (:statusFilter = 'IMPAYEE' AND ${PaymentState.SQL_UNPAID})
        )
        ORDER BY created_at DESC, id DESC
        LIMIT :limit
    """)
    suspend fun pageOrdersForSupplierBySlots(
        supplierId: Int,
        cursorCreatedAt: String?,
        /** The id of the row [cursorCreatedAt] came from: rows sharing its instant are told apart by it. */
        cursorId: Int?,
        s1: String, s2: String, s3: String,
        statusFilter: String,
        limit: Int
    ): List<PurchaseOrderEntity>

    /** [search] split into words, every one of which a row must contain — see searchSlots. */
    suspend fun pageOrdersForSupplier(supplierId: Int, cursorCreatedAt: String?, cursorId: Int?, search: String, statusFilter: String, limit: Int): List<PurchaseOrderEntity> {
        val slots = searchSlots(search)
        return pageOrdersForSupplierBySlots(supplierId, cursorCreatedAt, cursorId, slots[0], slots[1], slots[2], statusFilter, limit)
    }

    @Query("""
        SELECT COUNT(*) FROM purchase_orders
        WHERE supplier_id = :supplierId
        AND (:s1 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s1 || '%' OR note LIKE '%' || :s1 || '%')
        AND (:s2 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s2 || '%' OR note LIKE '%' || :s2 || '%')
        AND (:s3 = '' OR ($NUMBER_LABEL_SQL) LIKE '%' || :s3 || '%' OR note LIKE '%' || :s3 || '%')
        AND (
            :statusFilter = 'TOUTES'
            OR (:statusFilter = 'PAYEE' AND ${PaymentState.SQL_PAID})
            OR (:statusFilter = 'PARTIELLE' AND ${PaymentState.SQL_PARTIAL})
            OR (:statusFilter = 'IMPAYEE' AND ${PaymentState.SQL_UNPAID})
        )
    """)
    suspend fun countOrdersForSupplierBySlots(supplierId: Int, s1: String, s2: String, s3: String, statusFilter: String): Int

    /** [search] split into words, every one of which a row must contain — see searchSlots. */
    suspend fun countOrdersForSupplier(supplierId: Int, search: String, statusFilter: String): Int {
        val slots = searchSlots(search)
        return countOrdersForSupplierBySlots(supplierId, slots[0], slots[1], slots[2], statusFilter)
    }

    @Query("""
        SELECT poi.product_id AS product_id, SUM(poi.quantity) AS total_quantity
        FROM purchase_order_items poi
        INNER JOIN purchase_orders po ON po.id = poi.purchase_order_id
        WHERE po.supplier_id = :supplierId AND po.status = :receivedStatus
        GROUP BY poi.product_id
    """)
    suspend fun getPurchasedQuantitiesForSupplier(supplierId: Int, receivedStatus: String): List<ProductQuantitySum>

    /** The number printed on it, or null if it has none — see DocumentNumberTriggers. */
    @Query("SELECT numero FROM purchase_orders WHERE id = :id")
    suspend fun getNumero(id: Int): String?
}