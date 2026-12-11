package com.distrigo.app.data.pilot

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource

/** Why a rep's bon has no position (`trust_stamps.gps_issue`, docs/p1_plan.md P1.5). */
object GpsIssue {
    const val NO_PERMISSION = "no_permission"
    const val LOCATION_OFF = "location_off"
    const val NO_FIX = "no_fix"
}

/** A position as the location services gave it. [elapsedNanos]: when it was taken, on the uptime clock. */
data class RawFix(
    val lat: Double,
    val lng: Double,
    /** Metres; null when the fix gives none. */
    val accuracyM: Float?,
    val elapsedNanos: Long,
    /** From a fake-location app: a sign, not a proof. */
    val mock: Boolean,
)

/** Where a bon was made, as its stamp keeps it. */
sealed interface BonPlace {
    data class At(val lat: Double, val lng: Double, val accuracyM: Double?, val fixAgeMs: Long, val mock: Boolean) : BonPlace
    data class Unknown(val issue: String) : BonPlace
}

/** The phone's location services, as [BonLocator] needs them; a fake one in the tests. */
interface LocationSource {
    /** Fine or coarse location granted to the app. */
    fun hasPermission(): Boolean

    /** Location turned on in the phone's settings. */
    fun isLocationOn(): Boolean

    /**
     * Asks once for a fresh fix, and for the last one the phone knows. Each arrives through [onFix] (null when there
     * is none), from any thread. Returns what cancels the fresh request.
     */
    fun request(onFix: (RawFix?) -> Unit): () -> Unit

    /** `SystemClock.elapsedRealtimeNanos()`: a fix's age is measured on it, never on the clock anyone can set. */
    fun elapsedRealtimeNanos(): Long
}

/**
 * Where a rep's bon is made (docs/p1_plan.md P1.5). [start] when the sale's client is known: one request, never
 * waited for. [place] when the bon is saved: the best fix received by then, or why there is none. The sale is never
 * blocked or slowed by it.
 */
class BonLocator(private val source: LocationSource) {
    private var best: RawFix? = null
    private var requested = false
    private var cancel: (() -> Unit)? = null

    /**
     * Starts the one request, if location may be used now. Called again after Android's permission prompt: a request
     * not made for want of the permission is made then.
     */
    @Synchronized
    fun start() {
        if (requested || !source.hasPermission() || !source.isLocationOn()) return
        requested = true
        cancel = source.request(::offer)
    }

    /** A fix received: kept if it is better than the one held ([better]). */
    @Synchronized
    fun offer(fix: RawFix?) {
        if (fix != null && better(fix, best)) best = fix
    }

    /** At save: the best fix and its age, or why there is none. */
    @Synchronized
    fun place(): BonPlace {
        best?.let { fix ->
            val ageMs = ((source.elapsedRealtimeNanos() - fix.elapsedNanos) / 1_000_000).coerceAtLeast(0)
            return BonPlace.At(fix.lat, fix.lng, fix.accuracyM?.toDouble(), ageMs, fix.mock)
        }
        return BonPlace.Unknown(
            when {
                !source.hasPermission() -> GpsIssue.NO_PERMISSION
                !source.isLocationOn() -> GpsIssue.LOCATION_OFF
                else -> GpsIssue.NO_FIX
            },
        )
    }

    /** The form is gone: a fresh request still running is cancelled. */
    @Synchronized
    fun stop() {
        cancel?.invoke()
        cancel = null
    }

    companion object {
        /** Fixes this far apart in time: the newer wins, whatever their accuracy. */
        const val FRESHER_WINS_NANOS = 60_000_000_000L

        /** [candidate] replaces [held]: newer by over a minute, or as recent and more accurate. */
        fun better(candidate: RawFix, held: RawFix?): Boolean {
            if (held == null) return true
            val newer = candidate.elapsedNanos - held.elapsedNanos
            if (newer > FRESHER_WINS_NANOS) return true
            if (newer < -FRESHER_WINS_NANOS) return false
            val a = candidate.accuracyM ?: Float.MAX_VALUE
            val b = held.accuracyM ?: Float.MAX_VALUE
            return a < b || (a == b && newer > 0)
        }
    }
}

/** Google Play services' fused location, as the client map picker already uses it. */
class AndroidLocationSource(context: Context) : LocationSource {
    private val app = context.applicationContext

    override fun hasPermission(): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED }

    override fun isLocationOn(): Boolean =
        app.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true

    @SuppressLint("MissingPermission") // checked by BonLocator.start, and a SecurityException is caught
    override fun request(onFix: (RawFix?) -> Unit): () -> Unit {
        val client = LocationServices.getFusedLocationProviderClient(app)
        val token = CancellationTokenSource()
        try {
            client.lastLocation.addOnSuccessListener { onFix(it?.let(::rawFix)) }
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, token.token)
                .addOnSuccessListener { onFix(it?.let(::rawFix)) }
        } catch (_: SecurityException) {
            // The permission went between the check and the call: the bon says no_permission
        }
        return { token.cancel() }
    }

    override fun elapsedRealtimeNanos(): Long = SystemClock.elapsedRealtimeNanos()

    private fun rawFix(location: Location) = RawFix(
        lat = location.latitude,
        lng = location.longitude,
        accuracyM = if (location.hasAccuracy()) location.accuracy else null,
        elapsedNanos = location.elapsedRealtimeNanos,
        mock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) location.isMock else @Suppress("DEPRECATION") location.isFromMockProvider,
    )
}
