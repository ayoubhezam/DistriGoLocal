package com.distrigo.app.ui.tournees

import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.core.format.percentText
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.distrigo.app.ui.common.FitText
import androidx.compose.ui.graphics.vector.ImageVector
import com.distrigo.app.ui.designsystem.DsFabSize
import com.distrigo.app.ui.designsystem.DsFab
import com.distrigo.app.ui.designsystem.LocalLicense

import kotlinx.coroutines.launch
import com.distrigo.app.ui.common.showUndo
import com.distrigo.app.data.model.numberLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.Tournee
import com.distrigo.app.data.model.Vente
import com.distrigo.app.data.model.locationLabel
import com.distrigo.app.ui.common.bidiIsolate
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.purchases.CornerRibbon
import com.distrigo.app.ui.purchases.formatOrderDate
import com.distrigo.app.ui.purchases.formatOrderTime
import com.distrigo.app.ui.ventes.VenteViewModel
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.filled.GridView
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsTopBarSize
import com.distrigo.app.ui.designsystem.DsTopBarRootActions
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.avatarColor
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsSelectorField
import com.distrigo.app.ui.common.SearchableSelectList
import com.distrigo.app.ui.common.FilterSheet
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.platform.LocalContext
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource

// ═══ LEVEL 1 — Tournées list (Navigation Compose destination: Screen.TourneesHome) ═══
@Composable
fun TourneesScreen(
    viewModel      : TourneeViewModel = hiltViewModel(),
    modifier       : Modifier = Modifier,
    onBack         : (() -> Unit)? = null,
    /** Set when the screen is a bottom tab's root: the menu, then the global controls, as the other tabs. */
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},
    onAddTournee   : () -> Unit = {},
    onTourneeClick : (Int) -> Unit = {},
) {
    val tournees     by viewModel.tournees.collectAsStateWithLifecycle()
    val isLoading    by viewModel.isLoading.collectAsStateWithLifecycle()
    val error        by viewModel.error.collectAsStateWithLifecycle()
    val openTournee  by viewModel.openTournee.collectAsStateWithLifecycle()
    val context      = LocalContext.current

    // Each time the list is shown — back from a tournée, back on the tab, from the Dashboard — its figures afresh:
    // what changes them (a visit, a sale) happens on other screens
    LaunchedEffect(Unit) {
        viewModel.loadOpenTournee()
        viewModel.refreshTournees()
    }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        // ── Header ──
        // The « Tournées » tab's root: the menu and the global controls. Opened on a tournée (a
        // drill-down), a back arrow instead.
        DsTopAppBar(
            title   = stringResource(R.string.tournees_title),
            licenseBanner = true,
            leading = onBack?.let { DsTopBarLeading.Back(it) } ?: onOpenMenu?.let { DsTopBarLeading.Menu(it) } ?: DsTopBarLeading.None,
            size    = DsTopBarSize.Large
        ) {
            if (onOpenMenu != null) {
                DsTopBarRootActions(onNotificationsClick = onNotificationsClick, onProfileClick = onProfileClick)
            }
        }

        // ── Open Tournée Banner ──
        openTournee?.let { open ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg)
                    .padding(bottom = DsSpacing.md)
                    .clip(DsShapes.large)
                    .background(DsColors.PrimaryLight)
                    .clickable { onTourneeClick(open.id) }
                    .padding(DsSpacing.lg),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
            ) {
                Icon(Icons.Default.LocalShipping, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(28.dp))
                Column {
                    Text(stringResource(R.string.tournees_open_banner, open.nom), fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = DsColors.Primary)
                    Text(stringResource(R.string.tournees_tap_to_continue), fontSize = DsTextSize.caption, color = DsColors.Primary)
                }
            }
        }

        // ── How many ──
        //
        // The list used to open on Toutes / En cours / Clôturées chips. Only one tournée is open at a
        // time and the banner above already pins it, every card carries its own status badge, and
        // "Clôturées" was the list minus that one — so the chips filtered nothing a glance didn't
        // already show. The count replaces them. A filter worth having here would narrow by period
        // or secteur, which is a feature of its own rather than a cleanup.
        if (!isLoading && error == null && tournees.isNotEmpty()) {
            Text(
                pluralStringResource(R.plurals.tournees_count, tournees.size, tournees.size),
                fontSize = DsTextSize.caption,
                color    = DsColors.TextSecondary,
                modifier = Modifier.padding(horizontal = DsSpacing.lg).padding(bottom = DsSpacing.sm)
            )
        }

        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DsColors.Primary)
                }
            }
            error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(error ?: "", color = DsColors.Danger)
                }
            }
            tournees.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // No search on this list: empty is always really empty
                    com.distrigo.app.ui.common.EmptyState(
                        illustration = R.drawable.empty_tournees,
                        title        = stringResource(R.string.tournees_empty),
                        hint         = stringResource(R.string.empty_hint_tournees),
                    )
                }
            }
            else -> {
                val tourneesListState = rememberLazyListState()
                ScrollToTopBox(tourneesListState, Modifier.fillMaxSize(), ScrollTopClearance.BottomBar) {
                LazyColumn(
                    state = tourneesListState,
                    // The last card clears the bottom bar and the « + » over it
                    contentPadding      = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.fabBottomClearance + DsFabSize),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    items(tournees, key = { it.id }) { tournee ->
                        TourneeCard(
                            tournee = tournee,
                            onClick = { onTourneeClick(tournee.id) },
                        )
                    }
                }
                }
            }
        }
    }

    // « Nouvelle tournée », at the bottom right as the other lists' « + »
    DsFab(
        contentDescription = stringResource(R.string.tournees_new),
        // Only one tournée is open at a time (the repository refuses a second): said here,
        // before a whole form is filled in for nothing.
        onClick            = {
            val open = openTournee
            if (open != null) {
                // Short on purpose: a toast shows two lines and cuts the rest.
                toast(context, context.getString(R.string.tournees_close_first, open.nom))
            } else {
                onAddTournee()
            }
        },
        modifier           = Modifier.align(Alignment.BottomEnd).padding(end = DsSpacing.lg, bottom = DsSpacing.fabBottomClearance)
    )
    }
}

