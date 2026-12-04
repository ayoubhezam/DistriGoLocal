package com.distrigo.app.data.local.dao

import androidx.room.Dao
import com.distrigo.app.data.model.PaymentState
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.distrigo.app.data.model.NUMBER_LABEL_SQL
import com.distrigo.app.data.local.entity.ClientEntity
import com.distrigo.app.data.local.entity.VenteEntity
import com.distrigo.app.data.local.entity.VenteItemEntity
import kotlinx.coroutines.flow.Flow

/**
 * The client's name as the Ventes list shows it: the live client's, blank once the client is deleted —
 * the rule getVentesWithDetails has always had. The same expression as `VenteListSql.CLIENT_NAME`.
 */
const val VENTE_LIST_CLIENT_NAME = "COALESCE(c.name, '')"

/** One row of the Ventes list: the sale, its client's name as shown, and how many lines it has. */
data class VenteListRow(
    @Embedded val vente: VenteEntity,
    val display_client_name: String,
    val items_count: Int,
)

/** A choice in the Ventes client filter. */
data class VenteClientChoice(val id: Int, val name: String)

@Dao
interface VenteDao {

    /** A page of the Ventes list — see `VenteListSql`. One query per page, lines counted in it. */
    @RawQuery
    suspend fun pageVentes(query: SupportSQLiteQuery): List<VenteListRow>

    /** How many sales a `VenteListSql.count` query matches, re-counted when a sale or client changes. */
    @RawQuery(observedEntities = [VenteEntity::class, ClientEntity::class])
    fun observeVenteCount(query: SupportSQLiteQuery): Flow<Int>

    /**
     * Every client with at least one sale from [source], once, by the name the list shows: the client
     * filter's choices, read from the table now that the list no longer holds every sale.
     */
    @Query("""
        SELECT v.client_id AS id, MIN(${VENTE_LIST_CLIENT_NAME}) AS name
        FROM ventes v LEFT JOIN clients c ON c.id = v.client_id AND c.deleted_at IS NULL
        WHERE v.source = :source
        GROUP BY v.client_id
        ORDER BY name
    """)
    fun observeVenteClients(source: String): Flow<List<VenteClientChoice>>

    /** One sale, live: the detail screen's subject, now that it is not taken from a loaded list. */
    @Query("SELECT * FROM ventes WHERE id = :id")
    fun observeVenteById(id: Int): Flow<VenteEntity?>

    @Insert
    suspend fun insertVente(vente: VenteEntity): Long

    /** The client's sales counted, with their totals and amounts paid summed: its detail screen's figures. */
    @Query("""
        SELECT COUNT(*) AS count, COALESCE(SUM(total), 0.0) AS total, COALESCE(SUM(montant_paye), 0.0) AS paid
        FROM ventes
        WHERE client_id = :clientId
    """)
    suspend fun getInvoiceTotalsForClient(clientId: Int): InvoiceTotals

    @Query("SELECT * FROM ventes WHERE tournee_id = :tourneeId ORDER BY id DESC")
    suspend fun getVentesForTournee(tourneeId: Int): List<VenteEntity>

    /**
     * A tournée's sales for its detail screen, each with its client's current name and its number
     * of lines, in one query.
     *
     * Replaces [getVentesForTournee] followed by a client lookup and an item count for every sale —
     * 1 + 2V queries. The name is read from `clients`, not from the `ventes.client_name` snapshot,
     * because the live name is what the detail screen has always shown; it is aliased so it cannot
     * collide with that snapshot column. Newest saved first, the id breaking a tie — so a sale
     * added after the tournée closed leads the list instead of sitting among the day's.
     */
    @Query("""
        SELECT v.*,
               c.name AS live_client_name,
               (SELECT COUNT(*) FROM vente_items vi WHERE vi.vente_id = v.id) AS items_count
        FROM ventes v
        LEFT JOIN clients c ON c.id = v.client_id AND c.deleted_at IS NULL
        WHERE v.tournee_id = :tourneeId
        ORDER BY v.created_at DESC, v.id DESC
    """)
    suspend fun getVentesWithDetailsForTournee(tourneeId: Int): List<VenteWithDetails>

