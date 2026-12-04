package com.distrigo.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.distrigo.app.core.format.MoneyFormat
import com.distrigo.app.data.model.defaultTypeUuid

/**
 * The business the receipts are printed for: its name, phone and logo. One row, `id = 1`.
 *
 * It lived in SharedPreferences and a loose `business_logo.jpg`, beside the database rather than in it,
 * so nothing that copies the database — a backup, a restore, a sync — carried the identity every
 * receipt prints. As a row it goes wherever the data goes, and it is tracked like any other business
 * row: `updated_at`, `version` and `origin_device_id` move with its edits.
 *
 * Every phone gives it the same [BUSINESS_SETTINGS_UUID], so a company's phones hold one settings row
 * between them rather than one each.
 *
 * The logo is an ImageStore reference (`img:<sha256>`), like every product, client and supplier photo.
 */
@Entity(tableName = "business_settings", indices = [Index(value = ["uuid"], unique = true)])
data class BusinessSettingsEntity(
    @PrimaryKey
    val id: Int = ROW_ID,
    /** Null or blank: never set; receipts print "DISTRONIQ". */
    val business_name: String?,
    val business_phone: String?,
    val logo_ref: String?,
    @ColumnInfo(defaultValue = "''")
    val uuid: String = BUSINESS_SETTINGS_UUID,
    @ColumnInfo(defaultValue = "''")
    val created_at: String = java.time.Instant.now().toString(),
    @ColumnInfo(defaultValue = "0")
    val updated_at: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "1")
    val version: Int = 1,
    /** The device that created the row. */
    val origin_device_id: String? = null,
    /**
     * "Autoriser le stock négatif". When false (strict stock), no operation may leave a product's dépôt
     * stock below zero — see DepotStockGuard. On by default: the app always allowed it, and a database
     * already holding negative stock must not have those products blocked by an update.
     */
    //
    // Last on purpose: MIGRATION_56_57 appends it, and a new database must list its columns in the
    // same order, or the change-tracking trigger built from them differs and a migrated backup is
    // refused as damaged.
    @ColumnInfo(defaultValue = "1")
    val allow_negative_stock: Boolean = true,
    /**
     * How amounts are written on screens, receipts and PDFs: a [MoneyFormat.key]. A business setting so
     * every rep's receipts read the same; never read by exports, which keep their own fixed shape.
     */
    //
    // Last, after allow_negative_stock, for the same reason: MIGRATION_58_59 appends it.
    @ColumnInfo(defaultValue = "'spaces'")
    val money_format: String = MoneyFormat.DEFAULT.key,
    /** How a product's cost follows the bons received: a [com.distrigo.app.data.model.CostMethod] key (FIN-04, v66). */
    //
    // Last, after money_format, for the same reason: MIGRATION_65_66 appends it.
    @ColumnInfo(defaultValue = "'cmup'")
    val cost_method: String = com.distrigo.app.data.model.CostMethod.DEFAULT.key,
    /**
     * The largest remise a bon may carry, as a percentage of its lines' total (docs/remise_plan.md, v71); null for no
     * maximum. Holds for everyone for now; reps will have their own switch with roles.
     */
    //
    // Last, after cost_method, for the same reason: MIGRATION_70_71 appends it.
    val remise_max_pct: Double? = null,
) {
    companion object {
        const val ROW_ID = 1
    }
}

/** The one settings row's identity, the same on every phone — see defaultTypeUuid. Never change it. */
val BUSINESS_SETTINGS_UUID: String = defaultTypeUuid("settings", "business")
