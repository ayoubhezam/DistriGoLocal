package com.distrigo.app.ui.tournees

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.common.shownName
import com.distrigo.app.ui.designsystem.LocalLicense

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.geo.GeoRepository
import com.distrigo.app.data.model.Tournee
import com.distrigo.app.data.model.TourneeSecteur
import com.distrigo.app.ui.common.SearchableSelectSheet
import com.distrigo.app.ui.common.SecteurPickerSheet
import com.distrigo.app.ui.common.DsSelectorField
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import com.distrigo.app.ui.common.fieldTouchBounds
@Composable
fun TourneeFormScreen(
    tournee      : Tournee? = null,
    onBack       : () -> Unit,
    onSaved      : () -> Unit,
    viewModel    : TourneeViewModel = hiltViewModel()
) {
    val isEdit = tournee != null

    var wilayaName         by remember { mutableStateOf(tournee?.wilaya_name ?: "") }
    var communeName        by remember { mutableStateOf(tournee?.commune_name ?: "") }
    var selectedWilayaCode by remember(wilayaName) {
        mutableStateOf(GeoRepository.findWilayaByFrName(wilayaName)?.wilayaCode)
    }
    var note               by remember { mutableStateOf(tournee?.note ?: "") }

    // The tournee's own secteurs, held as the snapshot pairs that get written to tournee_secteurs.
    // Order is the order they were picked in, and is what `order_index` records on save.
    var selectedSecteurs   by remember { mutableStateOf(tournee?.secteurs ?: emptyList()) }

    var showWilayaSheet    by remember { mutableStateOf(false) }
    var showCommuneSheet   by remember { mutableStateOf(false) }
    var showSecteurSheet   by remember { mutableStateOf(false) }

    // Secteurs belong to a commune, so the picker's list follows whichever commune is chosen.
    val communeSecteurs by viewModel.secteurs.collectAsStateWithLifecycle()

    LaunchedEffect(communeName) {
        if (communeName.isNotBlank()) viewModel.loadSecteurs(communeName)
    }

    var communeError       by remember { mutableStateOf("") }
    var isSaving           by remember { mutableStateOf(false) }
    var saveError          by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (!isEdit && wilayaName.isBlank()) {
            viewModel.getDefaultWilaya()?.let { defaultWilaya ->
                wilayaName         = defaultWilaya
                selectedWilayaCode = GeoRepository.findWilayaByFrName(defaultWilaya)?.wilayaCode
            }
        }
    }

    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val communeRequired = stringResource(R.string.tournees_form_commune_required)

    fun save() {
        if (communeName.isBlank()) {
            communeError = communeRequired
            return
        }
        communeError = ""
        isSaving = true
        saveError = ""

        if (isEdit) {
            viewModel.updateTournee(
                id          = tournee!!.id,
                nom         = communeName.trim(),
                wilayaName  = wilayaName.trim().ifEmpty { null },
                communeName = communeName.trim().ifEmpty { null },
                note        = note.trim().ifEmpty { null },
                secteurs    = selectedSecteurs,
                onSuccess   = { onSaved() },
                onError     = { isSaving = false; saveError = it }
            )
        } else {
            viewModel.createTournee(
                nom         = communeName.trim(),
                wilayaName  = wilayaName.trim().ifEmpty { null },
                communeName = communeName.trim().ifEmpty { null },
                note        = note.trim().ifEmpty { null },
                secteurs    = selectedSecteurs,
                onSuccess   = { onSaved() },
                onError     = { isSaving = false; saveError = it }
            )
        }
    }

    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        DsTopAppBar(
            title   = stringResource(if (isEdit) R.string.tournees_form_edit_title else R.string.tournees_new),
            leading = DsTopBarLeading.Back(onBack)
        )

        // The screen-wide inset moved off the root so the bar can run edge to edge; the
        // scrolling body carries it instead.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(DsSpacing.lg)
        ) {

            Spacer(Modifier.height(DsSpacing.md))

            // ── Bandeau d'info ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DsColors.PrimaryLight, DsShapes.medium)
                    .padding(DsSpacing.md),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(DsSpacing.xs))
                Text(
                    stringResource(R.string.tournees_form_hint),
                    fontSize = DsTextSize.bodySmall,
                    color    = DsColors.Primary
                )
            }

            Spacer(Modifier.height(DsSpacing.md))

            // ── Wilaya ──
            DsSelectorField(
                label       = stringResource(R.string.tournees_form_wilaya_required),
                value       = wilayaName,
                placeholder = stringResource(R.string.common_select_wilaya),
                onClick     = { showWilayaSheet = true }
            )

            Spacer(Modifier.height(DsSpacing.md))

            // ── Commune ──
            DsSelectorField(
                label       = stringResource(R.string.tournees_form_commune_label),
                value       = communeName,
                placeholder = stringResource(R.string.common_select_commune),
                error       = communeError,
                onClick     = { if (selectedWilayaCode != null) showCommuneSheet = true }
            )

            Spacer(Modifier.height(DsSpacing.md))

            // ── Secteurs (optionnel) ──
            //
            // Optional and plural: one round can cover several secteurs of the same commune. The
            // field is the "add" affordance; what has been picked is shown underneath as chips that
            // remove themselves, so the whole selection is visible before the tournee is created.
            DsSelectorField(
                label       = stringResource(R.string.tournees_form_secteurs),
                value       = "",
                placeholder = when {
                    communeName.isBlank()        -> stringResource(R.string.tournees_form_choose_commune_first)
                    selectedSecteurs.isEmpty()   -> stringResource(R.string.tournees_form_select_secteurs)
                    else                         -> stringResource(R.string.tournees_form_add_secteur)
                },
                onClick     = { if (communeName.isNotBlank()) showSecteurSheet = true }
            )

            if (selectedSecteurs.isNotEmpty()) {
                Spacer(Modifier.height(DsSpacing.sm))
                SelectedSecteurChips(
                    secteurs = selectedSecteurs,
                    onRemove = { secteur ->
                        selectedSecteurs = selectedSecteurs.filterNot { it.secteurId == secteur.secteurId }
                    }
                )
            }

            Spacer(Modifier.height(DsSpacing.md))

            // ── Note ──
            DsFormField(
                label         = stringResource(R.string.common_label_note_optional),
                value         = note,
                onValueChange = { note = it },
                placeholder   = stringResource(R.string.tournees_form_note_hint),
                minLines      = 2,
                maxLines      = 3,
                imeAction     = ImeAction.Done
            )

            Spacer(Modifier.height(DsSpacing.xxl))

            if (saveError.isNotEmpty()) {
                Text(saveError, color = DsColors.Danger, fontSize = DsTextSize.bodySmall)
                Spacer(Modifier.height(DsSpacing.sm))
            }

            // ── Enregistrer ──
            Button(
                onClick  = { license.runOrExplain { save() } },
                enabled  = !isSaving,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape    = DsShapes.medium,
                colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Text(
                        stringResource(if (isEdit) R.string.ventes_edit_title else R.string.tournees_form_create),
                        fontSize   = DsTextSize.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color      = Color.White
                    )
                }
            }

            Spacer(Modifier.height(DsSpacing.lg))
        }

        // ── Sheets ──
        if (showWilayaSheet) {
            SearchableSelectSheet(
                title      = stringResource(R.string.common_select_wilaya),
                items      = GeoRepository.getWilayas(),
                itemLabel  = { "${it.wilayaCode}-${it.shownName()}" },
                onDismiss  = { showWilayaSheet = false },
                onSelect   = { wilaya ->
                    wilayaName         = wilaya.nameFr
                    selectedWilayaCode = wilaya.wilayaCode
                    communeName        = ""
                    // A secteur belongs to one commune, so a change of ground drops the selection
                    // rather than carrying a Souk Ahras secteur onto a Sédrata tournee.
                    selectedSecteurs   = emptyList()
                }
            )
        }
        if (showCommuneSheet && selectedWilayaCode != null) {
            val sortedCommunes = remember(selectedWilayaCode) {
                GeoRepository.getCommunes(selectedWilayaCode!!).sortedBy { it.id }
            }
            SearchableSelectSheet(
                title      = stringResource(R.string.common_select_commune),
                items      = sortedCommunes.mapIndexed { index, commune -> (index + 1) to commune },
                itemLabel  = { (num, commune) -> "${num.toString().padStart(2, '0')}-${commune.shownName()}" },
                onDismiss  = { showCommuneSheet = false },
                onSelect   = { (_, commune) ->
                    communeName      = commune.nameFr
                    selectedSecteurs = emptyList()
                }
            )
        }
        if (showSecteurSheet) {
            SecteurPickerSheet(
                communeName = communeName,
                wilayaName  = wilayaName,
                secteurs    = communeSecteurs,
                // Non-null puts the sheet in multi-select mode: checkboxes, and it stays open.
                selectedIds = selectedSecteurs.map { it.secteurId }.toSet(),
                onDismiss   = { showSecteurSheet = false },
                onSelect    = { secteur ->
                    val already = selectedSecteurs.any { it.secteurId == secteur.id }
                    selectedSecteurs =
                        if (already) selectedSecteurs.filterNot { it.secteurId == secteur.id }
                        else selectedSecteurs + TourneeSecteur(secteurId = secteur.id, nom = secteur.nom)
                },
                onAddNew    = { nom ->
                    viewModel.createSecteur(
                        nom         = nom,
                        communeName = communeName,
                        wilayaName  = wilayaName.ifEmpty { null },
                        // A secteur created from here is one the user means to use, so it joins the
                        // selection straight away instead of asking them to tick it afterwards.
                        onSuccess   = { secteur ->
                            if (selectedSecteurs.none { it.secteurId == secteur.id }) {
                                selectedSecteurs = selectedSecteurs + TourneeSecteur(secteur.id, secteur.nom)
                            }
                        },
                        onError     = { }
                    )
                }
            )
        }
    }
}