// ═══ LEVEL 2 — Tournée detail (Navigation Compose destination: Screen.TourneesDetail) ═══
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TourneeDetailScreen(
    tourneeId              : Int,
    viewModel              : TourneeViewModel = hiltViewModel(),
    modifier                : Modifier = Modifier,
    venteViewModel          : VenteViewModel = hiltViewModel(),
    productViewModel        : com.distrigo.app.ui.products.ProductViewModel = hiltViewModel(),
    onBack                  : () -> Unit = {},
    onEditTournee           : (Tournee) -> Unit = {},
    onAddClients            : () -> Unit = {},
    /** A sale for a client of the round — its id and, for step 02's first frame, its name. */
    onCreateVente           : (Int?, String?) -> Unit = { _, _ -> },
    onOpenVente             : (Vente) -> Unit = {},
    onOpenBrouillons        : () -> Unit = {},
    /** « Aller au chargement », on an empty truck. No default, as in TourneesNavHost: a caller that forgot it left a dead button. */
    onNavigateToChargement  : () -> Unit,
    /** « Carte de la tournée ». */
    onOpenMap               : () -> Unit = {}
) {
    val tournee by viewModel.selectedTournee.collectAsStateWithLifecycle()
    val current = tournee
    val tourneeClients by viewModel.tourneeClients.collectAsStateWithLifecycle()
    // Only the total is needed, for the "empty truck" block — summed in SQL, not over a held catalogue.
    val camionStockTotal by productViewModel.camionStockTotal.collectAsStateWithLifecycle()

    LaunchedEffect(tourneeId) {
        viewModel.prepareVenteFilters(tourneeId)
        viewModel.loadTourneeDetail(tourneeId)
        viewModel.loadTourneeClients(tourneeId)
        viewModel.observeVenteDrafts(tourneeId)
    }
    val venteDrafts by viewModel.venteDrafts.collectAsStateWithLifecycle()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current

    var showCloseDialog         by remember { mutableStateOf<Tournee?>(null) }
    var showReopenDialog        by remember { mutableStateOf<Tournee?>(null) }
    var actionError             by remember { mutableStateOf("") }
    var showDeleteTourneeDialog by remember { mutableStateOf<Tournee?>(null) }
    var showTourneeMenu         by remember { mutableStateOf(false) }
    // « Statuts de visite », from the ⋮ menu now the progress bar that carried its ⓘ is gone
    var showStatusLegend        by remember { mutableStateOf(false) }
    var deleteTourneeError      by remember { mutableStateOf("") }
    var longPressVenteInTournee by remember { mutableStateOf<Vente?>(null) }
    var showDeleteVenteInTournee by remember { mutableStateOf(false) }
    var deleteVenteError        by remember { mutableStateOf("") }
    var deletingVenteInTournee  by remember { mutableStateOf(false) }
    var confirmReopenSaleClient by remember { mutableStateOf<com.distrigo.app.data.model.TourneeClientInfo?>(null) }
    var showFilterSheet         by remember { mutableStateOf(false) }
    var confirmRemoveClient     by remember { mutableStateOf<com.distrigo.app.data.model.TourneeClientInfo?>(null) }
    var removeClientError       by remember { mutableStateOf("") }


    // ── Close Confirmation Dialog ──
    showCloseDialog?.let { tournee ->
        AlertDialog(
            onDismissRequest = { showCloseDialog = null; actionError = "" },
            title = { Text(stringResource(R.string.tournees_close_title), fontWeight = FontWeight.Bold) },
            text  = {
                Column {
                    Text(stringResource(R.string.tournees_close_body))
                    if (actionError.isNotEmpty()) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Text(actionError, color = DsColors.Danger, fontSize = DsTextSize.caption)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.closeTournee(
                            id        = tournee.id,
                            onSuccess = {
                                showCloseDialog = null
                                viewModel.loadTourneeDetail(tournee.id)
                            },
                            onError = { actionError = it }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.Danger)
                ) {
                    Text(stringResource(R.string.tournees_action_close), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCloseDialog = null; actionError = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    confirmRemoveClient?.let { info ->
        AlertDialog(
            onDismissRequest = { confirmRemoveClient = null; removeClientError = "" },
            title = { Text(stringResource(R.string.dashboard_remove_client_title), fontWeight = FontWeight.Bold) },
            text  = {
                Column {
                    Text(
                        stringResource(R.string.dashboard_remove_client_body, bidiIsolate(info.client.name))
                    )
                    if (removeClientError.isNotEmpty()) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Text(removeClientError, color = DsColors.Danger, fontSize = DsTextSize.caption)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeClientFromTournee(
                        tourneeId = tourneeId,
                        clientId  = info.client.id,
                        onSuccess = { confirmRemoveClient = null; removeClientError = "" },
                        onError   = { removeClientError = it }
                    )
                }) {
                    Text(stringResource(R.string.common_action_remove), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveClient = null; removeClientError = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    confirmReopenSaleClient?.let { info ->
        val isClosed = current?.status == "fermée"
        AlertDialog(
            onDismissRequest = { confirmReopenSaleClient = null },
            title = { Text(stringResource(if (isClosed) R.string.tournees_catchup_title else R.string.dashboard_create_sale_title)) },
            text  = {
                if (isClosed) {
                    // Correction mode: the sale joins this closed tournée, dated today and marked
                    // "Ajouté après clôture" on its list; its goods leave today's camion stock.
                    Text(
                        stringResource(R.string.tournees_catchup_body, info.client.name)
                    )
                } else {
                    Text(stringResource(R.string.dashboard_create_sale_body, info.client.name))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cid = info.client.id
                    val name = info.client.name
                    confirmReopenSaleClient = null
                    onCreateVente(cid, name)
                }) {
                    Text(stringResource(if (isClosed) R.string.common_action_continue else R.string.common_yes), color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReopenSaleClient = null }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
    showDeleteTourneeDialog?.let { target ->
        AlertDialog(
            onDismissRequest = { showDeleteTourneeDialog = null; deleteTourneeError = "" },
            title = { Text(stringResource(R.string.tournees_delete_title)) },
            text  = {
                Column {
                    Text(stringResource(R.string.tournees_delete_body, target.id))
                    if (deleteTourneeError.isNotEmpty()) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Text(deleteTourneeError, fontSize = DsTextSize.caption, color = DsColors.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteTournee(
                        id        = target.id,
                        onSuccess = {
                            showDeleteTourneeDialog = null
                            deleteTourneeError      = ""
                            onBack()
                        },
                        onError = { error -> deleteTourneeError = error }
                    )
                }) {
                    Text(stringResource(R.string.common_action_delete), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteTourneeDialog = null; deleteTourneeError = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Reopen Confirmation Dialog ──
    showReopenDialog?.let { tournee ->
        AlertDialog(
            onDismissRequest = { showReopenDialog = null; actionError = "" },
            title = { Text(stringResource(R.string.tournees_reopen_title), fontWeight = FontWeight.Bold) },
            text  = {
                Column {
                    Text(stringResource(R.string.tournees_reopen_body))
                    if (actionError.isNotEmpty()) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Text(actionError, color = DsColors.Danger, fontSize = DsTextSize.caption)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.reopenTournee(
                            id        = tournee.id,
                            onSuccess = {
                                showReopenDialog = null
                                viewModel.loadTourneeDetail(tournee.id)
                            },
                            onError = { actionError = it }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                ) {
                    Text(stringResource(R.string.tournees_action_reopen), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showReopenDialog = null; actionError = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // Swipe-to-deliver: the "Annuler" snackbar, and a scope that outlives the swiped row.
    val swipeSnackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_action_cancel)
    val swipeRes = androidx.compose.ui.platform.LocalContext.current.resources
    val swipeScope    = rememberCoroutineScope()

    Box(modifier = modifier.fillMaxSize()) {
        if (current == null || current.id != tourneeId) {
            Box(
                Modifier.fillMaxSize().background(DsColors.SurfaceMuted),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = DsColors.Primary)
            }
        } else {
            // Another account's tournée, or the business's on a rep's phone: nothing on it changes here (P1.6, rule 1)
            val tourneeLock = com.distrigo.app.ui.common.rememberDocumentLock(current.id) { viewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.TOURNEE, current.id) }
            var showTourneeLock by remember { mutableStateOf(false) }
            if (showTourneeLock && tourneeLock != null) {
                AlertDialog(
                    onDismissRequest = { showTourneeLock = false },
                    title            = { Text(current.nom) },
                    text             = { com.distrigo.app.ui.common.DocumentLockNote(tourneeLock, kind = com.distrigo.app.data.pilot.LockedDocument.TOURNEE) },
                    confirmButton    = { TextButton(onClick = { showTourneeLock = false }) { Text(stringResource(R.string.common_action_close)) } },
                    containerColor    = DsColors.Surface,
                    titleContentColor = DsColors.TextPrimary,
                    textContentColor  = DsColors.TextSecondary
                )
            }
            longPressVenteInTournee?.let { vente ->
                if (showDeleteVenteInTournee) {
                    com.distrigo.app.ui.ventes.VenteDeleteDialog(
                        vente     = vente,
                        deleting  = deletingVenteInTournee,
                        error     = deleteVenteError,
                        onConfirm = {
                            deletingVenteInTournee = true
                            venteViewModel.deleteVente(
                                id        = vente.id,
                                onSuccess = {
                                    deletingVenteInTournee   = false
                                    showDeleteVenteInTournee = false
                                    longPressVenteInTournee  = null
                                    deleteVenteError         = ""
                                    viewModel.loadTourneeDetail(tourneeId)
                                    viewModel.refreshAfterVenteChange(tourneeId)
                                },
                                onError = { error -> deletingVenteInTournee = false; deleteVenteError = error }
                            )
                        },
                        onDismiss = { showDeleteVenteInTournee = false; longPressVenteInTournee = null; deleteVenteError = "" }
                    )
                } else {
                    // Another account's sale, or the business's on a rep's phone: a note instead of « Supprimer » (P1.6)
                    val lock = com.distrigo.app.ui.common.rememberDocumentLock(vente.id) { venteViewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.VENTE, vente.id) }
                    AlertDialog(
                        onDismissRequest = { longPressVenteInTournee = null },
                        title = { Text(vente.numberLabel) },
                        confirmButton = {},
                        dismissButton = {},
                        text = {
                            if (lock != null) com.distrigo.app.ui.common.DocumentLockNote(lock) else Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.medium)
                                    .background(DsColors.DangerLight)
                                    .clickable { license.runOrExplain { showDeleteVenteInTournee = true } }
                                    .padding(DsSpacing.md),
                                verticalAlignment     = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp))
                                Text(stringResource(R.string.ventes_delete_title), fontSize = DsTextSize.body, color = DsColors.Danger, fontWeight = FontWeight.Medium)
                            }
                        },
                        containerColor    = DsColors.Surface,
                        titleContentColor = DsColors.TextPrimary,
                        textContentColor  = DsColors.TextSecondary
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DsColors.SurfaceMuted)
            ) {
                // The bar is always fully visible — it never fades or translates; only the stats
                // banner inside the list below it collapses.
                DsTopAppBar(
                    // "Souk Ahras (secteur 01, secteur 02)" - the ground this round covers, which
                    // is what tells two open tournees apart at a glance.
                    title        = current.locationLabel(),
                    // Scrolls whenever the title carries secteurs, rather than past some count of
                    // them: what overflows a bar is the length of the string, not the number of
                    // names in it, and two real names ("SKANSKA", "lagifek") already clip where
                    // three short ones would not. basicMarquee only animates when the text does not
                    // fit, so a commune on its own, or with one short secteur, still sits still.
                    titleMarquee = current.secteurs.isNotEmpty(),
                    leading      = DsTopBarLeading.Back(onBack)
                ) {
                    IconButton(onClick = onOpenMap, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Map, contentDescription = stringResource(R.string.tournees_map_title), tint = DsColors.PrimaryDark)
                    }
                    Box {
                        IconButton(onClick = { showTourneeMenu = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_cd_more_options), tint = DsColors.TextSecondary)
                        }
                        // Both of the screen's former in-body actions live here now. The body
                        // is the list of clients and bons; adding a client and closing the tournée
                        // are things you do to the tournée, not things you read off it.
                        DropdownMenu(expanded = showTourneeMenu, onDismissRequest = { showTourneeMenu = false }) {
                            if (tourneeLock == null && current.status == "ouverte") {
                                DropdownMenuItem(
                                    text        = { Text(stringResource(R.string.tournees_add_client)) },
                                    leadingIcon = { Icon(Icons.Default.PersonAdd, contentDescription = null, tint = DsColors.Primary) },
                                    onClick     = { showTourneeMenu = false; onAddClients() }
                                )
                            }
                            DropdownMenuItem(
                                text        = { Text(stringResource(R.string.tournees_visit_statuses)) },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = DsColors.Primary) },
                                onClick     = { showTourneeMenu = false; showStatusLegend = true }
                            )
                            if (tourneeLock == null) DropdownMenuItem(
                                text        = { Text(stringResource(R.string.tournees_edit_info)) },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = DsColors.Primary) },
                                onClick     = { showTourneeMenu = false; onEditTournee(current) }
                            )
                            if (tourneeLock != null) {
                                // Neither closed nor reopened here: the note below says why
                            } else if (current.status == "ouverte") {
                                DropdownMenuItem(
                                    text        = { Text(stringResource(R.string.tournees_close_tournee)) },
                                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = DsColors.Danger) },
                                    onClick     = { showTourneeMenu = false; showCloseDialog = current }
                                )
                            } else {
                                // Not asked for, but it shared the block that was removed, and
                                // dropping it would leave a closed tournée with no way to reopen.
                                DropdownMenuItem(
                                    text        = { Text(stringResource(R.string.tournees_action_reopen)) },
                                    leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = DsColors.Primary) },
                                    onClick     = { showTourneeMenu = false; license.runOrExplain { showReopenDialog = current } }
                                )
                            }
                            tourneeLock?.let { reason ->
                                DropdownMenuItem(text = { com.distrigo.app.ui.common.DocumentLockNote(reason, kind = com.distrigo.app.data.pilot.LockedDocument.TOURNEE) }, onClick = { showTourneeMenu = false })
                            }
                            if (tourneeLock == null && (current.ventes_count ?: 0) == 0) {
                                DropdownMenuItem(
                                    text        = { Text(stringResource(R.string.tournees_delete_tournee)) },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger) },
                                    onClick     = { showTourneeMenu = false; license.runOrExplain { showDeleteTourneeDialog = current } }
                                )
                            }
                        }
                    }
                    // A 32dp overflow button, not a 48dp icon button, so it makes up the
                    // difference to the bar's standard end margin itself.
                    Spacer(Modifier.width(DsSpacing.md))
                }
                // D4: read-only, an open tournée can still be closed and the truck unloaded
                if (current.status == "ouverte") {
                    com.distrigo.app.ui.designsystem.DsUnloadOnlyNote(
                        stringResource(R.string.tournees_license_unload_only)
                    )
                }

                val ventes = current.ventes ?: emptyList()
                val hasActiveFilters = viewModel.venteFilterStatus != null || viewModel.venteFilterPaymentStatus != null || viewModel.venteFilterClientId != null

                // Search and filters narrow the same list, in the order Achats and Dépôt Vente
                // apply them: the text first, then each axis, all of them ANDed.
                val shownVentes = remember(ventes, viewModel.venteQuery, viewModel.venteFilterStatus, viewModel.venteFilterPaymentStatus, viewModel.venteFilterClientId) {
                    val tokens = com.distrigo.app.ui.common.searchTokens(viewModel.venteQuery)
                    ventes.filter { v ->
                        // Matched on the two things written on a row — who it is for, and its number —
                        // every word somewhere in them.
                        val matchSearch = com.distrigo.app.ui.common.matchesAllTokens(tokens, v.client_name, v.id.toString(), v.numberLabel)
                        val matchStatus = viewModel.venteFilterStatus == null || v.status == viewModel.venteFilterStatus
                        // The rule the Ventes filter and the ribbons use (PaymentState, FIN-05)
                        val matchPayment = com.distrigo.app.data.model.PaymentState.fromKey(viewModel.venteFilterPaymentStatus)
                            ?.let { it == com.distrigo.app.data.model.PaymentState.ofDocument(v.total, v.montant_paye, v.reste) } ?: true
                        val matchClient = viewModel.venteFilterClientId == null || v.client_id == viewModel.venteFilterClientId
                        matchSearch && matchStatus && matchPayment && matchClient
                    }
                }

                // Only the clients this tournée actually sold to. The full client list would be
                // mostly options that filter to nothing, which is the same rule the Brouillons
                // party filter follows.
                val filterClients = remember(ventes) {
                    ventes.map { it.client_id to it.client_name }.distinct().sortedBy { it.second }
                }

                // ── Fixed above the list: search, clients, count ──
                //
                // None of this scrolls, and none of it is a stickyHeader any more. A sticky header
                // pins only until the next one arrives, so making "Bons" sticky in turn would have
                // pushed the clients out of the way exactly when the list started moving. Outside
                // the LazyColumn the whole block simply stays, and the list is the only thing left
                // that can scroll.
                // The visits' progress bar is gone (owner, 2026-10-26): the list's card shows it; the search comes first
                if (showStatusLegend) {
                    TourneeStatusLegend(
                        tourneeClients     = tourneeClients,
                        clientIdsWithVente = ventes.map { it.client_id }.toSet(),
                        onDismiss          = { showStatusLegend = false }
                    )
                }

                Spacer(Modifier.height(DsSpacing.sm))

                DsCompactSearchField(
                    value         = viewModel.venteQuery,
                    onValueChange = { viewModel.venteQuery = it },
                    placeholder   = stringResource(R.string.tournees_search),
                    modifier      = Modifier.padding(horizontal = DsSpacing.lg)
                )

                Spacer(Modifier.height(DsSpacing.sm))

                TourneeClientStrip(
                    tourneeClients      = tourneeClients,
                    // The unfiltered list on purpose: the avatars report what actually happened on
                    // the tournée, which is not a function of what is typed in the search box.
                    tourneeVentes       = ventes,
                    isOpen              = current.status == "ouverte",
                    // Another account's tournée: its clients are seen, not sold to or visited, here (rule 1)
                    onLocked            = if (tourneeLock != null) ({ showTourneeLock = true }) else null,
                    onCreateSale        = { cid -> onCreateVente(cid, tourneeClients.find { it.client.id == cid }?.client?.name) },
                    onMarkVisitedNoSale = { cid -> license.runOrExplain { viewModel.markTourneeClientVisited(tourneeId, cid, onSuccess = {}, onError = {}) } },
                    onAddClient         = { onAddClients() },
                    onRemoveClient      = { cid ->
                        license.runOrExplain { confirmRemoveClient = tourneeClients.find { it.client.id == cid } }
                    },
                    onReopenSaleForVisited = { cid ->
                        confirmReopenSaleClient = tourneeClients.find { it.client.id == cid }
                    }
                )

                Spacer(Modifier.height(DsSpacing.sm))

                // The counter chip Achats and Dépôt Vente head their lists with — sunken pill,
                // 14dp receipt — and like theirs it counts what the search actually left.
                Row(
                    modifier              = Modifier.fillMaxWidth().padding(horizontal = DsSpacing.lg),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(DsShapes.medium)
                            .background(DsColors.SurfaceSunken)
                            .padding(horizontal = DsSpacing.sm, vertical = 6.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
                    ) {
                        Icon(Icons.Default.Receipt, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(14.dp))
                        Text(
                            pluralStringResource(R.plurals.tournees_bons_count, shownVentes.size, shownVentes.size),
                            fontSize   = DsTextSize.caption,
                            fontWeight = FontWeight.SemiBold,
                            color      = DsColors.TextSecondary
                        )
                    }

                    // Brouillons live beside the bons count rather than in a tab strip: they are
                    // a distinct list with its own screen, but they are not a peer view of the
                    // same data. Same placement the other two flows give theirs.
                    if (venteDrafts.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .clip(DsShapes.medium)
                                .background(DsColors.PrimaryLight)
                                .clickable { onOpenBrouillons() }
                                .padding(horizontal = DsSpacing.sm, vertical = 6.dp),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
                        ) {
                            Icon(Icons.Default.Description, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(14.dp))
                            Text(
                                stringResource(R.string.common_drafts_count, venteDrafts.size),
                                fontSize   = DsTextSize.caption,
                                fontWeight = FontWeight.SemiBold,
                                color      = DsColors.Primary
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(DsShapes.medium)
                            .background(DsColors.Surface)
                            .border(1.dp, DsColors.Border, DsShapes.medium)
                            .clickable { showFilterSheet = true }
                            .padding(horizontal = DsSpacing.sm, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.FilterList,
                                contentDescription = stringResource(R.string.common_label_filters),
                                tint     = if (hasActiveFilters) DsColors.Primary else DsColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.common_label_filters),
                                fontSize = DsTextSize.caption,
                                color    = if (hasActiveFilters) DsColors.Primary else DsColors.TextSecondary
                            )
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint     = if (hasActiveFilters) DsColors.Primary else DsColors.TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                if (showFilterSheet) {
                    TourneeVenteFilterSheet(
                        clients             = filterClients,
                        filterStatus        = viewModel.venteFilterStatus,
                        filterPaymentStatus = viewModel.venteFilterPaymentStatus,
                        filterClientId      = viewModel.venteFilterClientId,
                        resultCount         = shownVentes.size,
                        onStatus            = { viewModel.venteFilterStatus = it },
                        onPaymentStatus     = { viewModel.venteFilterPaymentStatus = it },
                        onClient            = { viewModel.venteFilterClientId = it },
                        onReset             = { viewModel.clearVenteFilters() },
                        onDismiss           = { showFilterSheet = false }
                    )
                }

                Spacer(Modifier.height(DsSpacing.sm))

                // A LazyColumn keeps the row you were looking at in place when one is inserted above
                // it, so a sale just added — at the top, newest first — would land out of sight.
                // When the newest sale changes, the list goes back to the top to show it; coming
                // back to the screen with the same newest sale keeps the scroll where it was.
                val venteListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val newestVenteId = ventes.firstOrNull()?.id
                var seenNewestVenteId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Int?>(null) }
                LaunchedEffect(newestVenteId) {
                    if (seenNewestVenteId != null && newestVenteId != null && newestVenteId != seenNewestVenteId) {
                        venteListState.scrollToItem(0)
                    }
                    if (newestVenteId != null) seenNewestVenteId = newestVenteId
                }

                // ── The only thing that scrolls ──
                LazyColumn(
                    state          = venteListState,
                    modifier       = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = DsSpacing.lg)
                ) {
                    // Not tournée information and not a statistic — a block on selling from an
                    // empty truck, carrying the way to fix it. It rides with the list rather than
                    // the fixed block above, which is already as tall as it should get.
                    if (current.status == "ouverte") {
                        val totalCamionStock = camionStockTotal
                        if (totalCamionStock != null && totalCamionStock <= 0) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = DsSpacing.lg)
                                        .padding(bottom = DsSpacing.md)
                                        .clip(DsShapes.large)
                                        .background(DsColors.DangerLight)
                                        .padding(DsSpacing.lg)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(DsSpacing.sm))
                                        Text(stringResource(R.string.tournees_truck_empty), fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        stringResource(R.string.tournees_truck_empty_body),
                                        fontSize = DsTextSize.caption,
                                        color    = DsColors.Danger
                                    )
                                    Spacer(Modifier.height(DsSpacing.sm))
                                    Button(
                                        onClick  = { onNavigateToChargement() },
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                        shape    = DsShapes.medium,
                                        colors   = ButtonDefaults.buttonColors(containerColor = DsColors.Danger)
                                    ) {
                                        Text(stringResource(R.string.tournees_go_to_loading), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = Color.White)
                                    }
                                }
                            }
                        }
                    }

                    if (shownVentes.isNotEmpty()) {
                        items(shownVentes, key = { it.id }) { vente ->
                            Box(modifier = Modifier.padding(horizontal = DsSpacing.lg, vertical = DsSpacing.xs.div(2))) {
                                com.distrigo.app.ui.common.SwipeToConfirm(
                                    enabled     = vente.status != "delivered",
                                    label       = stringResource(R.string.ventes_status_delivered),
                                    icon        = Icons.Default.LocalShipping,
                                    onConfirmed = delivered@{
                                        if (license.refuses()) return@delivered
                                        // Not a live list: it is reloaded after the change, and after its undo.
                                        val reload = { viewModel.loadTourneeDetail(tourneeId) }
                                        venteViewModel.deliverVente(
                                            id        = vente.id,
                                            onSuccess = {
                                                reload()
                                                swipeScope.launch {
                                                    swipeSnackbar.showUndo(swipeRes.getString(R.string.ventes_marked_delivered, vente.numberLabel), undoLabel) {
                                                        venteViewModel.undeliverVente(
                                                            id        = vente.id,
                                                            onSuccess = { reload() },
                                                            onError   = { err -> swipeScope.launch { swipeSnackbar.showSnackbar(err) } }
                                                        )
                                                    }
                                                }
                                            },
                                            onError   = { err -> swipeScope.launch { swipeSnackbar.showSnackbar(err) } }
                                        )
                                    }
                                ) {
                                    TourneeVenteRow(
                                        vente       = vente,
                                        lateEntry   = isAfterClosing(vente.created_at, current.date_fin),
                                        onClick     = { onOpenVente(vente) },
                                        onLongClick = { longPressVenteInTournee = vente }
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = DsSpacing.xxl),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    // Two different nothings: a tournée with no sales yet, and a
                                    // search that matched none of the sales it does have.
                                    stringResource(if (ventes.isEmpty()) R.string.tournees_no_sale_yet else R.string.tournees_no_bon_matches),
                                    fontSize  = DsTextSize.bodySmall,
                                    color     = DsColors.TextSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier  = Modifier.padding(horizontal = DsSpacing.xxl)
                                )
                            }
                        }
                    }
                }
            }
        }

        androidx.compose.material3.SnackbarHost(
            hostState = swipeSnackbar,
            modifier  = Modifier.align(Alignment.BottomCenter).padding(bottom = DsSpacing.lg)
        )
    }
}


