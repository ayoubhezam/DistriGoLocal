package com.distrigo.app.data.pilot

import com.distrigo.app.data.license.DAY
import com.distrigo.app.data.license.FakePhone
import com.distrigo.app.data.license.HOUR
import com.distrigo.app.data.license.MemoryAnchorStore
import com.distrigo.app.data.license.MINUTE
import com.distrigo.app.data.license.TrustedClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a rep's stamp keeps of the phone's clocks (docs/p1_plan.md P1.4). */
class TrustStamperTest {

    private val start = 1_765_000_000_000L
    private val phone = FakePhone(start)
    private val clock = TrustedClock(MemoryAnchorStore(), phone)
    private val stamper = TrustStamper({ clock.read() }, phone)

    @Test
    fun onTheSameBootTheFloorFollowsTheRealTime() {
        clock.anchor(issuedAt = start, seq = 1)
        val atAnchor = stamper.read()
        phone.pass(2 * HOUR)
        val reading = stamper.read()

        assertEquals(start + 2 * HOUR, reading.floorAt)
        assertEquals(start + 2 * HOUR, reading.wallAt)
        assertTrue(reading.autoTime)
        assertEquals(atAnchor.bootCount, reading.bootCount)
        // The uptime moved as much as the real time: the server can place the stamp on its own clock
        assertEquals(2 * HOUR, reading.elapsedMs - atAnchor.elapsedMs)
    }

    @Test
    fun afterARebootTheBootCountSaysSoAndTheFloorNeverRunsAhead() {
        clock.anchor(issuedAt = start, seq = 1)
        val before = stamper.read()
        phone.switchOff(3 * HOUR)
        phone.pass(10 * MINUTE)
        val reading = stamper.read()

        assertEquals(before.bootCount!! + 1, reading.bootCount)
        assertEquals(10 * MINUTE, reading.elapsedMs)
        // Automatic time brings the floor back up to the real time the uptime could not count while switched off
        assertEquals(start + 3 * HOUR + 10 * MINUTE, reading.floorAt)
    }

    @Test
    fun afterARebootWithTheDateByHandTheFloorStaysBehindNeverAhead() {
        clock.anchor(issuedAt = start, seq = 1)
        phone.setDate(start)
        phone.switchOff(3 * HOUR)
        phone.pass(10 * MINUTE)
        val reading = stamper.read()

        // Switched off, the uptime could not count the 3 hours: the floor is behind the real time, never ahead
        assertEquals(start + 10 * MINUTE, reading.floorAt)
        assertTrue(reading.floorAt!! < start + 3 * HOUR + 10 * MINUTE)
    }

    @Test
    fun aDateSetByHandIsKeptAsWrittenAndShowsBehindTheFloor() {
        clock.anchor(issuedAt = start, seq = 1)
        phone.pass(HOUR)
        phone.setDate(start - 2 * DAY)
        val reading = stamper.read()

        assertFalse(reading.autoTime)
        assertEquals(start - 2 * DAY, reading.wallAt)
        assertEquals(start + HOUR, reading.floorAt)
        assertTrue(reading.floorAt!! - reading.wallAt > 2 * DAY)
    }

    @Test
    fun withNoAnchorYetTheStampHasNoFloorButStillItsClocks() {
        val reading = stamper.read()

        assertNull(reading.floorAt)
        assertEquals(start, reading.wallAt)
        assertEquals(HOUR, reading.elapsedMs) // FakePhone booted an hour before the start
        assertEquals(phone.bootCount(), reading.bootCount)
    }

    @Test
    fun theStampCarriesTheReadingAndItsSubject() {
        clock.anchor(issuedAt = start, seq = 1)
        phone.bootCountKnown = false
        val stamp = stamper.read().stamp(TrustStampKind.BON, "vente-uuid")

        assertEquals("bon", stamp.kind)
        assertEquals("vente-uuid", stamp.subject_uuid)
        assertEquals(start, stamp.wall_at)
        assertEquals(start, stamp.floor_at)
        assertNull(stamp.boot_count)
        assertNull(stamp.lat)
        assertNull(stamp.gps_issue)
    }
}
