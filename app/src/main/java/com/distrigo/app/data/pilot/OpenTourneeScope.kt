package com.distrigo.app.data.pilot

/**
 * Which open tournées count together under « one open tournée at a time » (docs/p1_plan.md P1.3).
 *
 * With no role (every Solo license) the rule is today's: the camion is one, so any open tournée counts ([ALL]).
 * With a role, each rep has a camion: the rule holds per rep, `tournees.rep_id`. A tournée with no rep, recorded
 * before the pilot, is the business's, so it counts with the manager's own.
 */
data class OpenTourneeScope(
    /** Every open tournée counts, whoever's: today's rule. */
    val all: Boolean,
    /** The rep whose open tournées count. */
    val repId: String?,
    /** Whether tournées with no rep count too. */
    val unassigned: Boolean,
) {
    companion object {
        val ALL = OpenTourneeScope(all = true, repId = null, unassigned = true)

        /** The open tournées that are this phone's own: the banner, the Dashboard, a new tournée's check. */
        fun mine(identity: PilotIdentity): OpenTourneeScope = when {
            !identity.hasRole -> ALL
            identity.role == PilotRole.MANAGER -> OpenTourneeScope(all = false, repId = identity.userId, unassigned = true)
            else -> OpenTourneeScope(all = false, repId = identity.userId, unassigned = false)
        }

        /** The open tournées that count with an existing tournée of rep [tourneeRep]: the check when it is reopened. */
        fun withTourneeOf(identity: PilotIdentity, tourneeRep: String?): OpenTourneeScope = when {
            !identity.hasRole -> ALL
            tourneeRep == null || tourneeRep == identity.userId ->
                if (identity.role == PilotRole.MANAGER) mine(identity)
                else OpenTourneeScope(all = false, repId = tourneeRep, unassigned = tourneeRep == null)
            else -> OpenTourneeScope(all = false, repId = tourneeRep, unassigned = false)
        }
    }
}