/**
 * Everything a client circle can do, in one sheet.
 *
 * Replaces an inline card that expanded under the strip and pushed the whole list down, plus a
 * long-press on the same circle that did something different again. One tap, one surface, every
 * action visible at once — including the two the card had no room for.
 *
 * Rows are not hidden when their prerequisite is missing: a client with no phone still shows
 * "Appeler", and says why when tapped. A row that vanishes teaches nothing; a row that explains
 * itself sends the user to the client's file to fix it.
 *
 * Those explanations are Toasts rather than the screen's own transient banner, which draws
 * inside the screen's Box and therefore *under* this sheet's window — it showed nothing at all.
 */
/** A tournée client's actions: sale, navigation, call, « sans vente », removal. The Dashboard's « Clients du jour » opens it too. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TourneeClientActionsSheet(
    info          : com.distrigo.app.data.model.TourneeClientInfo,
    hasVente      : Boolean,
    isOpen        : Boolean,
    onCreateSale  : () -> Unit,
    onMarkVisited : () -> Unit,
    onRemove      : () -> Unit,
    onDismiss     : () -> Unit
) {
    val client      = info.client
    val context     = androidx.compose.ui.platform.LocalContext.current
    val hasLocation = client.latitude != null && client.longitude != null
    val hasPhone    = !client.phone.isNullOrBlank()
    val isVisited   = info.status == "visite"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState       = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor   = DsColors.Surface
    ) {
        Column(Modifier.padding(bottom = DsSpacing.xxxl)) {
            Column(Modifier.padding(horizontal = DsSpacing.lg)) {
                Text(
                    client.name,
                    fontSize   = DsTextSize.headline,
                    fontWeight = FontWeight.Bold,
                    color      = DsColors.TextPrimary
                )
                // The address if there is one, the customer type otherwise: the sheet covers the
                // client's own circle, so it has to say which client it is talking about.
                val subtitle = listOfNotNull(client.address, client.commune_name)
                    .joinToString(", ")
                    .ifEmpty {
                        when (client.customer_type) {
                            "wholesale" -> stringResource(R.string.common_client_type_wholesale)
                    "business"  -> stringResource(R.string.common_client_type_business)
                    else        -> stringResource(R.string.common_client_type_retail)
                        }
                    }
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
            }

            Spacer(Modifier.height(DsSpacing.md))

            TourneeClientActionRow(
                icon     = Icons.Default.ShoppingCart,
                tint     = DsColors.Primary,
                bg       = DsColors.PrimaryLight,
                title    = stringResource(if (isOpen) R.string.tournees_create_sale else R.string.tournees_catchup_sale),
                subtitle = stringResource(if (isOpen) R.string.tournees_create_sale_sub else R.string.tournees_catchup_sale_sub),
                onClick  = onCreateSale
            )

            TourneeClientActionRow(
                icon     = Icons.Default.Navigation,
                tint     = DsColors.Success,
                bg       = DsColors.SuccessLight,
                title    = stringResource(R.string.tournees_navigate),
                subtitle = stringResource(R.string.tournees_navigate_sub),
                onClick  = {
                    if (!hasLocation) {
                        toast(context, context.getString(R.string.tournees_no_position))
                    } else try {
                        val uri = android.net.Uri.parse("google.navigation:q=${client.latitude},${client.longitude}")
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                                .apply { setPackage("com.google.android.apps.maps") }
                        )
                    } catch (e: android.content.ActivityNotFoundException) {
                        toast(context, context.getString(R.string.tournees_no_maps_app))
                    }
                }
            )

            TourneeClientActionRow(
                icon     = Icons.Default.Call,
                tint     = DsColors.Primary,
                bg       = DsColors.PrimaryLight,
                title    = stringResource(R.string.tournees_call),
                subtitle = stringResource(R.string.tournees_call_sub),
                onClick  = {
                    if (!hasPhone) {
                        toast(context, context.getString(R.string.tournees_no_phone))
                    } else {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_DIAL,
                                android.net.Uri.parse("tel:${client.phone}")
                            )
                        )
                    }
                }
            )

            // Nothing to mark on a closed tournée, and nothing to mark on a client already
            // visited — the row would be a control that cannot change anything.
            if (isOpen && !isVisited) {
                TourneeClientActionRow(
                    icon     = Icons.Default.RemoveShoppingCart,
                    tint     = DsColors.Warning,
                    bg       = DsColors.WarningLight,
                    title    = stringResource(R.string.tournees_mark_no_sale),
                    subtitle = stringResource(R.string.tournees_mark_no_sale_sub),
                    onClick  = onMarkVisited
                )
            }

            if (isOpen) {
                TourneeClientActionRow(
                    icon     = Icons.Default.Delete,
                    tint     = DsColors.Danger,
                    bg       = DsColors.DangerLight,
                    title    = stringResource(R.string.tournees_remove_from),
                    subtitle = if (hasVente) stringResource(R.string.tournees_remove_from_sub_sales)
                       else          stringResource(R.string.tournees_remove_from_sub),
                    danger   = true,
                    onClick  = onRemove
                )
            }

            Spacer(Modifier.height(DsSpacing.md))

            OutlinedButton(
                onClick  = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg)
                    .heightIn(min = 50.dp),
                shape    = DsShapes.large,
                colors   = ButtonDefaults.outlinedButtonColors(contentColor = DsColors.Primary),
                border   = androidx.compose.foundation.BorderStroke(1.5.dp, DsColors.Border)
            ) {
                Text(stringResource(R.string.common_action_cancel), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun toast(context: android.content.Context, message: String) {
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun TourneeClientActionRow(
    icon     : androidx.compose.ui.graphics.vector.ImageVector,
    tint     : Color,
    bg       : Color,
    title    : String,
    subtitle : String,
    danger   : Boolean = false,
    onClick  : () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
    ) {
        Box(
            modifier         = Modifier.size(40.dp).clip(DsShapes.medium).background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize   = DsTextSize.body,
                fontWeight = FontWeight.SemiBold,
                color      = if (danger) DsColors.Danger else DsColors.TextPrimary
            )
            Text(subtitle, fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint     = DsColors.TextTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TourneeClientAvatarItem(
    info        : com.distrigo.app.data.model.TourneeClientInfo,
    hasVente    : Boolean,
    onTap       : () -> Unit,
    onLongTap   : () -> Unit
) {
    val client = info.client
    val isPending = info.status == "a_visiter"
    val isCurrent = info.status == "en_cours"

    val badgeColor: Color? = when {
        info.status == "visite" && hasVente  -> DsColors.Success
        info.status == "visite" && !hasVente -> DsColors.Warning
        else -> null
    }
    val badgeIcon = when {
        info.status == "visite" && hasVente  -> Icons.Default.Check
        info.status == "visite" && !hasVente -> Icons.Default.ShoppingCart
        else -> null
    }
    val ringColor = when {
        isCurrent -> DsColors.PrimaryDark
        else      -> DsColors.Border
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(58.dp)
            .combinedClickable(
                onClick     = onTap,
                onLongClick = onLongTap
            )
    )  {
        Box {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(DsShapes.pill)
                    .background(avatarColor(client.name))
                    .border(if (isCurrent) 2.dp else 1.dp, ringColor, DsShapes.pill),
                contentAlignment = Alignment.Center
            ) {
                EntityImage(
                    ref                = client.image_uri,
                    contentDescription = null,
                    modifier           = Modifier.fillMaxSize().clip(DsShapes.pill)
                ) {
                    val initials = client.name.split(" ").take(2)
                        .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
                    Text(
                        initials, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            if (badgeColor != null && badgeIcon != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .clip(DsShapes.pill)
                        .background(Color.White)
                        .padding(2.dp)
                        .clip(DsShapes.pill)
                        .background(badgeColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(badgeIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                }
            } else if (isPending) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(20.dp)
                        .clip(DsShapes.pill)
                        .background(Color.White)
                        .padding(2.dp)
                        .clip(DsShapes.pill)
                        .background(DsColors.TextTertiary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            client.name.uppercase(),
            fontSize = DsTextSize.caption,
            fontWeight = FontWeight.Bold,
            color = if (isPending) DsColors.TextSecondary else DsColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TourneeAvatarLegendDot(color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier.size(16.dp).clip(DsShapes.pill).background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
        }
        Text(label, fontSize = 10.sp, color = DsColors.TextSecondary)
    }
}


/** « Statuts de visite »: the three colours of the clients' avatars, and how many clients wear each. */
@Composable
private fun TourneeStatusLegend(
    tourneeClients     : List<com.distrigo.app.data.model.TourneeClientInfo>,
    /** The clients with a sale in this tournée: what turns a visit green, as on the avatars. */
    clientIdsWithVente : Set<Int>,
    onDismiss          : () -> Unit
) {
    val visited = tourneeClients.filter { it.status == "visite" }
    // How many clients wear each colour; every client not visited yet is « pas encore visité »
    val withSale = visited.count { it.client.id in clientIdsWithVente }
    val withoutSale = visited.size - withSale
    val notYet = tourneeClients.size - visited.size
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tournees_visit_statuses), fontWeight = FontWeight.Bold) },
        text  = {
            Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.md)) {
                TourneeAvatarLegendDot(color = DsColors.Success,      icon = Icons.Default.Check,        label = pluralStringResource(R.plurals.tournees_legend_with_sale, withSale, withSale))
                TourneeAvatarLegendDot(color = DsColors.Warning,      icon = Icons.Default.ShoppingCart, label = pluralStringResource(R.plurals.tournees_legend_without_sale, withoutSale, withoutSale))
                TourneeAvatarLegendDot(color = DsColors.TextTertiary, icon = Icons.Default.Schedule,     label = pluralStringResource(R.plurals.tournees_legend_not_yet, notYet, notYet))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_action_got_it), color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
            }
        },
        containerColor    = DsColors.Surface,
        titleContentColor = DsColors.TextPrimary,
        textContentColor  = DsColors.TextSecondary
    )
}

