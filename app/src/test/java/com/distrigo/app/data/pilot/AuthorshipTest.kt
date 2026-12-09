package com.distrigo.app.data.pilot

import org.junit.Assert.assertEquals
import org.junit.Test

/** Who a document is recorded by, and for which rep (docs/p1_plan.md P1.2). */
class AuthorshipTest {

    private val rep = PilotIdentity(PilotRole.REP, "rep-1", "Karim")
    private val manager = PilotIdentity(PilotRole.MANAGER, "mgr-1", "Gérant")

    @Test
    fun withNoRoleNothingIsRecordedAndTheCallersNameStays() {
        val none = Authorship(null, null, "Caissier")
        assertEquals(none, Authorship.of(PilotIdentity.NONE, forCamion = true, camionRep = "rep-9", userName = "Caissier"))
        assertEquals(none, Authorship.ofChargement(PilotIdentity.NONE, "Caissier"))
        assertEquals(Authorship(null, null, null), Authorship.ofTournee(PilotIdentity.NONE))
        // A signed-in account without a role records nothing either
        assertEquals(none, Authorship.of(PilotIdentity(PilotRole.NONE, "user-1", "Ali"), forCamion = true, userName = "Caissier"))
    }

    @Test
    fun aRepRecordsForThemselvesOnTheCamionOnly() {
        assertEquals(Authorship("rep-1", "rep-1", "Karim"), Authorship.of(rep, forCamion = true, userName = ""))
        // The rep's own camion, even when the document names another rep
        assertEquals(Authorship("rep-1", "rep-1", "Karim"), Authorship.of(rep, forCamion = true, camionRep = "rep-9"))
        assertEquals(Authorship("rep-1", null, "Karim"), Authorship.of(rep, forCamion = false, camionRep = "rep-9"))
    }

    @Test
    fun aManagerRecordsForTheCamionsRepWhenThereIsOne() {
        assertEquals(Authorship("mgr-1", "rep-9", "Gérant"), Authorship.of(manager, forCamion = true, camionRep = "rep-9"))
        assertEquals(Authorship("mgr-1", null, "Gérant"), Authorship.of(manager, forCamion = true))
        assertEquals(Authorship("mgr-1", null, "Gérant"), Authorship.of(manager, forCamion = false, camionRep = "rep-9"))
    }

    @Test
    fun aTourneeIsItsOpenersAndAChargementNobodys() {
        assertEquals(Authorship("rep-1", "rep-1", "Karim"), Authorship.ofTournee(rep))
        assertEquals(Authorship("mgr-1", "mgr-1", "Gérant"), Authorship.ofTournee(manager))
        assertEquals(Authorship("mgr-1", null, "Gérant"), Authorship.ofChargement(manager, ""))
    }

    @Test
    fun anAccountWithoutANameKeepsTheCallersName() {
        val nameless = PilotIdentity(PilotRole.MANAGER, "mgr-1", null)
        assertEquals(Authorship("mgr-1", null, "Caissier"), Authorship.of(nameless, forCamion = false, userName = "Caissier"))
        assertEquals(Authorship("mgr-1", null, "Caissier"), Authorship.ofChargement(nameless, "Caissier"))
    }
}
