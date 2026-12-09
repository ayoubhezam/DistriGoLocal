package com.distrigo.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "retour_client",
    indices = [Index(value = ["client_id", "date"]), Index(value = ["uuid"], unique = true)]
)
data class RetourClientEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val client_id: Int,
    val tournee_id: Int?,       // nullable — same convention as VenteEntity.tournee_id
    val date: String,
    val motif: String?,
    val note: String?,
    val total: Double,
    val created_at: String,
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
    /** The sale this return was made from (FIN-02, v65); null for a return made before. */
    val vente_id: Int? = null,
    /**
     * Where the goods came back: "depot" or "camion", the sale's source unless the user changed it (STK-02, v65).
     * Null for a return made before, which all went into the camion.
     */
    val emplacement: String? = null,
    /**
     * The account that recorded the return, as its Supabase user id (docs/sync_plan.md §12; v73). Null for a row
     * recorded before, or on a phone whose license has no role (Solo).
     */
    //
    // Last, with rep_id after it: MIGRATION_72_73 appends them in this order.
    val created_by: String? = null,
    /** The rep's user id: the rep whose camion took the goods back; null for a return to the dépôt. */
    val rep_id: String? = null
)