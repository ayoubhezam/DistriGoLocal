package com.distrigo.app.data.pilot

import org.junit.Assert.assertEquals
import org.junit.Test

/** One open tournée per rep (docs/p1_plan.md P1.3). */
class OpenTourneeScopeTest {

    private val rep = PilotIdentity(PilotRole.REP, "rep-1", "Karim")
    private val manager = PilotIdentity(PilotRole.MANAGER, "mgr-1", "Gérant")

    @Test
    fun withNoRoleEveryOpenTourneeCountsAsToday() {
        assertEquals(OpenTourneeScope.ALL, OpenTourneeScope.mine(PilotIdentity.NONE))
        assertEquals(OpenTourneeScope.ALL, OpenTourneeScope.withTourneeOf(PilotIdentity.NONE, "rep-1"))
        assertEquals(OpenTourneeScope.ALL, OpenTourneeScope.mine(PilotIdentity(PilotRole.NONE, "user-1", "Ali")))
    }

    @Test
    fun aRepsOwnAreTheirsOnly() {
        assertEquals(OpenTourneeScope(all = false, repId = "rep-1", unassigned = false), OpenTourneeScope.mine(rep))
        assertEquals(OpenTourneeScope.mine(rep), OpenTourneeScope.withTourneeOf(rep, "rep-1"))
    }

    @Test
    fun aManagersOwnIncludeTheTourneesFromBeforeThePilot() {
        val own = OpenTourneeScope(all = false, repId = "mgr-1", unassigned = true)
        assertEquals(own, OpenTourneeScope.mine(manager))
        assertEquals(own, OpenTourneeScope.withTourneeOf(manager, "mgr-1"))
        assertEquals(own, OpenTourneeScope.withTourneeOf(manager, null))
    }

    @Test
    fun anotherRepsTourneeCountsWithThatRepsOnly() {
        val theirs = OpenTourneeScope(all = false, repId = "rep-2", unassigned = false)
        assertEquals(theirs, OpenTourneeScope.withTourneeOf(manager, "rep-2"))
        assertEquals(theirs, OpenTourneeScope.withTourneeOf(rep, "rep-2"))
        // A rep reopening a tournée from before the pilot: it counts with the others that have no rep
        assertEquals(OpenTourneeScope(all = false, repId = null, unassigned = true), OpenTourneeScope.withTourneeOf(rep, null))
    }
}
