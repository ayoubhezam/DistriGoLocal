package com.distrigo.app.data.pilot

import com.distrigo.app.BuildConfig
import com.distrigo.app.data.auth.Backend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pilot's test server (docs/p3_plan.md P3.1): a debug build may be pointed at staging; anything else is on live.
 * app/build.gradle.kts gives staging's values to the debug build type only; this is the second lock, in the app.
 */
class TestServerTest {

    private val staging = "https://abcdefghijklmnopqrst.supabase.co"

    @Test
    fun `a release build is on live even when given staging's values`() {
        val backend = Backend.forBuild(debug = false, stagingUrl = staging, stagingKey = "sb_publishable_x")
        assertEquals(Backend.DISTRIGO, backend)
        assertFalse(backend.isTestServer)
    }

    @Test
    fun `a debug build without staging's values is on live`() {
        assertEquals(Backend.DISTRIGO, Backend.forBuild(debug = true, stagingUrl = "", stagingKey = ""))
        assertEquals(Backend.DISTRIGO, Backend.forBuild(debug = true, stagingUrl = staging, stagingKey = " "))
        assertEquals(Backend.DISTRIGO, Backend.forBuild(debug = true, stagingUrl = "", stagingKey = "sb_publishable_x"))
    }

    @Test
    fun `a debug build given staging's values is on staging, and says so`() {
        val backend = Backend.forBuild(debug = true, stagingUrl = staging, stagingKey = "sb_publishable_x")
        assertEquals(Backend(staging, "sb_publishable_x", isTestServer = true), backend)
        assertTrue(backend.isTestServer)
        assertEquals("$staging/functions/v1/license-activate", backend.function("license-activate"))
    }

    @Test
    fun `live's address is never taken for the test server`() {
        val backend = Backend.forBuild(debug = true, stagingUrl = Backend.DISTRIGO.url, stagingKey = "sb_publishable_x")
        assertEquals(Backend.DISTRIGO, backend)
        assertFalse(backend.isTestServer)
    }

    @Test
    fun `live is never marked as the test server`() {
        assertFalse(Backend.DISTRIGO.isTestServer)
        // The build these tests run in: a release variant has no staging values at all
        if (!BuildConfig.DEBUG) {
            assertEquals("", BuildConfig.PILOT_STAGING_URL)
            assertEquals(Backend.DISTRIGO, Backend.APP)
        }
    }
}
