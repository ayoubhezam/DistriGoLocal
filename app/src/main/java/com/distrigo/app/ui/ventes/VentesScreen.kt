package com.distrigo.app.ui.ventes

import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.DsFab
import com.distrigo.app.ui.designsystem.LocalLicense

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import com.distrigo.app.ui.common.showUndo
import com.distrigo.app.ui.common.SwipeToConfirm
import com.distrigo.app.data.time.BusinessDates
import com.distrigo.app.data.model.numberLabel
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.distrigo.app.ui.purchases.CornerRibbon
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.Vente
import com.distrigo.app.ui.common.EntityAvatar
import com.distrigo.app.ui.components.ReceiptPreviewSheet
import com.distrigo.app.ui.components.ShareOptionsSheet
import com.distrigo.app.ui.components.toReceiptData
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsTopBarSize
import com.distrigo.app.ui.designsystem.DsTopBarRootActions
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.purchases.formatOrderDate
import com.distrigo.app.ui.purchases.formatOrderTime
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsSelectorField
import com.distrigo.app.ui.common.SearchableSelectList
import com.distrigo.app.ui.common.FilterSheet
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.ui.common.fieldTouchBounds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VentesScreen(
    viewModel    : VenteViewModel = hiltViewModel(),
    modifier     : Modifier = Modifier,
    onBack       : (() -> Unit)? = null,
    /** Set when the screen is a bottom tab's root: the menu, then the global controls, as the other tabs. */
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},
    onAddVente   : () -> Unit = {},
    onEditVente  : (Int) -> Unit = {},
    onVenteClick : (Int) -> Unit = {},
    onResumeDraft    : (com.distrigo.app.data.model.VenteDraft) -> Unit = {},
    onOpenBrouillons : () -> Unit = {}
) {
    // Paged: only the sales near the screen are loaded, from a query that already applies the dépôt,
    // the search and the filters. The count and the client choices come from their own queries.
    val pagedVentes = viewModel.pagedVentes.collectAsLazyPagingItems()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val venteCount  by viewModel.venteCount.collectAsStateWithLifecycle()
    val drafts      by viewModel.drafts.collectAsStateWithLifecycle()
    var showDraftsSheet by remember { mutableStateOf(false) }

    var longPressVente   by remember { mutableStateOf<Vente?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteError      by remember { mutableStateOf("") }
    var listDeleting     by remember { mutableStateOf(false) }

    // ── Local UI state (لا تُحفظ في ViewModel) ──
    var showFilterSheet    by remember { mutableStateOf(false) }
    var showDateFromPicker by remember { mutableStateOf(false) }
    var showDateToPicker   by remember { mutableStateOf(false) }
    val dateFromState      = rememberDatePickerState()
    val dateToState        = rememberDatePickerState()

    // -- Clients list: every client with a dépôt sale --
    val clientChoices by viewModel.venteClients.collectAsStateWithLifecycle()
    val clients = remember(clientChoices) { clientChoices.map { it.id to it.name } }

    val hasActiveFilters = viewModel.filterStatus != null ||
            viewModel.filterPaymentStatus != null ||
            viewModel.filterClientId != null ||
            viewModel.filterDateFrom != null ||
            viewModel.filterDateTo != null

    // ── Long Press Dialog ──
    longPressVente?.let { vente ->
        if (showDeleteDialog) {
            VenteDeleteDialog(
                vente     = vente,
                deleting  = listDeleting,
                error     = deleteError,
                onConfirm = {
                    listDeleting = true
                    viewModel.deleteVente(
                        id        = vente.id,
                        onSuccess = {
                            listDeleting     = false
                            showDeleteDialog = false
                            longPressVente   = null
                            deleteError      = ""
                        },
                        onError = { err -> listDeleting = false; deleteError = err }
                    )
                },
                onDismiss = { showDeleteDialog = false; longPressVente = null; deleteError = "" }
            )
        } else {
            // Another account's sale, or the business's on a rep's phone: a note instead of the two actions (P1.6)
            val lock = com.distrigo.app.ui.common.rememberDocumentLock(vente.id) { viewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.VENTE, vente.id) }
            AlertDialog(
                onDismissRequest = { longPressVente = null },
                title            = { Text(vente.numberLabel) },
                confirmButton    = {},
                dismissButton    = {},
                icon             = null,
                properties       = androidx.compose.ui.window.DialogProperties(),
                shape            = DsShapes.large,
                containerColor   = DsColors.Surface,
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                        if (lock != null) com.distrigo.app.ui.common.DocumentLockNote(lock) else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .background(DsColors.PrimaryLight)
                                .clickable {
                                    longPressVente = null
                                    license.runOrExplain { onEditVente(vente.id) }
                                }
                                .padding(14.dp),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.ventes_edit_sale), fontSize = DsTextSize.body, color = DsColors.Primary, fontWeight = FontWeight.Medium)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .background(DsColors.DangerLight)
                                .clickable { license.runOrExplain { showDeleteDialog = true } }
                                .padding(14.dp),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp))
                            Text(stringResource(R.string.ventes_delete_title), fontSize = DsTextSize.body, color = DsColors.Danger, fontWeight = FontWeight.Medium)
                        }
                        }
                    }
                },
                titleContentColor = DsColors.TextPrimary,
                textContentColor  = DsColors.TextSecondary
            )
        }
    }

    // ── Date Pickers ──
    if (showDateFromPicker) {
        DatePickerDialog(
            onDismissRequest = { showDateFromPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateFromState.selectedDateMillis?.let { millis ->
                        viewModel.filterDateFrom = java.time.Instant.ofEpochMilli(millis)
                            .atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showDateFromPicker = false
                }) { Text(stringResource(R.string.common_action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDateFromPicker = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        ) { DatePicker(state = dateFromState) }
    }

    if (showDateToPicker) {
        DatePickerDialog(
            onDismissRequest = { showDateToPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateToState.selectedDateMillis?.let { millis ->
                        viewModel.filterDateTo = java.time.Instant.ofEpochMilli(millis)
                            .atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    }
                    showDateToPicker = false
                }) { Text(stringResource(R.string.common_action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDateToPicker = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        ) { DatePicker(state = dateToState) }
    }

    // ── Filter Sheet ──
    if (showFilterSheet) {
        var clientPicker by remember { mutableStateOf(false) }
        // Back goes from the client list to the filters, then closes the sheet: see FilterSheet.
        FilterSheet(
            onDismiss   = { showFilterSheet = false },
            listShown   = clientPicker,
            onCloseList = { clientPicker = false }
        ) {
            val filtersScroll = rememberScrollState()

            // The client list takes this sheet's place rather than opening a sheet of its own: a second
            // sheet is a second window, ~45 ms of the opening frame (see SearchableSelectList). The filters'
            // scroll is kept outside the switch, so coming back finds them where they were.
            if (clientPicker) SearchableSelectList(
                title       = stringResource(R.string.common_select_client),
                items       = clients,
                itemLabel   = { it.second },
                itemKey     = { it.first },
                isSelected  = { it.first == viewModel.filterClientId },
                allLabel    = stringResource(R.string.common_all_clients),
                allSelected = viewModel.filterClientId == null,
                onSelectAll = { viewModel.filterClientId = null; clientPicker = false },
                onSelect    = { viewModel.filterClientId = it.first; clientPicker = false },
                onBack      = { clientPicker = false },
                modifier    = Modifier.padding(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.lg)
            ) else Column(
                modifier = Modifier
                    .padding(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.xxxl)
                    .verticalScroll(filtersScroll)
            ) {
                // ── عنوان ──
                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.common_label_filters_advanced), fontWeight = FontWeight.Bold, fontSize = DsTextSize.bodyLarge, color = DsColors.PrimaryDark)
                    IconButton(onClick = { showFilterSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_action_close), tint = DsColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(DsSpacing.md))

                // ── حالة الوصل ──
                Text(stringResource(R.string.ventes_filter_delivery_status), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    listOf<Pair<String?, String>>(
                        null to stringResource(R.string.common_filter_all),
                        "pending" to stringResource(R.string.ventes_status_pending),
                        "delivered" to stringResource(R.string.ventes_status_delivered)
                    ).forEach { (value, label) ->
                        val active = viewModel.filterStatus == value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(DsShapes.medium)
                                .background(if (active) DsColors.Primary else DsColors.Surface)
                                .border(1.dp, if (active) DsColors.Primary else DsColors.Border, DsShapes.medium)
                                .clickable { viewModel.filterStatus = value }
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
                Spacer(Modifier.height(DsSpacing.md))

                // ── حالة الدفع ──
                Text(stringResource(R.string.ventes_filter_payment_status), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    listOf<Pair<String?, String>>(
                        null to stringResource(R.string.common_filter_all),
                        "paye" to stringResource(R.string.common_status_paid),
                        "impaye" to stringResource(R.string.common_status_unpaid),
                        "partiel" to stringResource(R.string.common_status_partial)
                    ).forEach { (value, label) ->
                        val active = viewModel.filterPaymentStatus == value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(DsShapes.medium)
                                .background(if (active) DsColors.Primary else DsColors.Surface)
                                .border(1.dp, if (active) DsColors.Primary else DsColors.Border, DsShapes.medium)
                                .clickable { viewModel.filterPaymentStatus = value }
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
                Spacer(Modifier.height(DsSpacing.md))

                // ── العميل ──
                Text(stringResource(R.string.common_label_client), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                // A searchable list, not a dropdown: a dropdown builds every client with a sale the
                // moment it opens — a 300 ms freeze for ~1,500 of them in a release build.
                DsSelectorField(
                    label       = null,
                    value       = clients.find { it.first == viewModel.filterClientId }?.second.orEmpty(),
                    placeholder = stringResource(R.string.common_all_clients),
                    onClick     = { clientPicker = true }
                )
                Spacer(Modifier.height(DsSpacing.md))

                // ── التاريخ ──
                Text(stringResource(R.string.common_label_period), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    OutlinedTextField(
                        value         = viewModel.filterDateFrom ?: "",
                        onValueChange = {},
                        readOnly      = true,
                        placeholder   = { Text(stringResource(R.string.common_date_from), fontSize = DsTextSize.bodySmall) },
                        trailingIcon  = {
                            Icon(
                                Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = if (viewModel.filterDateFrom != null) DsColors.Primary else DsColors.TextSecondary
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showDateFromPicker = true }.fieldTouchBounds(),
                        shape    = DsShapes.medium,
                        enabled  = false,
                        colors   = dsTextFieldColors(
                            disabledBorderColor       = if (viewModel.filterDateFrom != null) DsColors.Primary else DsColors.Border,
                            disabledTextColor         = DsColors.TextPrimary,
                            disabledPlaceholderColor  = DsColors.TextSecondary,
                            disabledTrailingIconColor = if (viewModel.filterDateFrom != null) DsColors.Primary else DsColors.TextSecondary
                        )
                    )
                    OutlinedTextField(
                        value         = viewModel.filterDateTo ?: "",
                        onValueChange = {},
                        readOnly      = true,
                        placeholder   = { Text(stringResource(R.string.common_date_to), fontSize = DsTextSize.bodySmall) },
                        trailingIcon  = {
                            Icon(
                                Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = if (viewModel.filterDateTo != null) DsColors.Primary else DsColors.TextSecondary
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showDateToPicker = true }.fieldTouchBounds(),
                        shape    = DsShapes.medium,
                        enabled  = false,
                        colors   = dsTextFieldColors(
                            disabledBorderColor       = if (viewModel.filterDateTo != null) DsColors.Primary else DsColors.Border,
                            disabledTextColor         = DsColors.TextPrimary,
                            disabledPlaceholderColor  = DsColors.TextSecondary,
                            disabledTrailingIconColor = if (viewModel.filterDateTo != null) DsColors.Primary else DsColors.TextSecondary
                        )
                    )
                }
                Spacer(Modifier.height(DsSpacing.lg))

                // ── أزرار ──
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    OutlinedButton(
                        onClick  = { viewModel.clearAllFilters() },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape    = DsShapes.medium,
                        colors   = ButtonDefaults.outlinedButtonColors(contentColor = DsColors.TextPrimary),
                        border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                    ) {
                        Text(stringResource(R.string.common_action_reset), fontSize = DsTextSize.body, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick  = { showFilterSheet = false },
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = DsSpacing.md),
                        shape    = DsShapes.medium,
                        colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                    ) {
                        Text(stringResource(R.string.common_action_apply_count, venteCount ?: 0), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    // Swipe-to-deliver: the "Annuler" snackbar, and a scope that outlives the swiped row.
    val swipeSnackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_action_cancel)
    val swipeRes = androidx.compose.ui.platform.LocalContext.current.resources
    val swipeScope    = rememberCoroutineScope()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // The « Dépôt vente » tab's root: the menu and the global controls. Opened on a sale
            // (a drill-down), a back arrow instead.
            DsTopAppBar(
                title   = stringResource(R.string.ventes_title),
                licenseBanner = true,
                leading = onBack?.let { DsTopBarLeading.Back(it) } ?: onOpenMenu?.let { DsTopBarLeading.Menu(it) } ?: DsTopBarLeading.None,
                size    = DsTopBarSize.Large
            ) {
                if (onOpenMenu != null) {
                    DsTopBarRootActions(onNotificationsClick = onNotificationsClick, onProfileClick = onProfileClick)
                }
            }

            // ── Search bar ──
            DsCompactSearchField(
                value         = viewModel.searchQuery,
                onValueChange = { viewModel.searchQuery = it },
                placeholder   = stringResource(R.string.ventes_search),
                modifier      = Modifier.padding(horizontal = DsSpacing.lg)
            )

            Spacer(Modifier.height(DsSpacing.sm))

            // ── Counter + Filter button ──
            Row(
                modifier              = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg),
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
                        venteCount?.let { pluralStringResource(R.plurals.ventes_count, it, it) } ?: stringResource(R.string.ventes_count_loading),
                        fontSize   = DsTextSize.caption,
                        fontWeight = FontWeight.SemiBold,
                        color      = DsColors.TextSecondary
                    )
                }

                // Brouillons live beside the ventes count rather than in a tab strip: they are a
                // distinct list with its own screen, but they are not a peer view of the same data.
                if (drafts.isNotEmpty()) {
                    Spacer(Modifier.width(DsSpacing.xs))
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
                            stringResource(R.string.common_drafts_count, drafts.size),
                            fontSize   = DsTextSize.caption,
                            fontWeight = FontWeight.SemiBold,
                            color      = DsColors.Primary
                        )
                    }
                }

                Box {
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
                    if (hasActiveFilters) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(6.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(DsColors.Primary)
                        )
                    }
                }
            }

            Spacer(Modifier.height(DsSpacing.sm))

            val refresh = pagedVentes.loadState.refresh
            if (pagedVentes.itemCount == 0 && refresh is LoadState.Loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DsColors.Primary)
                }
            } else if (pagedVentes.itemCount == 0 && refresh is LoadState.Error) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(refresh.error.message ?: stringResource(R.string.common_load_error), color = DsColors.Danger)
                }
            } else if (pagedVentes.itemCount == 0) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // The hint only when there is really nothing yet, not when a search or filter found nothing
                    com.distrigo.app.ui.common.EmptyState(
                        illustration = R.drawable.empty_depot_vente,
                        title        = stringResource(R.string.ventes_empty),
                        hint         = stringResource(R.string.empty_hint_depot_vente).takeIf { viewModel.searchQuery.isBlank() && !hasActiveFilters },
                    )
                }
            } else {
                val listState = rememberLazyListState()

                // -- List --
                ScrollToTopBox(listState, Modifier.weight(1f), ScrollTopClearance.BottomBar) {
                LazyColumn(
                    state               = listState,
                    // Bottom pad clears the raised FAB (clearance + 56dp FAB), so the last card
                    // scrolls out from under it rather than sitting behind the button and nav bar.
                    contentPadding      = PaddingValues(
                        start  = DsSpacing.lg,
                        end    = DsSpacing.lg,
                        top    = DsSpacing.xs,
                        bottom = DsSpacing.fabBottomClearance + 56.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.xs),
                    modifier            = Modifier.fillMaxSize()
                ) {
                    // Keyed by sale and by day, so a page loading or a sale changing does not move
                    // what is on screen.
                    items(
                        count       = pagedVentes.itemCount,
                        key         = pagedVentes.itemKey { row ->
                            when (row) {
                                is VentesListItem.DayHeader -> "date_${row.day}"
                                is VentesListItem.Sale      -> row.vente.id
                            }
                        },
                        contentType = pagedVentes.itemContentType { row -> row is VentesListItem.DayHeader }
                    ) { index ->
                        when (val row = pagedVentes[index]) {
                            is VentesListItem.DayHeader -> Text(
                                text       = formatOrderDate(row.day),
                                fontSize   = DsTextSize.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color      = DsColors.TextSecondary,
                                modifier   = Modifier.padding(vertical = DsSpacing.sm)
                            )
                            is VentesListItem.Sale -> SwipeToConfirm(
                                enabled     = row.vente.status != "delivered",
                                label       = stringResource(R.string.ventes_status_delivered),
                                icon        = Icons.Default.LocalShipping,
                                onConfirmed = delivered@{
                                    if (license.refuses()) return@delivered
                                    val vente = row.vente
                                    viewModel.deliverVente(
                                        id        = vente.id,
                                        onSuccess = {
                                            swipeScope.launch {
                                                swipeSnackbar.showUndo(swipeRes.getString(R.string.ventes_marked_delivered, vente.numberLabel), undoLabel) {
                                                    viewModel.undeliverVente(vente.id) { err ->
                                                        swipeScope.launch { swipeSnackbar.showSnackbar(err) }
                                                    }
                                                }
                                            }
                                        },
                                        onError   = { err -> swipeScope.launch { swipeSnackbar.showSnackbar(err) } }
                                    )
                                }
                            ) {
                                VenteCard(
                                    vente       = row.vente,
                                    onClick     = { onVenteClick(row.vente.id) },
                                    onLongClick = { longPressVente = row.vente }
                                )
                            }
                            null -> Unit
                        }
                    }
                }
                }
            }
        }

        DsFab(
            // The resume decision is made here, before the form graph is entered — which is what
            // keeps a process-death return from ever prompting, since that path re-enters the
            // graph without passing through this button.
            contentDescription = stringResource(R.string.dashboard_new_sale),
            onClick            = { if (drafts.isEmpty()) onAddVente() else showDraftsSheet = true },
            modifier           = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = DsSpacing.lg,
                    bottom = DsSpacing.fabBottomClearance
                )
        )

        SnackbarHost(
            hostState = swipeSnackbar,
            modifier  = Modifier.align(Alignment.BottomCenter).padding(bottom = DsSpacing.fabBottomClearance + 64.dp)
        )
    }

    if (showDraftsSheet) {
        VenteBrouillonsSheet(
            drafts     = drafts,
            onResume   = { showDraftsSheet = false; onResumeDraft(it) },
            // Starting a new vente leaves every existing draft exactly where it is.
            onStartNew = { showDraftsSheet = false; onAddVente() },
            onSeeAll   = { showDraftsSheet = false; onOpenBrouillons() },
            onDismiss  = { showDraftsSheet = false }
        )
    }
}