/**
 * The client circles, and the sheet a tap on one opens.
 *
 * Sized so five fit across: on the 360dp screen this is built for, the strip has 328dp between
 * the screen's own margins, and 5 × 58 + 4 × 8 = 322. At the old 72dp item and 12dp gap only
 * four fitted, and the fifth client — on a tournée that routinely has eighteen — was behind a
 * scroll before you knew there were more.
 *
 * Unlike the progress header this renders with no clients at all, because the first circle is
 * how you get some.
 */
private val latinCollator  = java.text.Collator.getInstance(java.util.Locale.FRENCH)
private val arabicCollator = java.text.Collator.getInstance(java.util.Locale("ar"))

/** Latin names first, A to Z with accents folded in; then Arabic names in their alphabet's order. */
private val stripOrder = Comparator<com.distrigo.app.data.model.TourneeClientInfo> { a, b ->
    val arabicA = a.client.name.isArabicName()
    val arabicB = b.client.name.isArabicName()
    when {
        arabicA != arabicB -> if (arabicA) 1 else -1
        arabicA            -> arabicCollator.compare(a.client.name.trim(), b.client.name.trim())
        else               -> latinCollator.compare(a.client.name.trim(), b.client.name.trim())
    }
}

/** Whether the name's first letter is Arabic (digits and spaces before it don't count). */
private fun String.isArabicName(): Boolean =
    firstOrNull { it.isLetter() }?.let { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.ARABIC } ?: false

