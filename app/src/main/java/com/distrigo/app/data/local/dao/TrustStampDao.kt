package com.distrigo.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.distrigo.app.data.local.entity.TrustStampEntity

/** A rep's stamps (docs/p1_plan.md P1.4): written with their event, never edited, deleted with an unsent subject. */
@Dao
interface TrustStampDao {

    @Insert
    suspend fun insert(stamp: TrustStampEntity): Long

    @Query("SELECT * FROM trust_stamps WHERE subject_uuid = :subjectUuid ORDER BY id")
    suspend fun getForSubject(subjectUuid: String): List<TrustStampEntity>

    @Query("DELETE FROM trust_stamps WHERE subject_uuid = :subjectUuid")
    suspend fun deleteForSubject(subjectUuid: String)

    /** The stamps of client payment [paymentId], before it is deleted. */
    @Query("DELETE FROM trust_stamps WHERE subject_uuid = (SELECT uuid FROM client_payments WHERE id = :paymentId)")
    suspend fun deleteForPayment(paymentId: Int)
}