@Composable
fun VenteDetailScreen(
    vente             : Vente,
    onBack            : () -> Unit,
    viewModel         : VenteViewModel = hiltViewModel(),
    productViewModel  : com.distrigo.app.ui.products.ProductViewModel =
        hiltViewModel(),
    clientViewModel   : com.distrigo.app.ui.clients.ClientViewModel =
        hiltViewModel(),
    businessViewModel : com.distrigo.app.ui.settings.receipt.BusinessSettingsViewModel =
        hiltViewModel(),
    onDelivered       : () -> Unit = {},
    onDeleted         : () -> Unit = {},
    /** "Modifier" in the menu, as the list's long-press offers it. Null where a sale is not edited — a tournée's. */
    onEdit            : (() -> Unit)? = null
) {
    val money = LocalMoneyFormatter.current
    BackHandler { onBack() }

    val fullVenteState by viewModel.selectedVente.collectAsStateWithLifecycle()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val displayVente = fullVenteState?.takeIf { it.id == vente.id } ?: vente
    val isDelivered  = displayVente.status == "delivered"
    val arabic       = com.distrigo.app.ui.designsystem.LocalArabicFonts.current != null
    var isDelivering by remember { mutableStateOf(false) }
    var isDeleting   by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteError  by remember { mutableStateOf("") }
    val context = LocalContext.current
    var showReceiptPreview   by remember { mutableStateOf(false) }
    var showShareOptions     by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    // Another account's sale, or the business's on a rep's phone: no « Modifier » or « Supprimer » (P1.6)
    val lock = com.distrigo.app.ui.common.rememberDocumentLock(vente.id) { viewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.VENTE, vente.id) }

    // The receipt header names the client's type and secteur, which the vente does not carry —
    // it snapshots only the name. Read live by id rather than snapshotted onto the sale, so every
    // receipt already in the database gets the fuller header too. Null while it loads, and for a
    // client that has since been deleted; the header shows "-" then and still names them from the
    // vente's own snapshot.
    val receiptClient = com.distrigo.app.ui.common.liveRecord(displayVente.client_id) {
        clientViewModel.observeClient(displayVente.client_id)
    }.value

    // Units per colis for the receipt's "Unité/colis" column. A vente records what was sold, never
    // how the product is packaged, so it comes from the catalogue: this sale's products only, read by
    // id, where it used to hold the whole catalogue for them.
    val receiptProductIds = remember(displayVente.items) { displayVente.items.orEmpty().map { it.product_id } }
    val receiptPackSizes by produceState(emptyMap<Int, Int>(), receiptProductIds) {
        value = productViewModel.liveProducts(receiptProductIds)
            .filter { it.pack_size > 0 }.associate { it.id to it.pack_size }
    }

    // The business header comes from the database; a receipt opens once it has loaded, a moment after
    // the screen does, rather than printing a placeholder name.
    val business by businessViewModel.settings.collectAsStateWithLifecycle()

    if (showReceiptPreview) business?.let { business ->
        ReceiptPreviewSheet(
            receipt          = displayVente.toReceiptData(business, receiptClient, receiptPackSizes),
            onDismiss        = { showReceiptPreview = false },
            onShareRequested = {
                showReceiptPreview = false
                showShareOptions   = true
            }
        )
    }

    if (showShareOptions) business?.let { business ->
        ShareOptionsSheet(
            receipt   = displayVente.toReceiptData(business, receiptClient, receiptPackSizes),
            onDismiss = { showShareOptions = false }
        )
    }

    if (showDeleteDialog) {
        VenteDeleteDialog(
            vente     = displayVente,
            deleting  = isDeleting,
            error     = deleteError,
            onConfirm = {
                isDeleting = true
                viewModel.deleteVente(
                    id        = displayVente.id,
                    onSuccess = {
                        isDeleting       = false
                        showDeleteDialog = false
                        onDeleted()
                    },
                    onError = { err -> isDeleting = false; deleteError = err }
                )
            },
            onDismiss = { showDeleteDialog = false; deleteError = "" }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceSunken)
    ) {
        // ── Header (Outside Ticket) ──
        DsTopAppBar(
            title          = displayVente.numberLabel,
            subtitle       = displayVente.client_name,
            leading        = DsTopBarLeading.Back({ onBack() }),
            // This screen is painted on SurfaceSunken, so the bar matches rather than
            // floating on a different white.
            containerColor = DsColors.SurfaceSunken
        ) {
            Box(
                modifier = Modifier
                    .clip(DsShapes.pill)
                    .background(if (isDelivered) DsColors.SurfaceSunken else DsColors.WarningLight)
                    .padding(horizontal = DsSpacing.sm, vertical = 4.dp)
            ) {
                Text(
                    stringResource(if (isDelivered) R.string.ventes_status_delivered else R.string.ventes_status_pending),
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = if (isDelivered) DsColors.TextSecondary else DsColors.Warning
                )
            }
            Spacer(Modifier.width(DsSpacing.sm))

            Box {
                IconButton(onClick = { overflowMenuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_cd_options))
                }
                DropdownMenu(
                    expanded         = overflowMenuExpanded,
                    onDismissRequest = { overflowMenuExpanded = false }
                ) {
                    lock?.let { reason ->
                        DropdownMenuItem(text = { com.distrigo.app.ui.common.DocumentLockNote(reason) }, onClick = { overflowMenuExpanded = false })
                    }
                    if (lock == null) onEdit?.let { edit ->
                        DropdownMenuItem(
                            text        = { Text(stringResource(R.string.common_action_edit)) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = DsColors.Primary) },
                            onClick     = {
                                overflowMenuExpanded = false
                                license.runOrExplain(edit)
                            }
                        )
                    }
                    if (lock == null) DropdownMenuItem(
                        text        = { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger) },
                        onClick     = {
                            overflowMenuExpanded = false
                            license.runOrExplain { showDeleteDialog = true }
                        }
                    )
                }
            }
        }

        // ── Ticket Area ──
        LazyColumn(
            modifier       = Modifier
                .weight(1f)
                .padding(horizontal = DsSpacing.lg),
            contentPadding = PaddingValues(top = DsSpacing.xs, bottom = DsSpacing.xxl)
        ) {
            item {
                Card(
                    modifier  = Modifier.fillMaxWidth(),
                    shape     = com.distrigo.app.ui.common.TicketShape(),
                    colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
                    elevation = CardDefaults.cardElevation(0.dp)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        // Client Row
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(DsShapes.pill)
                                    .background(if (isDelivered) DsColors.SurfaceSunken else DsColors.PrimaryLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Person,
                                    contentDescription = null,
                                    tint = if (isDelivered) DsColors.TextTertiary else DsColors.Primary
                                )
                            }
                            Spacer(Modifier.width(DsSpacing.md))
                            Column {
                                Text(displayVente.client_name, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
                                Text(com.distrigo.app.core.format.AppDates.shownIsoDay(BusinessDates.localDay(displayVente.created_at)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            }
                        }

                        Spacer(Modifier.height(DsSpacing.md))
                        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                        Spacer(Modifier.height(DsSpacing.md))

                        Text(
                            (displayVente.items?.size ?: displayVente.items_count ?: 0).let { pluralStringResource(R.plurals.ventes_detail_items, it, it) },
                            fontSize      = DsTextSize.caption,
                            fontWeight    = FontWeight.Bold,
                            color         = DsColors.TextSecondary,
                            letterSpacing = 1.sp
                        )
                        Spacer(Modifier.height(DsSpacing.sm))

                        displayVente.items?.let { itemsList ->
                            itemsList.forEachIndexed { index, item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = DsSpacing.sm),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(DsShapes.small)
                                            .background(if (isDelivered) DsColors.SurfaceSunken else DsColors.PrimaryLight),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.ShoppingCart,
                                            contentDescription = null,
                                            tint     = if (isDelivered) DsColors.TextTertiary else DsColors.Primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(DsSpacing.md))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.product_name, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary, maxLines = 1)
                                        Text(
                                            stringResource(R.string.common_qty_times_price, quantityText(item.quantity, item.unit_type).asString(), money.da(item.unit_price)),
                                            fontSize = DsTextSize.caption,
                                            color    = DsColors.TextSecondary
                                        )
                                    }
                                    Text(
                                        money.da(item.total_price),
                                        fontSize   = DsTextSize.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color      = DsColors.PrimaryDark
                                    )
                                }
                                if (index < itemsList.size - 1) {
                                    HorizontalDivider(color = DsColors.Border, thickness = 0.5.dp)
                                }
                            }
                        }

                        Spacer(Modifier.height(DsSpacing.md))
                        HorizontalDivider(color = DsColors.Border, thickness = 2.dp)
                        Spacer(Modifier.height(DsSpacing.md))

                        // With a remise (docs/remise_plan.md): the lines' total and what it took off, above what is to
                        // be paid — the receipt's own order
                        if (displayVente.remise > 0) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_label_total), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
                                Text(money.da(displayVente.gross), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
                            }
                            Spacer(Modifier.height(DsSpacing.xs))
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                val percent = displayVente.remise_pct
                                Text(
                                    if (percent != null) stringResource(R.string.common_remise_line_percent, com.distrigo.app.core.format.percentText(com.distrigo.app.data.model.Remise.percentFigure(percent)))
                                    else stringResource(R.string.common_remise_line),
                                    fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary
                                )
                                Text(
                                    stringResource(R.string.common_remise_minus_amount, money.da(displayVente.remise)),
                                    fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.Success
                                )
                            }
                            Spacer(Modifier.height(DsSpacing.sm))
                        }

                        // Total Row: what is to be paid — « NET À PAYER » once a remise was taken off
                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment     = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(if (displayVente.remise > 0) R.string.ventes_detail_net_to_pay else R.string.ventes_detail_total),
                                // In Arabic, « المجموع » is the size of « المبلغ المدفوع » and « الباقي » under it (the owner, 2026-10-29)
                                fontSize      = if (arabic) DsTextSize.bodySmall else DsTextSize.caption,
                                fontWeight    = FontWeight.Bold,
                                color         = if (isDelivered) DsColors.TextPrimary else DsColors.Primary,
                                letterSpacing = if (arabic) 0.sp else 1.sp
                            )
                            Text(
                                money.da(displayVente.total),
                                fontSize   = DsTextSize.headline,
                                fontWeight = FontWeight.ExtraBold,
                                color      = DsColors.PrimaryDark
                            )
                        }

                        Spacer(Modifier.height(DsSpacing.md))

                        // Payment Rows: what was paid with it, what later payments settled — spent on the party's
                        // documents oldest first — and what is left (REP-02)
                        val montantPaye = displayVente.montant_paye ?: 0.0
                        val reste       = displayVente.reste ?: (displayVente.total - montantPaye)
                        val settledLater = displayVente.total - montantPaye - reste

                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment     = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.ventes_paid_at_sale), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Success)
                            Text(money.da(montantPaye), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Success)
                        }

                        Spacer(Modifier.height(DsSpacing.sm))

                        if (com.distrigo.app.data.model.Amount.owing(settledLater)) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_settled_later), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Success)
                                Text(money.da(settledLater), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Success)
                            }
                            Spacer(Modifier.height(DsSpacing.sm))
                        }

                        // Owed to the half centime: 450.45 paid on 450.45000000000005 is settled (FIN-05)
                        if (com.distrigo.app.data.model.Amount.owing(reste)) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_label_remaining), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                                Text(money.da(reste), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                            }
                        } else {
                            // Paid above the total: the advance said with the stamp (owner, FIN-05 D4)
                            com.distrigo.app.data.model.Amount.advanceOf(displayVente.total, montantPaye)?.let { advance ->
                                com.distrigo.app.ui.common.PaidAdvanceRow(advance, labelSize = DsTextSize.bodySmall)
                                Spacer(Modifier.height(DsSpacing.sm))
                            }
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                com.distrigo.app.ui.common.PaidStamp()
                            }
                        }

                        displayVente.note?.takeIf { it.isNotBlank() }?.let { note ->
                            Spacer(Modifier.height(DsSpacing.md))
                            HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                            Spacer(Modifier.height(DsSpacing.sm))
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(16.dp))
                                Text(
                                    note,
                                    fontSize  = DsTextSize.caption,
                                    color     = DsColors.TextSecondary,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Bottom Area ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick  = { showReceiptPreview = true },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape    = DsShapes.medium,
                border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border),
                // Both buttons split the row evenly, so ButtonDefaults' 24dp-per-side content
                // padding costs more than the longer label can spare. Trimmed on both, so the
                // two stay identical.
                contentPadding = PaddingValues(horizontal = DsSpacing.sm, vertical = DsSpacing.xs)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, tint = DsColors.TextPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.common_action_preview_print),
                    fontSize   = DsTextSize.bodySmall,
                    color      = DsColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines   = 1,
                    softWrap   = false
                )
            }
            OutlinedButton(
                onClick  = { showShareOptions = true },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape    = DsShapes.medium,
                border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border),
                // Both buttons split the row evenly, so ButtonDefaults' 24dp-per-side content
                // padding costs more than the longer label can spare. Trimmed on both, so the
                // two stay identical.
                contentPadding = PaddingValues(horizontal = DsSpacing.sm, vertical = DsSpacing.xs)
            ) {
                Icon(Icons.Default.Share, contentDescription = null, tint = DsColors.TextPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.common_action_share),
                    fontSize   = DsTextSize.bodySmall,
                    color      = DsColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines   = 1,
                    softWrap   = false
                )
            }
        }

        if (!isDelivered) {
            Button(
                onClick = license.guarded {
                    isDelivering = true
                    viewModel.deliverVente(
                        id        = displayVente.id,
                        onSuccess = {
                            isDelivering = false
                            onDelivered()
                        },
                        onError = { isDelivering = false }
                    )
                },
                enabled  = !isDelivering,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                    .height(52.dp),
                shape  = DsShapes.large,
                colors = ButtonDefaults.buttonColors(containerColor = DsColors.Success)
            ) {
                if (isDelivering) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(DsSpacing.sm))
                    Text(stringResource(R.string.ventes_mark_delivered), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment     = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.ventes_delivered_saved), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = DsColors.TextSecondary)
            }
        }
    }
}

