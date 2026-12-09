package com.distrigo.app.data.pilot

import com.distrigo.app.data.auth.AccountState
import com.distrigo.app.data.auth.AuthSession
import com.distrigo.app.data.license.License
import com.distrigo.app.data.license.LicenseState
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/p1_plan.md P1.1: the role comes from the license; a debug build may set it by hand, and nothing else may. */
class PilotIdentityTest {

    private val owner = "11111111-1111-4111-8111-111111111111"
    private val someoneElse = "22222222-2222-4222-8222-222222222222"

    // --- The license's claim ---

    @Test
    fun `the claim gives the role, and anything else gives none`() {
        assertEquals(PilotRole.NONE, PilotRole.fromClaim(null))
        assertEquals(PilotRole.REP, PilotRole.fromClaim("rep"))
        assertEquals(PilotRole.MANAGER, PilotRole.fromClaim("manager"))
        assertEquals(PilotRole.MANAGER, PilotRole.fromClaim("owner"))
        assertEquals(PilotRole.NONE, PilotRole.fromClaim("supervisor"))
        assertEquals(PilotRole.NONE, PilotRole.fromClaim("REP"))
        assertEquals(PilotRole.NONE, PilotRole.fromClaim(""))
    }

    @Test
    fun `a license reads its role, and has none without the claim`() {
        assertNull(license(role = null).role)
        assertEquals("rep", license(role = "rep").role)
        // A claim of the wrong kind is no role, not a broken license.
        val numeric = License.fromClaims(claims(null).apply { addProperty("role", 3) }, "k", "t")
        assertNull(numeric!!.role)
    }

    // --- Resolving ---

    @Test
    fun `no license role and nothing set by hand is no role`() {
        val identity = PilotIdentity.resolve(null, owner, owner, "Ayoub", debugRole = null, debugBuild = true)
        assertEquals(PilotRole.NONE, identity.role)
        assertFalse(identity.hasRole)
    }

    @Test
    fun `a role set by hand is ignored outside debug builds`() {
        for (debugRole in PilotDebugRole.entries) {
            val identity = PilotIdentity.resolve(null, owner, owner, "Ayoub", debugRole, debugBuild = false)
            assertEquals(debugRole.name, PilotRole.NONE, identity.role)
        }
        // And it never replaces the license's role there either.
        assertEquals(PilotRole.REP, PilotIdentity.resolve("rep", owner, owner, null, PilotDebugRole.MANAGER, debugBuild = false).role)
    }

    @Test
    fun `the test rep is a second author on the same phone`() {
        val identity = PilotIdentity.resolve(null, owner, owner, "Ayoub", PilotDebugRole.TEST_REP, debugBuild = true)
        assertEquals(PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME), identity)
        assertTrue(identity.userId != owner)
    }

    @Test
    fun `the manager set by hand is the signed-in account`() {
        val identity = PilotIdentity.resolve(null, owner, owner, "  Ayoub  ", PilotDebugRole.MANAGER, debugBuild = true)
        assertEquals(PilotIdentity(PilotRole.MANAGER, owner, "Ayoub"), identity)
    }

    @Test
    fun `the license's account comes first, and another account's name is not used`() {
        assertEquals(PilotIdentity(PilotRole.REP, owner, "Ayoub"), PilotIdentity.resolve("rep", owner, owner, "Ayoub", null, true))
        assertEquals(PilotIdentity(PilotRole.REP, owner, null), PilotIdentity.resolve("rep", owner, someoneElse, "Karim", null, true))
        assertEquals(PilotIdentity(PilotRole.REP, owner, null), PilotIdentity.resolve("rep", owner, owner, "   ", null, true))
        // Signed out: the license still says who.
        assertEquals(PilotIdentity(PilotRole.REP, owner, null), PilotIdentity.resolve("rep", owner, null, null, null, true))
    }

    // --- From the phone's state ---

    @Test
    fun `a Solo phone has no role, whatever its license and account`() {
        val source = PilotIdentitySource(
            MutableStateFlow(LicenseState.Suspended(license(role = null))),
            MutableStateFlow(AccountState.SignedIn(session(owner, "Ayoub"))),
            MutableStateFlow(null),
            debugBuild = true,
        )
        assertEquals(PilotRole.NONE, source.current().role)
        assertEquals(PilotRole.NONE, PilotIdentitySource(
            MutableStateFlow(LicenseState.NoLicense()), MutableStateFlow(AccountState.SignedOut), MutableStateFlow(null), true,
        ).current().role)
    }

    @Test
    fun `the role follows the license and the choice made by hand`() = runBlocking {
        val license = MutableStateFlow<LicenseState>(LicenseState.NoLicense())
        val debugRole = MutableStateFlow<PilotDebugRole?>(null)
        val source = PilotIdentitySource(license, MutableStateFlow(AccountState.SignedIn(session(owner, "Ayoub"))), debugRole, true)

        assertEquals(PilotRole.NONE, source.identity.first().role)
        license.value = LicenseState.Suspended(license(role = "rep"))
        assertEquals(PilotIdentity(PilotRole.REP, owner, "Ayoub"), source.current())
        debugRole.value = PilotDebugRole.TEST_REP
        assertEquals(PilotIdentity.TEST_REP_ID, source.identity.first().userId)
        debugRole.value = null
        assertEquals(owner, source.current().userId)
    }

    private fun session(userId: String, name: String?) =
        AuthSession(accessToken = "a", refreshToken = "r", expiresAt = 0, userId = userId, email = null, displayName = name, provider = "email")

    private fun license(role: String?): License = License.fromClaims(claims(role), "k", "t")!!

    private fun claims(role: String?) = JsonObject().apply {
        addProperty("sub", owner)
        addProperty("org", "b")
        addProperty("dev", "d")
        addProperty("iid", "i")
        addProperty("pkg", "com.distrigo.app")
        addProperty("plan", "solo")
        add("feat", JsonArray())
        addProperty("vf", 1_000)
        addProperty("vt", 2_000)
        addProperty("gu", 3_000)
        addProperty("iat", 1_000)
        addProperty("ou", 1_500)
        addProperty("mb", 3)
        addProperty("seq", 1)
        if (role != null) addProperty("role", role)
    }
}
