package com.distrigo.app.data.pilot

import com.distrigo.app.data.auth.AccountState
import com.distrigo.app.data.license.LicenseState
import com.distrigo.app.data.license.heldLicense
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * The phone's [PilotIdentity], from the license, the signed-in account and, in a debug build, the role set by hand.
 *
 * Read [current] at the moment of a write: it is cheap, and always what the license says now.
 */
class PilotIdentitySource(
    private val license: StateFlow<LicenseState>,
    private val account: StateFlow<AccountState>,
    /** The role set by hand ([PilotDebugStore.role]); only a debug build reads it. */
    private val debugRole: StateFlow<PilotDebugRole?>,
    private val debugBuild: Boolean,
) {
    /** The identity now. */
    fun current(): PilotIdentity = resolve(license.value, account.value, debugRole.value)

    /** The identity, each time it changes: for screens. */
    val identity: Flow<PilotIdentity> =
        combine(license, account, debugRole) { l, a, d -> resolve(l, a, d) }.distinctUntilChanged()

    private fun resolve(license: LicenseState, account: AccountState, debugRole: PilotDebugRole?): PilotIdentity {
        val held = license.heldLicense
        val session = (account as? AccountState.SignedIn)?.session
        return PilotIdentity.resolve(
            licenseRole = held?.role,
            licenseUserId = held?.userId,
            sessionUserId = session?.userId,
            sessionName = session?.displayName,
            debugRole = debugRole,
            debugBuild = debugBuild,
        )
    }
}
