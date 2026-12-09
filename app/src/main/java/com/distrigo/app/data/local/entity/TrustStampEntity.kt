package com.distrigo.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * When a rep did something, as far as the phone can prove it, and where for a bon (docs/sync_plan.md §12.5–§12.6; v73).
 *
 * One row per event: a bon, an encaissement, a client return, a tournée's start, its close, a client visited. Written on a rep's phone
 * only, in the same transaction as the event; a Solo phone never writes one. A stamp is never edited. It goes to the
 * server with the row it stamps ([subject_uuid]), and the server turns [elapsed_ms] into its own time.
 *
 * Not a tracked table (it has no `updated_at`): there is no edit to track, and it travels with its subject, not on its
 * own. So no update, tombstone or origin trigger; the subject carries those.
 */
@Entity(
    tableName = "trust_stamps",
    indices = [Index(value = ["uuid"], unique = true), Index(value = ["subject_uuid"])]
)
data class TrustStampEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val uuid: String = newRowUuid(),
    /** What happened: `bon`, `encaissement`, `retour` (a client return), `tournee_start`, `tournee_close` or `visit`. */
    val kind: String,
    /** The `uuid` of the row stamped: the vente, the client payment, the client return, the tournée, or its client for a visit. */
    val subject_uuid: String,
    /** What the phone said the time was, epoch ms. Anyone can change it. */
    val wall_at: Long,
    /** Whether the phone took its date from the network (« Date et heure automatiques ») at that moment. */
    val auto_time: Boolean,
    /** The TrustedClock floor, epoch ms: a time the real one had certainly reached. Null with no anchor yet. */
    val floor_at: Long?,
    /** `SystemClock.elapsedRealtime()`: ms since boot, which nobody can set. */
    val elapsed_ms: Long,
    /** Boots since the phone was set up, null where the system keeps none: tells the server of a reboot since. */
    val boot_count: Int?,
    // Where, for a bon only. All null when there was no fix (gps_issue says why), and for the other kinds.
    val lat: Double? = null,
    val lng: Double? = null,
    /** Metres, as the fix reports it. */
    val accuracy_m: Double? = null,
    /** How old the fix was when the bon was saved, ms, from the fix's uptime rather than its clock. */
    val fix_age_ms: Long? = null,
    /** The fix came from a fake-location app (`Location.isMock`). */
    val mock_location: Boolean? = null,
    /** Why a bon has no position: `no_permission`, `location_off` or `no_fix`. Null when it has one. */
    val gps_issue: String? = null,
)
