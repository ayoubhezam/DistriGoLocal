package com.distrigo.app.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.distrigo.app.data.pilot.LockReason
import com.distrigo.app.data.pilot.LockedDocument
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize

/**
 * A document this phone may not change (docs/p1_plan.md P1.6): read once for [key] through [lookup], the view model's
 * `lockOf`. Null while it is read, and for every document of a phone with no role.
 */
@Composable
fun rememberDocumentLock(key: Any?, lookup: suspend () -> LockReason?): LockReason? =
    produceState<LockReason?>(null, key) { value = if (key == null) null else lookup() }.value

/** Why « Modifier » and « Supprimer » are not offered, where they would be; [kind] TOURNEE for a tournée's own note. */
@Composable
fun DocumentLockNote(reason: LockReason, modifier: Modifier = Modifier, kind: LockedDocument? = null) =
    DocumentLockNote(reason.noteFor(kind), modifier)

/** Why something is not offered here, with the lock. */
@Composable
fun DocumentLockNote(@StringRes note: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(vertical = DsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
    ) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(18.dp))
        Text(stringResource(note), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
    }
}
