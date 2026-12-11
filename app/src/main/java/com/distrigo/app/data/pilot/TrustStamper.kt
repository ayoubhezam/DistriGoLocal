package com.distrigo.app.data.pilot

import com.distrigo.app.data.license.Clocks
import com.distrigo.app.data.license.TrustedTime
import com.distrigo.app.data.local.entity.TrustStampEntity

/** What a stamp says happened (`trust_stamps.kind`, docs/sync_plan.md §12.5). */
object TrustStampKind {
    const val BON = "bon"
    const val ENCAISSEMENT = "encaissement"
    const val RETOUR = "retour"
    const val TOURNEE_START = "tournee_start"
    const val TOURNEE_CLOSE = "tournee_close"
    const val VISIT = "visit"
}

/**
 * The phone's clocks at one moment, as a stamp keeps them: what the phone said, the trusted floor, the uptime and the
 * boot count, from which the server works out its own time (docs/p1_plan.md P1.4).
 */
data class TimeReading(
    val wallAt: Long,
    val autoTime: Boolean,
    /** Null when the phone has no anchor yet: before its first check-in, or after its anchor was altered. */
    val floorAt: Long?,
    val elapsedMs: Long,
    val bootCount: Int?,
) {
    /** The stamp of [kind] for [subjectUuid]; a bon's carries [place] (P1.5), the other kinds none. */
    fun stamp(kind: String, subjectUuid: String, place: BonPlace? = null): TrustStampEntity {
        val at = place as? BonPlace.At
        return TrustStampEntity(
            kind = kind, subject_uuid = subjectUuid, wall_at = wallAt, auto_time = autoTime,
            floor_at = floorAt, elapsed_ms = elapsedMs, boot_count = bootCount,
            lat = at?.lat, lng = at?.lng, accuracy_m = at?.accuracyM, fix_age_ms = at?.fixAgeMs, mock_location = at?.mock,
            gps_issue = (place as? BonPlace.Unknown)?.issue,
        )
    }

    companion object {
        /**
         * The reading for [time], the trusted clock's. Its wall time, uptime and boot count are those of its own
         * checkpoint, so the floor and the uptime describe the same instant.
         */
        fun of(time: TrustedTime, clocks: Clocks): TimeReading = when (time) {
            is TrustedTime.Known -> TimeReading(
                wallAt = time.wall, autoTime = clocks.autoTime(), floorAt = time.floor,
                elapsedMs = time.anchor.elapsed, bootCount = time.anchor.boot,
            )
            TrustedTime.Unknown -> TimeReading(
                wallAt = clocks.wall(), autoTime = clocks.autoTime(), floorAt = null,
                elapsedMs = clocks.elapsedRealtime(), bootCount = clocks.bootCount(),
            )
        }
    }
}

/**
 * Reads the time for a rep's stamps, through the license's own trusted clock ([trusted]: LicenseManager.trustedTime).
 *
 * Read it **before** the transaction that writes the stamp, never inside: the license holds its lock while it writes
 * to the database, so waiting for that lock inside a transaction could wait forever.
 */
class TrustStamper(private val trusted: () -> TrustedTime, private val clocks: Clocks) {
    fun read(): TimeReading = TimeReading.of(trusted(), clocks)
}