@Composable
private fun TourneeClientStrip(
    tourneeClients      : List<com.distrigo.app.data.model.TourneeClientInfo>,
    tourneeVentes       : List<Vente>,
    isOpen              : Boolean,
    onCreateSale        : (Int) -> Unit,
    onMarkVisitedNoSale : (Int) -> Unit,
    onAddClient         : () -> Unit,
    onRemoveClient      : (Int) -> Unit,
    onReopenSaleForVisited : (Int) -> Unit,
    /** Set on another account's tournée: no « + », and a client's tap says why instead of opening its actions. */
    onLocked            : (() -> Unit)? = null,
) {
    var sheetClientId by remember { mutableStateOf<Int?>(null) }
    val clientIdsWithVente = tourneeVentes.map { it.client_id }.toSet()
    // A to Z, then the Arabic names أ to ي, so a client is found by name along the strip
    val sortedClients = remember(tourneeClients) { tourneeClients.sortedWith(stripOrder) }

    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
        contentPadding = PaddingValues(horizontal = DsSpacing.lg, vertical = 4.dp)
    ) {
        // Leads the strip rather than trailing it: at the end it sat past however many clients
        // the tournée has and needed a scroll to reach, while here it is always in the same place.
        if (isOpen && onLocked == null) {
            item(key = "add_client") {
                TourneeAddClientAvatarItem(onClick = onAddClient)
            }
        }

        items(sortedClients, key = { it.client.id }) { info ->
            TourneeClientAvatarItem(
                info      = info,
                hasVente  = info.client.id in clientIdsWithVente,
                onTap     = { onLocked?.invoke() ?: run { sheetClientId = info.client.id } },
                onLongTap = { onLocked?.invoke() ?: run { sheetClientId = info.client.id } }
            )
        }
    }

    sheetClientId?.let { cid ->
        val sheetInfo = tourneeClients.find { it.client.id == cid }
        if (sheetInfo != null) {
            TourneeClientActionsSheet(
                info          = sheetInfo,
                hasVente      = cid in clientIdsWithVente,
                isOpen        = isOpen,
                // Same guard the inline card had: a client already served asks before a
                // second sale is opened for them, rather than silently starting one. On a closed
                // tournée every sale is a late one, and always asks.
                onCreateSale  = {
                    sheetClientId = null
                    if (!isOpen || cid in clientIdsWithVente) onReopenSaleForVisited(cid) else onCreateSale(cid)
                },
                onMarkVisited = { sheetClientId = null; onMarkVisitedNoSale(cid) },
                onRemove      = { sheetClientId = null; onRemoveClient(cid) },
                onDismiss     = { sheetClientId = null }
            )
        }
    }
}