    /**
     * The sales list, each with its client's current name and its number of lines, in one query —
     * every sale when [clientId] is null, otherwise that client's.
     *
     * Replaces a whole-table read followed by a client lookup and an item count for every sale —
     * 1 + 2V queries. Same live name, same order (`id DESC`) and the same empty name for a sale
     * whose client is gone as the loop it replaced.
     */
    @Query("""
        SELECT v.*,
               c.name AS live_client_name,
               (SELECT COUNT(*) FROM vente_items vi WHERE vi.vente_id = v.id) AS items_count
        FROM ventes v
        LEFT JOIN clients c ON c.id = v.client_id AND c.deleted_at IS NULL
        WHERE :clientId IS NULL OR v.client_id = :clientId
        ORDER BY v.id DESC
    """)
    suspend fun getVentesWithDetails(clientId: Int?): List<VenteWithDetails>

    @Query("SELECT * FROM ventes WHERE id = :id")
    suspend fun getVenteById(id: Int): VenteEntity?

    @Query("UPDATE ventes SET status = :status WHERE id = :id")
    suspend fun updateVenteStatus(id: Int, status: String)

    /** [total] is the net, [remise] (DA) and [remisePct] beside it (docs/remise_plan.md). */
    @Query("""
        UPDATE ventes
        SET note = :note, montant_paye = :montantPaye, total = :total, user_name = :userName,
            remise = :remise, remise_pct = :remisePct
        WHERE id = :id
    """)
    suspend fun updateVenteFields(
        id: Int, note: String?, montantPaye: Double, total: Double, userName: String?,
        remise: Double, remisePct: Double?,
    )

    @Query("DELETE FROM ventes WHERE id = :id")
    suspend fun deleteVenteById(id: Int)

    @Insert
    suspend fun insertItems(items: List<VenteItemEntity>)

    @Query("SELECT * FROM vente_items WHERE vente_id = :venteId")
    suspend fun getItemsForVente(venteId: Int): List<VenteItemEntity>

    @Query("DELETE FROM vente_items WHERE vente_id = :venteId")
    suspend fun deleteItemsForVente(venteId: Int)

    @Query("""
    SELECT * FROM ventes 
    WHERE source = :source AND created_at >= :start AND created_at < :end 
    ORDER BY created_at ASC
""")
    suspend fun getVentesBySourceBetween(source: String, start: String, end: String): List<VenteEntity>

    @Query("""
        SELECT vi.product_id AS product_id, SUM(vi.quantity) AS total_quantity
        FROM vente_items vi
        INNER JOIN ventes v ON v.id = vi.vente_id
        WHERE v.client_id = :clientId AND v.status = :deliveredStatus
        GROUP BY vi.product_id
    """)
    suspend fun getSoldQuantitiesForClient(clientId: Int, deliveredStatus: String): List<ProductQuantitySum>

    // ── Historique paginé (Factures & Paiements — Client Detail) ──
    @Query("""
        SELECT * FROM ventes
        WHERE client_id = :clientId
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
    suspend fun pageVentesForClientBySlots(
        clientId: Int,
        cursorCreatedAt: String?,
        /** The id of the row [cursorCreatedAt] came from: rows sharing its instant are told apart by it. */
        cursorId: Int?,
        s1: String, s2: String, s3: String,
        statusFilter: String,
        limit: Int
    ): List<VenteEntity>

    /** [search] split into words, every one of which a row must contain — see searchSlots. */
    suspend fun pageVentesForClient(clientId: Int, cursorCreatedAt: String?, cursorId: Int?, search: String, statusFilter: String, limit: Int): List<VenteEntity> {
        val slots = searchSlots(search)
        return pageVentesForClientBySlots(clientId, cursorCreatedAt, cursorId, slots[0], slots[1], slots[2], statusFilter, limit)
    }

    @Query("""
        SELECT COUNT(*) FROM ventes
        WHERE client_id = :clientId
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
    suspend fun countVentesForClientBySlots(clientId: Int, s1: String, s2: String, s3: String, statusFilter: String): Int

    /** [search] split into words, every one of which a row must contain — see searchSlots. */
    suspend fun countVentesForClient(clientId: Int, search: String, statusFilter: String): Int {
        val slots = searchSlots(search)
        return countVentesForClientBySlots(clientId, slots[0], slots[1], slots[2], statusFilter)
    }

    /** The number printed on it, or null if it has none — see DocumentNumberTriggers. */
    @Query("SELECT numero FROM ventes WHERE id = :id")
    suspend fun getNumero(id: Int): String?
}

/** A sale with the two things a list row shows that the `ventes` table does not hold. */
data class VenteWithDetails(
    @Embedded val vente: VenteEntity,
    val live_client_name: String?,
    val items_count: Int
)