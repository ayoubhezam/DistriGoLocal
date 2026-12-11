package com.distrigo.app.data.pilot

import com.distrigo.app.data.auth.AccountState
import com.distrigo.app.data.license.LicenseState
import com.distrigo.app.data.maintenance.Housekeeping
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who may edit or delete a document on this phone (docs/p1_plan.md P1.6), and when tombstones are pruned. */
class DocumentLockTest {

    private val managerId = "11111111-2222-4333-8444-555555555555"
    private val manager = PilotIdentity(PilotRole.MANAGER, managerId, "Gérant")
    private val rep = PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME)
    private val otherRep = "99999999-0000-4000-8000-000000000099"

    @Test
    fun withNoRoleNothingIsLockedWhoeverRecordedIt() {
        for (author in listOf(null, managerId, PilotIdentity.TEST_REP_ID, otherRep)) {
            assertNull(author, DocumentLock.reason(PilotIdentity.NONE, author))
        }
    }

    @Test
    fun itsAuthorChangesItAndNobodyElse() {
        assertNull(DocumentLock.reason(rep, PilotIdentity.TEST_REP_ID))
        assertNull(DocumentLock.reason(manager, managerId))
        // The manager may not change a rep's bon, nor a rep the manager's or another rep's (rule 1, PD5)
        assertEquals(LockReason.OTHER_AUTHOR, DocumentLock.reason(manager, PilotIdentity.TEST_REP_ID))
        assertEquals(LockReason.OTHER_AUTHOR, DocumentLock.reason(rep, managerId))
        assertEquals(LockReason.OTHER_AUTHOR, DocumentLock.reason(rep, otherRep))
    }

    @Test
    fun aDocumentFromBeforeThePilotIsTheBusinesssTheManagersToChange() {
        assertNull(DocumentLock.reason(manager, null))
        assertEquals(LockReason.BUSINESS, DocumentLock.reason(rep, null))
    }

    @Test
    fun aPhoneWithARoleButNoAccountYetChangesOnlyTheBusinesssAsManager() {
        val signedOutManager = PilotIdentity(PilotRole.MANAGER, null, null)
        assertNull(DocumentLock.reason(signedOutManager, null))
        assertEquals(LockReason.OTHER_AUTHOR, DocumentLock.reason(signedOutManager, managerId))
    }

    @Test
    fun tombstonesArePrunedByAgeOnlyWhenThePhoneHasNoRole() {
        assertTrue(Housekeeping.prunesTombstones(PilotRole.NONE))
        assertFalse(Housekeeping.prunesTombstones(PilotRole.REP))
        assertFalse(Housekeeping.prunesTombstones(PilotRole.MANAGER))
        // At launch, before the license is read: kept, in case this is a rep's phone
        assertFalse(Housekeeping.prunesTombstones(null))
    }

    @Test
    fun theRoleIsUnknownWhileTheLicenseIsReadUnlessADebugRoleIsSet() {
        val license = MutableStateFlow<LicenseState>(LicenseState.Unchecked)
        val debug = MutableStateFlow<PilotDebugRole?>(null)
        val source = PilotIdentitySource(license, MutableStateFlow(AccountState.SignedOut), debug, debugBuild = true)
        assertNull(source.knownRole())

        license.value = LicenseState.NoLicense()
        assertEquals(PilotRole.NONE, source.knownRole())

        license.value = LicenseState.Unchecked
        debug.value = PilotDebugRole.TEST_REP
        assertEquals(PilotRole.REP, source.knownRole())

        // A release build ignores the debug role: unknown again until the license is read
        val release = PilotIdentitySource(license, MutableStateFlow(AccountState.SignedOut), debug, debugBuild = false)
        assertNull(release.knownRole())
    }
}
