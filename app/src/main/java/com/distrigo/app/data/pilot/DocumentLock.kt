package com.distrigo.app.data.pilot

import androidx.annotation.StringRes
import com.distrigo.app.R

/** Why a document can't be edited or deleted on this phone (docs/p1_plan.md P1.6). */
enum class LockReason(@StringRes val note: Int, @StringRes private val tourneeNote: Int) {
    /** Recorded by another account: only its author changes it (rule 1, PD5). */
    OTHER_AUTHOR(R.string.pilot_locked_other_author, R.string.pilot_locked_tournee_other_author),

    /** Recorded before the pilot (no author): the business's, so the manager's to change, not a rep's. */
    BUSINESS(R.string.pilot_locked_business, R.string.pilot_locked_tournee_business);

    /** The note for [kind]: a tournée's also says it is not sold in, closed or reopened here. */
    @StringRes
    fun noteFor(kind: LockedDocument?): Int = if (kind == LockedDocument.TOURNEE) tourneeNote else note
}

/** The documents P1.6 locks, each with its author in `created_by`. */
enum class LockedDocument { VENTE, ENCAISSEMENT, TOURNEE, RETOUR }

/**
 * Who may edit or delete a document on this phone (docs/p1_plan.md P1.6; sync plan §12.2 rule 1 and PD5): its author.
 * « Once sent » joins the rule in P4.
 *
 * Two layers, as for stock: the screens read this to hide « Modifier » and « Supprimer » and say why; the repositories
 * read it again and refuse the write.
 */
object DocumentLock {
    /** Why [identity] may not change a document recorded by [createdBy]; null when it may. */
    fun reason(identity: PilotIdentity, createdBy: String?): LockReason? = when {
        // No role: every Solo phone, and « Aucun » in a debug build: nothing is locked
        identity.role == PilotRole.NONE -> null
        // From before v73: the business's own, the manager's to change
        createdBy == null -> if (identity.role == PilotRole.MANAGER) null else LockReason.BUSINESS
        createdBy == identity.userId -> null
        else -> LockReason.OTHER_AUTHOR
    }
}