/** Payment status derived the same way as the "Filtres" payment filter, for the corner ribbon. */
private fun paymentStatusOf(vente: Vente): String =
    com.distrigo.app.data.model.PaymentState.keyOf(com.distrigo.app.data.model.PaymentState.ofDocument(vente.total, vente.montant_paye, vente.reste))

/**
 * Same shape as the Tournée's bon rows, line for line.
 *
 * Three lists show the same kind of record and used to lay it out three ways. The Tournée row is
 * the one that reads fastest, so it is the one the other two follow: number, then who, then the
 * quiet meta line; amount and payment on the right, kept clear of the ribbon.
 *
 * The two status signals swap places to match it. The ribbon carries fulfilment — whether the
 * goods have moved — and the pill carries money. Before this the two screens had them the other
 * way round from the Tournée, so the same colour in the same corner meant different things
 * depending on which list you were looking at.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VenteCard(vente: Vente, onClick: () -> Unit, onLongClick: () -> Unit) {
    val money = LocalMoneyFormatter.current
    val isDelivered = vente.status == "delivered"
    val (ribbonLabel, ribbonColor) =
        if (isDelivered) stringResource(R.string.ventes_ribbon_delivered) to DsColors.Success else stringResource(R.string.ventes_ribbon_pending) to DsColors.Warning
    val (statut, statusColor, statusColorLight) = when (paymentStatusOf(vente)) {
        "paye"    -> Triple(stringResource(R.string.common_status_paid),    DsColors.Success, DsColors.SuccessLight)
        "partiel" -> Triple(stringResource(R.string.common_status_partial), DsColors.Warning, DsColors.WarningLight)
        else      -> Triple(stringResource(R.string.common_status_unpaid),  DsColors.Danger,  DsColors.DangerLight)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.large)
            .combinedClickable(
                onClick     = { onClick() },
                onLongClick = { onLongClick() }
            )
    ) {
        Row(
            modifier          = Modifier.fillMaxWidth().padding(DsSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Kept from this card's older layout: unlike the Tournée, these lists are scanned by
            // who the record is for across hundreds of rows, and the face is how you find them.
            EntityAvatar(
                name     = vente.client_name,
                imageUri = vente.client_image_uri,
                size     = 42.dp
            )
            Spacer(Modifier.width(DsSpacing.md))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    vente.numberLabel,
                    fontSize   = DsTextSize.caption,
                    fontWeight = FontWeight.Medium,
                    color      = DsColors.TextSecondary
                )
                Text(
                    vente.client_name,
                    fontSize   = DsTextSize.body,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.TextPrimary,
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis
                )
                Text(
                    (vente.items_count ?: vente.items?.size ?: 0).let { pluralStringResource(R.plurals.ventes_card_items_time, it, it, formatOrderTime(vente.created_at)) },
                    fontSize = DsTextSize.caption,
                    color    = DsColors.TextSecondary
                )
            }

            // Inset past the ribbon, which is drawn over this row and would otherwise take the
            // end of the amount with it.
            Column(
                horizontalAlignment = Alignment.End,
                modifier            = Modifier.padding(end = 28.dp)
            ) {
                Text(
                    money.da(vente.total),
                    fontSize   = DsTextSize.body,
                    fontWeight = FontWeight.Bold,
                    color      = DsColors.PrimaryDark
                )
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