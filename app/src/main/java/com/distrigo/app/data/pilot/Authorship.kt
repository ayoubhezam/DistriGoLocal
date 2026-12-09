package com.distrigo.app.data.pilot

/**
 * Who a document is recorded by, and for which rep: the v73 columns `created_by` and `rep_id`, and the name stored in
 * `user_name` (docs/p1_plan.md P1.2).
 *
 * With no role (every Solo license) everything is as before v73: both columns null, and the name the caller gives.
 *
 * `rep_id` is the rep whose camion the document belongs to:
 * - on a rep's phone, the rep;
 * - on a manager's phone, the camion's rep when the document names one (a tournée sale: its tournée's rep), else none.
 */
data class Authorship(
    /** `created_by`: the account that recorded the document. */
    val createdBy: String?,
    /** `rep_id`: the rep the document counts for. */
    val repId: String?,
    /** `user_name` (« Effectué par »): the account's name with a role, the caller's otherwise. */
    val userName: String?,
) {
    companion object {
        /** Nothing recorded: what every write stored before v73. */
        fun none(userName: String?) = Authorship(createdBy = null, repId = null, userName = userName)

        /**
         * A document that may count for a rep.
         *
         * @param forCamion whether it belongs to a camion: a tournée sale, an encaissement, a return into the camion.
         *   A dépôt sale or a return into the dépôt counts for no rep.
         * @param camionRep the rep the document already names, if any: a tournée sale's tournée's rep.
         * @param userName the name the caller gives, kept when there is no role or the account has no name.
         */
        fun of(identity: PilotIdentity, forCamion: Boolean, camionRep: String? = null, userName: String? = null): Authorship {
            if (!identity.hasRole) return none(userName)
            val ownRep = identity.userId.takeIf { identity.role == PilotRole.REP }
            return Authorship(
                createdBy = identity.userId,
                repId = if (forCamion) ownRep ?: camionRep else null,
                userName = identity.displayName ?: userName,
            )
        }

        /**
         * A tournée: whoever opens it drives it, so it is theirs, a manager's too (P1.3 counts one open tournée per
         * rep). P6 lets the manager open one for a rep.
         */
        fun ofTournee(identity: PilotIdentity): Authorship =
            if (!identity.hasRole) none(null)
            else Authorship(createdBy = identity.userId, repId = identity.userId, userName = identity.displayName)

        /** A chargement: by its author; its rep waits for P6's camion picker (decision 3). */
        fun ofChargement(identity: PilotIdentity, userName: String? = null): Authorship =
            if (!identity.hasRole) none(userName)
            else Authorship(createdBy = identity.userId, repId = null, userName = identity.displayName ?: userName)
    }
}