/**
 * The picked secteurs, each removable on its own.
 *
 * A [FlowRow] rather than a [Row]: secteur names are free text, and four of them would otherwise
 * run off the edge of the screen with no way to reach the later ones.
 *
 * The whole chip removes, not just the ×. Hanging the click on a 16dp icon would be a target a
 * third the width of a fingertip; the chip is 36dp tall and as wide as its name, and the × stays
 * as the affordance that says what tapping it does. An [IconButton], which is how the rest of the
 * app reaches 48dp, is 48dp square and would be taller than the chip it sits in.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedSecteurChips(
    secteurs : List<TourneeSecteur>,
    onRemove : (TourneeSecteur) -> Unit
) {
    FlowRow(
        modifier              = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs),
        verticalArrangement   = Arrangement.spacedBy(DsSpacing.xs)
    ) {
        secteurs.forEach { secteur ->
            Row(
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clip(DsShapes.pill)
                    .background(DsColors.PrimaryLight)
                    .clickable { onRemove(secteur) }
                    .padding(start = DsSpacing.sm, end = DsSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    secteur.nom,
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.Primary
                )
                Spacer(Modifier.width(DsSpacing.xs))
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.common_cd_remove_named, secteur.nom),
                    tint     = DsColors.Primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}



@Composable
private fun DsFormField(
    label         : String,
    value         : String,
    onValueChange : (String) -> Unit,
    error         : String = "",
    placeholder   : String = "",
    keyboardType  : KeyboardType = KeyboardType.Text,
    minLines      : Int = 1,
    maxLines      : Int = 1,
    imeAction     : ImeAction = ImeAction.Next
) {
    Column {
        Text(
            label,
            fontSize = DsTextSize.bodySmall,
            color    = DsColors.TextSecondary,
            modifier = Modifier.padding(bottom = DsSpacing.xs)
        )
        OutlinedTextField(
            value           = value,
            onValueChange   = onValueChange,
            placeholder     = { Text(placeholder, fontSize = DsTextSize.body) },
            singleLine      = minLines == 1 && maxLines == 1,
            minLines        = minLines,
            maxLines        = maxLines,
            isError         = error.isNotEmpty(),
            modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
            shape           = DsShapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            colors = dsTextFieldColors(
                unfocusedBorderColor = DsColors.Border,
                focusedBorderColor   = DsColors.Primary,
                errorBorderColor     = DsColors.Danger
            )
        )
        if (error.isNotEmpty()) {
            Text(
                error,
                fontSize = DsTextSize.caption,
                color    = DsColors.Danger,
                modifier = Modifier.padding(start = DsSpacing.xs, top = 2.dp)
            )
        }
    }
}