@Composable
private fun TourneeAddClientAvatarItem(onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(58.dp)
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(DsShapes.pill)
                .background(DsColors.PrimaryDark),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PersonAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.tournees_add_client),
            fontSize   = DsTextSize.caption,
            fontWeight = FontWeight.Bold,
            color      = DsColors.PrimaryDark,
            maxLines   = 2,
            textAlign  = TextAlign.Center,
            lineHeight = 12.sp
        )
    }
}

/**
 * A tournée in the list, as the owner's prototype (« Liste des tournées »): its status, name, day, place and secteurs;
 * then how many of its clients are visited, as a bar (green once all are), and its sales' total, centred.
 */
@Composable
private fun TourneeCard(tournee: Tournee, onClick: () -> Unit) {
    val money = LocalMoneyFormatter.current
    val isOpen = tournee.status == "ouverte"
    val statusColor = if (isOpen) DsColors.Success else DsColors.TextTertiary
    val visited = tournee.clients_count ?: 0
    val total = maxOf(tournee.clients_total ?: 0, visited)
    val percent = if (total > 0) visited * 100 / total else 0
    val done = total > 0 && visited >= total

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.large)
            .clickable { onClick() }
            .padding(DsSpacing.md)
    ) {
        // Status + chevron
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(DsShapes.pill).background(statusColor))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (isOpen) R.string.tournees_status_in_progress else R.string.tournees_status_closed),
                fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold,
                color = if (isOpen) DsColors.Success else DsColors.TextSecondary,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(18.dp))
        }

        Spacer(Modifier.height(4.dp))
        Text(tournee.nom, fontSize = DsTextSize.title, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(DsSpacing.xs))

        // « Aujourd'hui », « Hier », else the date
        TourneeCardLine(Icons.Default.CalendarMonth, formatOrderDate(tournee.date_debut ?: ""))
        if (tournee.wilaya_name != null || tournee.commune_name != null) {
            TourneeCardLine(Icons.Default.LocationOn, listOfNotNull(tournee.commune_name, tournee.wilaya_name).joinToString(", "))
        }
        // Its own line rather than appended to the location above: the commune answers "where", the secteurs "which
        // part of it". Tournées created before secteurs existed have none and keep the lines above.
        if (tournee.secteurs.isNotEmpty()) {
            TourneeCardLine(Icons.Default.Map, tournee.secteurs.joinToString(", ") { it.nom }.uppercase(), accent = true)
        }

        Spacer(Modifier.height(DsSpacing.sm))
        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
        Spacer(Modifier.height(DsSpacing.sm))

        // « 6/12 clients visités » and its share
        val visitedSuffix = pluralStringResource(R.plurals.tournees_visited_suffix, total)
        val visitedDescription = stringResource(R.string.tournees_cd_visited_percent, percentText("$percent"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = DsColors.TextPrimary, fontWeight = FontWeight.Bold)) { append("$visited/$total") }
                    append(" "); append(visitedSuffix)
                },
                fontSize = DsTextSize.caption, color = DsColors.TextSecondary, modifier = Modifier.weight(1f)
            )
            Text(percentText("$percent"), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.PrimaryDark)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(DsShapes.pill).background(DsColors.SurfaceSunken)
                .semantics { contentDescription = visitedDescription }
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(percent / 100f).clip(DsShapes.pill)
                    .background(if (done) DsColors.Success else DsColors.PrimaryDark)
            )
        }

        Spacer(Modifier.height(DsSpacing.sm))
        // The total, centred; long amounts shrink rather than break
        FitText(
            money.da(tournee.total_ventes ?: 0.0),
            fontSize = DsTextSize.title, fontWeight = FontWeight.Bold, color = DsColors.PrimaryDark,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
    }
}

