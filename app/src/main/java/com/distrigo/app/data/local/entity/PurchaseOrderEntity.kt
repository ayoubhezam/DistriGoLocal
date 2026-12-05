package com.distrigo.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "purchase_orders",
    indices = [
        Index(value = ["supplier_id", "created_at"]),
        Index(value = ["uuid"], unique = true),
        // The Achats list reads newest first by created_at, a page at a time; see PurchaseOrderListSql.
        Index(value = ["created_at"]),
    ]
)
data class PurchaseOrderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val supplier_id: Int,
    val date: String,
    val total: Double,
    val status: String,
    val note: String?,
    val montant_paye: Double,
    val created_at: String,
    val supplier_name: String? = null,
    val supplier_image_uri: String? = null,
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
     * The supplier's remise on the whole bon, in DA (docs/remise_plan.md, v72): [total] is what is left to pay once it is
     * taken off, and the lines, at the supplier's prices, add up to `total + remise`. 0 when none. Each line's net cost
     * (its share taken off, Remise.lineNets) is what the price history, the product's cost and the stock value get.
     */
    //
    // Last, with remise_pct after it: MIGRATION_71_72 appends them in this order.
    @ColumnInfo(defaultValue = "0")
    val remise: Double = 0.0,
    /** The percentage typed, when the remise was typed as one; null when it was typed in DA, or when there is none. */
    val remise_pct: Double? = null
)