package com.distrigo.app.data.pilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a rep's bon is made (docs/p1_plan.md P1.5), with a fake phone's location services. */
class BonLocatorTest {

    /** The phone's location services, as the test sets them: permission, location on, and the fixes it hands back. */
    private class FakeLocation : LocationSource {
        var permission = true
        var locationOn = true
        var nowNanos = 1_000_000_000_000L
        var requests = 0
        var cancelled = 0
        /** What the request hands back at once; more come through [deliver]. */
        var answers: List<RawFix?> = emptyList()
        private var onFix: ((RawFix?) -> Unit)? = null

        override fun hasPermission() = permission
        override fun isLocationOn() = locationOn
        override fun elapsedRealtimeNanos() = nowNanos
        override fun request(onFix: (RawFix?) -> Unit): () -> Unit {
            requests++
            this.onFix = onFix
            answers.forEach(onFix)
            return { cancelled++ }
        }
        fun deliver(fix: RawFix?) = onFix!!.invoke(fix)
    }

    private val phone = FakeLocation()
    private val locator = BonLocator(phone)
    private val second = 1_000_000_000L

    private fun fix(secondsAgo: Long, accuracy: Float?, mock: Boolean = false, lat: Double = 31.6) =
        RawFix(lat = lat, lng = -2.2, accuracyM = accuracy, elapsedNanos = phone.nowNanos - secondsAgo * second, mock = mock)

    @Test
    fun aFixBecomesThePlaceWithItsAgeAccuracyAndMockFlag() {
        phone.answers = listOf(fix(secondsAgo = 12, accuracy = 8f, mock = true))
        locator.start()
        phone.nowNanos += 3 * second // the sale is saved three seconds later

        val place = locator.place() as BonPlace.At
        assertEquals(31.6, place.lat, 0.0)
        assertEquals(-2.2, place.lng, 0.0)
        assertEquals(8.0, place.accuracyM!!, 0.0)
        assertEquals(15_000L, place.fixAgeMs)
        assertTrue(place.mock)
    }

    @Test
    fun withoutThePermissionNothingIsAskedAndTheBonSaysWhy() {
        phone.permission = false
        locator.start()
        assertEquals(0, phone.requests)
        assertEquals(BonPlace.Unknown(GpsIssue.NO_PERMISSION), locator.place())
    }

    @Test
    fun withLocationOffNothingIsAskedAndTheBonSaysWhy() {
        phone.locationOn = false
        locator.start()
        assertEquals(0, phone.requests)
        assertEquals(BonPlace.Unknown(GpsIssue.LOCATION_OFF), locator.place())
    }

    @Test
    fun aRequestThatGaveNothingYetIsNoFixAndTheSaleDoesNotWait() {
        phone.answers = listOf(null) // no last known position, and the fresh one has not come
        locator.start()
        assertEquals(BonPlace.Unknown(GpsIssue.NO_FIX), locator.place())
    }

    @Test
    fun oneRequestPerSaleHoweverOftenTheClientIsSet() {
        locator.start()
        locator.start()
        locator.start()
        assertEquals(1, phone.requests)
    }

    @Test
    fun aPermissionGrantedAtThePromptStartsTheRequestThen() {
        phone.permission = false
        locator.start()
        phone.permission = true // Android's prompt: « Autoriser »
        locator.start()
        assertEquals(1, phone.requests)
        phone.deliver(fix(secondsAgo = 1, accuracy = 5f))
        assertTrue(locator.place() is BonPlace.At)
    }

    @Test
    fun aFixAlreadyHeldStaysIfThePermissionIsWithdrawnBeforeTheSave() {
        phone.answers = listOf(fix(secondsAgo = 2, accuracy = 10f))
        locator.start()
        phone.permission = false
        assertTrue(locator.place() is BonPlace.At)
    }

    @Test
    fun theFreshFixReplacesAnOldLastKnownOneEvenIfLessAccurate() {
        phone.answers = listOf(fix(secondsAgo = 600, accuracy = 4f, lat = 1.0))
        locator.start()
        phone.deliver(fix(secondsAgo = 1, accuracy = 25f, lat = 2.0))
        assertEquals(2.0, (locator.place() as BonPlace.At).lat, 0.0)
    }

    @Test
    fun withinAMinuteTheMoreAccurateFixWins() {
        phone.answers = listOf(fix(secondsAgo = 20, accuracy = 6f, lat = 1.0))
        locator.start()
        phone.deliver(fix(secondsAgo = 1, accuracy = 30f, lat = 2.0))
        assertEquals(1.0, (locator.place() as BonPlace.At).lat, 0.0)
        phone.deliver(fix(secondsAgo = 0, accuracy = 3f, lat = 3.0))
        assertEquals(3.0, (locator.place() as BonPlace.At).lat, 0.0)
    }

    @Test
    fun aFixWithoutAccuracyLosesToOneWithIt() {
        phone.answers = listOf(fix(secondsAgo = 5, accuracy = null, lat = 1.0), fix(secondsAgo = 6, accuracy = 50f, lat = 2.0))
        locator.start()
        val place = locator.place() as BonPlace.At
        assertEquals(2.0, place.lat, 0.0)
    }

    @Test
    fun leavingTheFormCancelsTheFreshRequest() {
        locator.start()
        locator.stop()
        assertEquals(1, phone.cancelled)
    }

    @Test
    fun theBonStampCarriesThePlaceOrTheReasonAndOtherKindsNothing() {
        val reading = TimeReading(wallAt = 1L, autoTime = true, floorAt = 1L, elapsedMs = 2L, bootCount = 3)
        val at = reading.stamp(TrustStampKind.BON, "v-1", BonPlace.At(31.6, -2.2, 8.0, 15_000L, mock = false))
        assertEquals(31.6, at.lat!!, 0.0)
        assertEquals(-2.2, at.lng!!, 0.0)
        assertEquals(8.0, at.accuracy_m!!, 0.0)
        assertEquals(15_000L, at.fix_age_ms)
        assertEquals(false, at.mock_location)
        assertNull(at.gps_issue)

        val none = reading.stamp(TrustStampKind.BON, "v-2", BonPlace.Unknown(GpsIssue.LOCATION_OFF))
        assertEquals(GpsIssue.LOCATION_OFF, none.gps_issue)
        assertNull(none.lat)
        assertNull(none.mock_location)

        val visit = reading.stamp(TrustStampKind.VISIT, "c-1")
        assertNull(visit.lat)
        assertNull(visit.gps_issue)
    }
}