/** A line of a tournée card: its icon and what it says, the secteurs in blue. */
@Composable
private fun TourneeCardLine(icon: ImageVector, text: String, accent: Boolean = false) {
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = if (accent) DsColors.Primary else DsColors.TextSecondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text, fontSize = DsTextSize.caption,
            fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal,
            color = if (accent) DsColors.Primary else DsColors.TextSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TourneeStatusBadge(status: String) {
    val isOpen = status == "ouverte"
    val bg     = if (isOpen) DsColors.PrimaryLight else DsColors.SuccessLight
    val fg     = if (isOpen) DsColors.Primary else DsColors.Success
    val label  = stringResource(if (isOpen) R.string.tournees_status_open else R.string.tournees_status_closed)

    Box(
        modifier = Modifier
            .clip(DsShapes.pill)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(label, fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

@Composable
private fun TourneeStatBox(modifier: Modifier = Modifier, label: String, value: String) {
    Column(
        modifier = modifier
            .clip(DsShapes.medium)
            .border(1.dp, DsColors.Border, DsShapes.medium)
            .background(DsColors.Surface)
            .padding(DsSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontSize = DsTextSize.headline, fontWeight = FontWeight.ExtraBold, color = DsColors.Primary)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
    }
}

/**
 * The "Filtres avancés" sheet Achats and Dépôt Vente already use, on this list's own terms.
 *
 * Same three closed axes and the same footer — Réinitialiser beside Appliquer with the resulting
 * count on it, so the button says what it will leave you looking at before you commit to it.
 *
 * No date range, which those two screens do offer. A tournée is one day's driving; every bon on
 * it shares a date, so a period filter here could only ever return all of them or none.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TourneeVenteFilterSheet(
    clients             : List<Pair<Int, String>>,
    filterStatus        : String?,
    filterPaymentStatus : String?,
    filterClientId      : Int?,
    resultCount         : Int,
    onStatus            : (String?) -> Unit,
    onPaymentStatus     : (String?) -> Unit,
    onClient            : (Int?) -> Unit,
    onReset             : () -> Unit,
    onDismiss           : () -> Unit
) {
    var clientPicker by remember { mutableStateOf(false) }
    val filtersScroll = rememberScrollState()

    // Back goes from the client list to the filters, then closes the sheet: see FilterSheet.
    FilterSheet(
        onDismiss   = onDismiss,
        listShown   = clientPicker,
        onCloseList = { clientPicker = false }
    ) {
        // The client list takes this sheet's place rather than opening a sheet of its own: a second sheet
        // is a second window, ~45 ms of the opening frame (see SearchableSelectList). The filters' scroll
        // is kept outside the switch, so coming back finds them where they were.
        if (clientPicker) SearchableSelectList(
            title       = stringResource(R.string.common_select_client),
            items       = clients,
            itemLabel   = { it.second },
            itemKey     = { it.first },
            isSelected  = { it.first == filterClientId },
            allLabel    = stringResource(R.string.common_all_clients),
            allSelected = filterClientId == null,
            onSelectAll = { onClient(null); clientPicker = false },
            onSelect    = { onClient(it.first); clientPicker = false },
            onBack      = { clientPicker = false },
            modifier    = Modifier.padding(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.lg)
        ) else Column(
            modifier = Modifier
                .padding(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.xxxl)
                .verticalScroll(filtersScroll)
        ) {
            Row(
                modifier              = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment     = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.common_label_filters_advanced), fontWeight = FontWeight.Bold, fontSize = DsTextSize.bodyLarge, color = DsColors.PrimaryDark)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_action_close), tint = DsColors.TextSecondary)
                }
            }
            Spacer(Modifier.height(DsSpacing.md))

            Text(stringResource(R.string.ventes_filter_delivery_status), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
            TourneeFilterSegments(
                options  = listOf(null to stringResource(R.string.common_filter_all), "pending" to stringResource(R.string.ventes_status_pending), "delivered" to stringResource(R.string.ventes_status_delivered)),
                selected = filterStatus,
                onSelect = onStatus
            )
            Spacer(Modifier.height(DsSpacing.md))

            Text(stringResource(R.string.ventes_filter_payment_status), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
            TourneeFilterSegments(
                options  = listOf(null to stringResource(R.string.common_filter_all), "paye" to stringResource(R.string.common_status_paid), "impaye" to stringResource(R.string.common_status_unpaid), "partiel" to stringResource(R.string.common_status_partial)),
                selected = filterPaymentStatus,
                onSelect = onPaymentStatus
            )
            Spacer(Modifier.height(DsSpacing.md))

            Text(stringResource(R.string.common_label_client), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
            // A searchable list, not a dropdown, as in Dépôt Vente's filters — see SearchableSelectList.
            DsSelectorField(
                label       = null,
                value       = clients.find { it.first == filterClientId }?.second.orEmpty(),
                placeholder = stringResource(R.string.common_all_clients),
                onClick     = { clientPicker = true }
            )
            Spacer(Modifier.height(DsSpacing.lg))

            Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                OutlinedButton(
                    onClick  = onReset,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape    = DsShapes.medium,
                    colors   = ButtonDefaults.outlinedButtonColors(contentColor = DsColors.TextPrimary),
                    border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                ) {
                    Text(stringResource(R.string.common_action_reset), fontSize = DsTextSize.body, fontWeight = FontWeight.Medium)
                }
                Button(
                    onClick  = onDismiss,
                    modifier = Modifier.weight(1.4f).height(48.dp),
                    contentPadding = PaddingValues(horizontal = DsSpacing.md),
                    shape    = DsShapes.medium,
                    colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                ) {
                    Text(stringResource(R.string.common_action_apply_count, resultCount), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** One row of mutually exclusive pills, as both other filter sheets draw their closed sets. */
@Composable
private fun <T> TourneeFilterSegments(
    options  : List<Pair<T?, String>>,
    selected : T?,
    onSelect : (T?) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
        options.forEach { (value, label) ->
            val active = selected == value
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(DsShapes.medium)
                    .background(if (active) DsColors.Primary else DsColors.Surface)
                    .border(1.dp, if (active) DsColors.Primary else DsColors.Border, DsShapes.medium)
                    .clickable { onSelect(value) }
                    .padding(vertical = DsSpacing.sm),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color      = if (active) Color.White else DsColors.TextPrimary
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TourneeVenteRow(
    vente        : Vente,
    lateEntry    : Boolean,
    onClick      : () -> Unit,
    onLongClick  : () -> Unit
) {
    val money = LocalMoneyFormatter.current
    val total       = vente.total
    // Paid so far, the client's later payments counted (REP-02)
    val montantPaye = com.distrigo.app.data.model.PaymentState.paidSoFar(total, vente.montant_paye, vente.reste)
    // The payment state by its key, its words from the language: the colour never depends on a translation
    val paymentKey = com.distrigo.app.data.model.PaymentState.keyOf(com.distrigo.app.data.model.PaymentState.ofDocument(total, vente.montant_paye, vente.reste))
    val statut = stringResource(
        when (paymentKey) { "paye" -> R.string.common_status_paid; "partiel" -> R.string.common_status_partial; else -> R.string.common_status_unpaid }
    )
    val statusColor = when (paymentKey) {
        "paye"    -> DsColors.Success
        "partiel" -> DsColors.Warning
        else      -> DsColors.Danger
    }
    val statusColorLight = when (paymentKey) {
        "paye"    -> DsColors.SuccessLight
        "partiel" -> DsColors.WarningLight
        else      -> DsColors.DangerLight
    }

    // Corner ribbon shows delivery status, distinct from the payment-status pill kept below.
    val isDelivered = vente.status == "delivered"
    val (ribbonLabel, ribbonColor) = if (isDelivered) {
        stringResource(R.string.ventes_ribbon_delivered) to DsColors.Success
    } else {
        stringResource(R.string.ventes_ribbon_pending) to DsColors.Warning
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.large)
            .combinedClickable(
                onClick     = onClick,
                onLongClick = onLongClick
            )
    ) {
      Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(DsSpacing.md),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
            // The number a bon is actually referred to by, in the caption/Medium/secondary the
            // Dépôt Vente list already gives it — the two lists show the same records, so they
            // should name them the same way.
            Text(
                vente.numberLabel,
                fontSize   = DsTextSize.caption,
                fontWeight = FontWeight.Medium,
                color      = DsColors.TextSecondary
            )
            Text(vente.client_name, fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
            Text(
                (vente.items_count ?: vente.items?.size ?: 0).let { pluralStringResource(R.plurals.ventes_card_items_time, it, it, formatOrderTime(vente.created_at)) },
                fontSize = DsTextSize.caption,
                color    = DsColors.TextSecondary
            )
            if (lateEntry) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.tournees_added_after_close),
                    fontSize   = DsTextSize.caption,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.Warning,
                    modifier   = Modifier
                        .clip(DsShapes.pill)
                        .background(DsColors.WarningLight)
                        .padding(horizontal = DsSpacing.sm, vertical = 2.dp)
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier            = Modifier.padding(end = 28.dp)
        ) {
            Text(money.da(total), fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = DsColors.PrimaryDark)
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(DsShapes.pill)
                    .background(statusColorLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(statut, fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = statusColor)
            }
        }
      }
        CornerRibbon(
            label    = ribbonLabel,
            color    = ribbonColor,
            modifier = Modifier.align(Alignment.TopEnd)
        )
    }
}

/**
 * True when a record was saved after its tournée was closed — a late sale, entered in correction
 * mode. Derived from the two timestamps, so it needs no column of its own. A tournée reopened and
 * closed again takes its new closing time, and what was added while it was open is no longer late.
 */
internal fun isAfterClosing(createdAt: String?, dateFin: String?): Boolean {
    if (createdAt == null || dateFin == null) return false
    val created = runCatching { java.time.Instant.parse(createdAt) }.getOrNull() ?: return false
    val closed  = runCatching { java.time.Instant.parse(dateFin) }.getOrNull() ?: return false
    return created.isAfter(closed)
}
