package com.distrigo.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "client_payments",
    indices = [
        Index(value = ["client_id", "created_at"]),
        Index(value = ["created_at"]),
        Index(value = ["uuid"], unique = true),
    ]
)
data class ClientPaymentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val client_id: Int,
    val amount: Double,
    val note: String?,
    val created_at: String,
    @ColumnInfo(defaultValue = "''")
    val uuid: String = newRowUuid(),
    @ColumnInfo(defaultValue = "0")
    val updated_at: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1")
    val version: Int = 1,
    /** The device that created the row; null for rows created before version 48. */
    val origin_device_id: String? = null,
    /**
     * The account that recorded the payment, as its Supabase user id (docs/sync_plan.md §12; v73). Null for a row
     * recorded before, or on a phone whose license has no role (Solo).
     */
    //
    // Last, with rep_id after it: MIGRATION_72_73 appends them in this order.
    val created_by: String? = null,
    /** The rep's user id: the rep who collected it; null for a payment taken by the business. */
    val rep_id: String? = null
)