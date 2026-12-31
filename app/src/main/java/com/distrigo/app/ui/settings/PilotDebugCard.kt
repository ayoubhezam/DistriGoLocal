package com.distrigo.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.R
import com.distrigo.app.data.auth.Backend
import com.distrigo.app.data.pilot.PilotDebugRole
import com.distrigo.app.data.pilot.PilotDebugStore
import com.distrigo.app.data.pilot.PilotIdentity
import com.distrigo.app.data.pilot.PilotIdentitySource
import com.distrigo.app.data.pilot.PilotRole
import com.distrigo.app.ui.common.ltrIsolate
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The pilot role set by hand, and the identity in force. Debug builds only — see [PilotDebugCard]. */
@HiltViewModel
class PilotDebugViewModel @Inject constructor(
    private val store: PilotDebugStore,
    source: PilotIdentitySource,
) : ViewModel() {

    val choice: StateFlow<PilotDebugRole?> = store.role

    val identity: StateFlow<PilotIdentity> =
        source.identity.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), source.current())

    fun choose(role: PilotDebugRole?) = store.set(role)
}

/**
 * The Business pilot's role, set by hand, shown in Paramètres **only in debug builds** (docs/p1_plan.md P1.1).
 *
 * Until P3 puts the role in the license, this is how a phone plays the manager or « Vendeur test ». « Aucun » sets
 * nothing: the license decides, and no license has a role yet.
 */
@Composable
fun PilotDebugCard(viewModel: PilotDebugViewModel = hiltViewModel()) {
    val choice by viewModel.choice.collectAsStateWithLifecycle()
    val identity by viewModel.identity.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.DangerLight)
            .padding(DsSpacing.lg),
    ) {
        Text(stringResource(R.string.pilot_debug_title), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.Danger)
        Text(stringResource(R.string.pilot_debug_body), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        Spacer(Modifier.height(DsSpacing.xs))
        // Which server this build talks to (docs/p3_plan.md P3.1), so no walk takes the test server for live
        val backend = Backend.APP
        Text(
            if (backend.isTestServer) stringResource(R.string.pilot_debug_server_test, ltrIsolate(backend.projectRef()))
            else stringResource(R.string.pilot_debug_server_live),
            fontSize = DsTextSize.caption,
            fontWeight = FontWeight.SemiBold,
            color = if (backend.isTestServer) DsColors.Danger else DsColors.TextSecondary,
        )
        Spacer(Modifier.height(DsSpacing.sm))
        listOf(
            null to R.string.pilot_role_none,
            PilotDebugRole.MANAGER to R.string.pilot_role_manager,
            PilotDebugRole.TEST_REP to R.string.pilot_role_test_rep,
        ).forEach { (role, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DsShapes.medium)
                    .clickable { viewModel.choose(role) }
                    .padding(vertical = DsSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = role == choice, onClick = null)
                Spacer(Modifier.width(DsSpacing.sm))
                Text(
                    stringResource(label),
                    fontSize = DsTextSize.body,
                    fontWeight = if (role == choice) FontWeight.SemiBold else FontWeight.Normal,
                    color = DsColors.TextPrimary,
                )
            }
        }
        Spacer(Modifier.height(DsSpacing.xs))
        val roleLabel = stringResource(
            when (identity.role) {
                PilotRole.NONE -> R.string.pilot_role_none
                PilotRole.MANAGER -> R.string.pilot_role_manager
                PilotRole.REP -> R.string.pilot_role_rep
            }
        )
        Text(
            stringResource(R.string.pilot_debug_in_force, roleLabel, identity.displayName ?: "—"),
            fontSize = DsTextSize.caption,
            color = DsColors.TextSecondary,
        )
    }
}

/** The project's id, as Studio names it: the first label of its address. */
private fun Backend.projectRef(): String = url.removePrefix("https://").substringBefore('.')

/**
 * « Serveur de test » over the welcome screen of a debug build pointed at staging (docs/p3_plan.md P3.1): an account
 * made there is staging's, and the walk sees so before making one. Nothing in any other build.
 */
@Composable
fun TestServerBadge(modifier: Modifier = Modifier) {
    if (!Backend.APP.isTestServer) return
    Text(
        stringResource(R.string.pilot_test_server_badge),
        modifier = modifier
            .clip(DsShapes.pill)
            .background(DsColors.DangerDark)
            .padding(horizontal = DsSpacing.sm, vertical = DsSpacing.xs),
        fontSize = DsTextSize.caption,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        maxLines = 1,
    )
}
