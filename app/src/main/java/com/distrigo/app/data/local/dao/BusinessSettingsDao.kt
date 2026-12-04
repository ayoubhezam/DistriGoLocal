package com.distrigo.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.distrigo.app.data.local.entity.BusinessSettingsEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BusinessSettingsDao {

    @Query("SELECT * FROM business_settings WHERE id = 1")
    fun observe(): Flow<BusinessSettingsEntity?>

    @Query("SELECT * FROM business_settings WHERE id = 1")
    suspend fun get(): BusinessSettingsEntity?

    /** Creates the row unless it exists; an existing row is never overwritten. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(row: BusinessSettingsEntity): Long

    @Query("UPDATE business_settings SET business_name = :name, business_phone = :phone WHERE id = 1")
    suspend fun updateIdentity(name: String?, phone: String?)

    @Query("UPDATE business_settings SET logo_ref = :ref WHERE id = 1")
    suspend fun updateLogo(ref: String?)

    @Query("UPDATE business_settings SET allow_negative_stock = :allow WHERE id = 1")
    suspend fun updateAllowNegativeStock(allow: Boolean)

    /** Null when the row does not exist yet, which means allowed: the default. */
    @Query("SELECT allow_negative_stock FROM business_settings WHERE id = 1")
    suspend fun allowNegativeStock(): Boolean?

    @Query("SELECT allow_negative_stock FROM business_settings WHERE id = 1")
    fun observeAllowNegativeStock(): Flow<Boolean?>

    @Query("UPDATE business_settings SET money_format = :key WHERE id = 1")
    suspend fun updateMoneyFormat(key: String)

    /** Null when the row does not exist yet, which means the default format. */
    @Query("SELECT money_format FROM business_settings WHERE id = 1")
    suspend fun moneyFormat(): String?

    @Query("SELECT money_format FROM business_settings WHERE id = 1")
    fun observeMoneyFormat(): Flow<String?>

    @Query("UPDATE business_settings SET cost_method = :key WHERE id = 1")
    suspend fun updateCostMethod(key: String)

    /** Null when the row does not exist yet, which means the default method. */
    @Query("SELECT cost_method FROM business_settings WHERE id = 1")
    suspend fun costMethod(): String?

    @Query("SELECT cost_method FROM business_settings WHERE id = 1")
    fun observeCostMethod(): Flow<String?>

    /** The largest remise allowed, in % of a bon's lines; null for none, or when the row does not exist yet. */
    @Query("SELECT remise_max_pct FROM business_settings WHERE id = 1")
    suspend fun remiseMaxPct(): Double?

    @Query("SELECT remise_max_pct FROM business_settings WHERE id = 1")
    fun observeRemiseMaxPct(): Flow<Double?>

    @Query("UPDATE business_settings SET remise_max_pct = :pct WHERE id = 1")
    suspend fun updateRemiseMaxPct(pct: Double?)
}
