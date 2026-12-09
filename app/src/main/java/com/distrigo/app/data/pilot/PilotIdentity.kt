package com.distrigo.app.data.pilot

/**
 * This phone's place in the Business pilot (docs/sync_plan.md §12, docs/p1_plan.md P1.1).
 *
 * Everything the pilot adds acts only when the role is not [NONE]. Every Solo license has no role, so a Solo phone
 * keeps working exactly as before.
 */
enum class PilotRole {
    /** No role: every Solo license. Nothing the pilot adds is switched on. */
    NONE,

    /** The manager's phone, the central device (§12.2, rule 2). The owner is a manager who also holds the account. */
    MANAGER,

    /** A rep's phone: sells from their own camion. */
    REP;

    companion object {
        /**
         * The role a license's `role` claim gives (D1): `owner` and `manager` are a manager, `rep` is a rep. Anything
         * else, a supervisor included (not in the pilot), and no claim at all, is no role.
         */
        fun fromClaim(claim: String?): PilotRole = when (claim) {
            "owner", "manager" -> MANAGER
            "rep" -> REP
            else -> NONE
        }
    }
}

/** The role set by hand in a debug build (PilotDebugCard): until P3 puts the role in the license, the only way to get one. */
enum class PilotDebugRole {
    /** A manager, as the signed-in account. */
    MANAGER,

    /** A rep, as « Vendeur test »: a second author on the same phone, so locks can be tried (P1.6). */
    TEST_REP,
}

/** Who records on this phone: the role, and the account the documents are recorded by. */
data class PilotIdentity(
    val role: PilotRole,
    /** The account's Supabase user id: what `created_by` and `rep_id` hold (v73). Null when nobody is signed in. */
    val userId: String?,
    /** The account's name, for `user_name` (« Effectué par »). Null when the account has none. */
    val displayName: String?,
) {
    /** Whether anything the pilot adds is switched on. */
    val hasRole: Boolean get() = role != PilotRole.NONE

    companion object {
        /** No role and no account: a phone that records as before v73. What a repository assumes when given nothing. */
        val NONE = PilotIdentity(PilotRole.NONE, userId = null, displayName = null)

        /**
         * The fake account « Vendeur test » records under. A fixed, well-formed UUID that no real account has; debug
         * builds only, and nothing is sent anywhere before P4.
         */
        const val TEST_REP_ID = "00000000-0000-4000-8000-00000000d0e1"

        /** Stored in `user_name` like any name, so it stays as written whatever the language. */
        const val TEST_REP_NAME = "Vendeur test"

        /**
         * The identity from what the phone holds.
         *
         * The role is the signed license's: it cannot be edited on the phone. A debug build may override it by hand;
         * any other build ignores the override, whatever it finds stored.
         *
         * @param licenseRole the license's `role` claim, null when there is no license or no claim.
         * @param licenseUserId the license's account (`sub`): signed, so preferred to the session's.
         * @param sessionUserId the account signed in, if any.
         * @param sessionName that account's name.
         */
        fun resolve(
            licenseRole: String?,
            licenseUserId: String?,
            sessionUserId: String?,
            sessionName: String?,
            debugRole: PilotDebugRole?,
            debugBuild: Boolean,
        ): PilotIdentity {
            val accountId = licenseUserId ?: sessionUserId
            // The session's name only when it is the license's account.
            val accountName = sessionName?.trim()?.takeIf { it.isNotEmpty() && (licenseUserId == null || licenseUserId == sessionUserId) }
            return when (debugRole.takeIf { debugBuild }) {
                PilotDebugRole.MANAGER -> PilotIdentity(PilotRole.MANAGER, accountId, accountName)
                PilotDebugRole.TEST_REP -> PilotIdentity(PilotRole.REP, TEST_REP_ID, TEST_REP_NAME)
                null -> PilotIdentity(PilotRole.fromClaim(licenseRole), accountId, accountName)
            }
        }
    }
}
