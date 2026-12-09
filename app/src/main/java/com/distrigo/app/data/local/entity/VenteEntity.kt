package com.distrigo.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "ventes",
    indices = [
        // Covering for the client debt by age (v63): with total and montant_paye in the index, the Dashboard's
        // « Plus de 90 jours » reads the index alone — 630 ms down to 58 ms on 120 000 sales. Its first columns
        // still serve every lookup by client and date.
        Index(value = ["client_id", "created_at", "total", "montant_paye"]),
        Index(value = ["tournee_id"]),
        Index(value = ["created_at"]),
        Index(value = ["source", "created_at"]),
        Index(value = ["uuid"], unique = true),
    ]
)
data class VenteEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val client_id: Int,
    val tournee_id: Int?,
    val source: String,
    val total: Double,
    val montant_paye: Double,
    val status: String,
    val note: String?,
    val created_at: String,
    val client_name: String? = null,
    val client_image_uri: String? = null,   // ← جديد
    /**
     * "Effectué par" — who made the sale.
     *
     * Until now this was written only onto the stock movements a sale produces, which meant the
     * vente itself could not answer the question and the receipt had nothing to print. The
     * movements keep their copy: they are the stock ledger and are read on their own terms.
     */
    val user_name: String? = null,
    @ColumnInfo(defaultValue = "''")
    val uuid: String = newRowUuid(),
    @ColumnInfo(defaultValue = "0")
    val updated_at: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1")
    val version: Int = 1,
    /** The device that created the row; null for rows created before version 48. */
    val origin_device_id: String? = null,
    /** The number printed on the document — `V-6DED-000124`, or its old id for one created before version 49. See DocumentNumberTriggers. */
    val numero: String? = null,
    /**
     * What is still to be paid on it once the party's later payments are spent on its documents, oldest first
     * (REP-02, v67): a cache, written by the party's recomputeBalance — see PaymentAllocation. 0 when settled.
     */
    @ColumnInfo(defaultValue = "0")
    val reste: Double = 0.0,
    /**
     * The remise on the whole sale, in DA (docs/remise_plan.md, v71): [total] is what is left to pay once it is taken
     * off, and the lines add up to `total + remise`. 0 when none.
     */
    //
    // Last, with remise_pct after it: MIGRATION_70_71 appends them in this order.
    @ColumnInfo(defaultValue = "0")
    val remise: Double = 0.0,
    /** The percentage typed, when the remise was typed as one; null when it was typed in DA, or when there is none. */
    val remise_pct: Double? = null,
    /**
     * The account that recorded the sale, as its Supabase user id (docs/sync_plan.md §12; v73). Null for a row
     * recorded before, or on a phone whose license has no role (Solo).
     */
    //
    // Last, with rep_id after it: MIGRATION_72_73 appends them in this order.
    val created_by: String? = null,
    /** The rep's user id: the rep whose camion it was sold from; null for a sale from the dépôt. */
    val rep_id: String? = null
)