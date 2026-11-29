package com.distrigo.app.ui.purchases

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.PurchaseDraft
import com.distrigo.app.data.model.PurchaseOrder
import com.distrigo.app.ui.common.EntityAvatar
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsTopBarRootActions
import com.distrigo.app.ui.designsystem.DsTopBarSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsSelectorField
import com.distrigo.app.ui.common.SearchableSelectList
import com.distrigo.app.ui.common.FilterSheet
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.core.text.UiText
import com.distrigo.app.ui.common.fieldTouchBounds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PurchasesScreen(
    viewModel          : PurchaseViewModel = hiltViewModel(),
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},

    modifier           : Modifier = Modifier,
    onFullScreenChange : (Boolean) -> Unit = {},
    onAddOrder         : () -> Unit = {},
    onEditOrder        : (Int) -> Unit = {},
    onOrderClick       : (Int) -> Unit = {},
    onResumeDraft      : (PurchaseDraft) -> Unit = {},
    onOpenBrouillons   : () -> Unit = {}
) {
    // Paged: only the rows near the screen are loaded, from a query that already applies the search
    // and the filters. The count and the supplier choices come from their own queries for that reason.
    val pagedOrders = viewModel.pagedOrders.collectAsLazyPagingItems()
    val orderCount  by viewModel.orderCount.collectAsStateWithLifecycle()
    val drafts      by viewModel.drafts.collectAsStateWithLifecycle()

    var showDraftsSheet by remember { mutableStateOf(false) }

    var longPressOrder   by remember { mutableStateOf<PurchaseOrder?>(null) }
    // « Rouvrir le bon » from the long-press: confirmed, then the edit form opens on the reopened bon
    var reopenOrder      by remember { mutableStateOf<PurchaseOrder?>(null) }
    var reopenError      by remember { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    var deleteError      by remember { mutableStateOf("") }

    // ── Local UI state (لا تُحفظ في ViewModel) ──
    var showFilterSheet    by remember { mutableStateOf(false) }
    var showDateFromPicker by remember { mutableStateOf(false) }
    var showDateToPicker   by remember { mutableStateOf(false) }
    val dateFromState      = rememberDatePickerState()
    val dateToState        = rememberDatePickerState()
    val listState          = rememberLazyListState()

    // ── Suppliers list: every supplier with at least one bon ──
    val supplierChoices by viewModel.orderSuppliers.collectAsStateWithLifecycle()
    val suppliers = remember(supplierChoices) { supplierChoices.map { it.id to it.name } }

    val hasActiveFilters = viewModel.filterReceptionStatus != null ||
            viewModel.filterPaymentStatus != null ||
            viewModel.filterSupplierId != null ||
            viewModel.filterDateFrom != null ||
            viewModel.filterDateTo != null

    reopenOrder?.let { order ->
        ReopenOrderDialog(
            onConfirm = {
                reopenOrder = null
                viewModel.reopenOrder(
                    id        = order.id,
                    onSuccess = { onEditOrder(order.id) },
                    onError   = { error -> reopenError = error }
                )
            },
            onDismiss = { reopenOrder = null }
        )
    }
    reopenError?.let { error ->
        AlertDialog(
            onDismissRequest = { reopenError = null },
            icon             = { Icon(Icons.Default.Warning, contentDescription = null, tint = DsColors.Danger) },
            title            = { Text(stringResource(R.string.purchases_reopen_failed)) },
            text             = { Text(error, fontSize = DsTextSize.bodySmall) },
            confirmButton    = { TextButton(onClick = { reopenError = null }) { Text(stringResource(R.string.common_action_ok)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Long Press Dialog ──
    longPressOrder?.let { order ->
        if (showDeleteDialog) {
            AlertDialog(
                onDismissRequest = {
                    showDeleteDialog = false; longPressOrder = null; deleteError = ""
                },
                title = { Text(stringResource(R.string.purchases_delete_title)) },
                text = {
                    Column {
                        Text(stringResource(R.string.purchases_delete_body, order.numberLabel, order.supplier_name))
                        if (deleteError.isNotEmpty()) {
                            Spacer(Modifier.height(DsSpacing.sm))
                            Text(deleteError, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.deleteOrder(
                            id = order.id,
                            onSuccess = {
                                showDeleteDialog = false
                                longPressOrder   = null
                                deleteError      = ""
                            },
                            onError = { err -> deleteError = err }
                        )
                    }) {
                        Text(stringResource(R.string.common_action_delete), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDeleteDialog = false; longPressOrder = null; deleteError = ""
                    }) {
                        Text(stringResource(R.string.common_action_cancel))
                    }
                },
                containerColor    = DsColors.Surface,
                titleContentColor = DsColors.TextPrimary,
                textContentColor  = DsColors.TextSecondary
            )
        } else {
            AlertDialog(
                onDismissRequest = { longPressOrder = null },
                title            = { Text(order.numberLabel) },
                confirmButton    = {},
                dismissButton    = {},
                icon             = null,
                properties       = androidx.compose.ui.window.DialogProperties(),
                shape            = DsShapes.large,
                containerColor   = DsColors.Surface,
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                        // « Modifier », or « Rouvrir le bon » on a received one: it cannot be edited in place (bonChange)
                        val reopen = bonChange(order.status) == BonChange.REOPEN
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .background(if (reopen) DsColors.WarningLight else DsColors.PrimaryLight)
                                .clickable {
                                    if (reopen) {
                                        license.runOrExplain { reopenOrder = order; longPressOrder = null }
                                    } else {
                                        longPressOrder = null
                                        license.runOrExplain { onEditOrder(order.id) }
                                    }
                                }
                                .padding(14.dp),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
                        ) {
                            Icon(
                                if (reopen) Icons.Default.LockOpen else Icons.Default.Edit,
                                contentDescription = null,
                                tint     = if (reopen) DsColors.Warning else DsColors.Primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                stringResource(if (reopen) R.string.purchases_reopen_order else R.string.purchases_edit_title),
                                fontSize   = DsTextSize.body,
                                color      = if (reopen) DsColors.Warning else DsColors.Primary,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        // زر الحذف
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
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint     = DsColors.Danger,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                stringResource(R.string.purchases_delete_order),
                                fontSize   = DsTextSize.body,
                                color      = DsColors.Danger,
                                fontWeight = FontWeight.Medium
                            )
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
        var supplierPicker by remember { mutableStateOf(false) }
        // Back goes from the supplier list to the filters, then closes the sheet: see FilterSheet.
        FilterSheet(
            onDismiss   = { showFilterSheet = false },
            listShown   = supplierPicker,
            onCloseList = { supplierPicker = false }
        ) {
            val filtersScroll = rememberScrollState()

            // The supplier list takes this sheet's place rather than opening a sheet of its own: a second
            // sheet is a second window, ~45 ms of the opening frame (see SearchableSelectList). The filters'
            // scroll is kept outside the switch, so coming back finds them where they were.
            if (supplierPicker) SearchableSelectList(
                title       = stringResource(R.string.purchases_select_supplier),
                items       = suppliers,
                itemLabel   = { it.second },
                itemKey     = { it.first },
                isSelected  = { it.first == viewModel.filterSupplierId },
                allLabel    = stringResource(R.string.common_all_suppliers),
                allSelected = viewModel.filterSupplierId == null,
                onSelectAll = { viewModel.filterSupplierId = null; supplierPicker = false },
                onSelect    = { viewModel.filterSupplierId = it.first; supplierPicker = false },
                onBack      = { supplierPicker = false },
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
                Text(stringResource(R.string.purchases_filter_order_status), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    listOf<Pair<String?, String>>(
                        null to stringResource(R.string.common_filter_all),
                        "pending" to stringResource(R.string.purchases_status_pending),
                        "received" to stringResource(R.string.purchases_status_received)
                    ).forEach { (value, label) ->
                        val active = viewModel.filterReceptionStatus == value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(DsShapes.medium)
                                .background(if (active) DsColors.PrimaryDark else DsColors.Surface)
                                .border(1.dp, if (active) DsColors.PrimaryDark else DsColors.Border, DsShapes.medium)
                                .clickable { viewModel.filterReceptionStatus = value }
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
                                .background(if (active) DsColors.PrimaryDark else DsColors.Surface)
                                .border(1.dp, if (active) DsColors.PrimaryDark else DsColors.Border, DsShapes.medium)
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

                // ── المورد ──
                Text(stringResource(R.string.common_label_supplier), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
                // A searchable list, not a dropdown, which would build every supplier the moment it
                // opens — see SearchableSelectList.
                DsSelectorField(
                    label       = null,
                    value       = suppliers.find { it.first == viewModel.filterSupplierId }?.second.orEmpty(),
                    placeholder = stringResource(R.string.common_all_suppliers),
                    onClick     = { supplierPicker = true }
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

                // ── أزرار التطبيق والإعادة ──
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
                        Text(stringResource(R.string.common_action_apply_count, orderCount ?: 0), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    // Swipe-to-receive: the "Annuler" snackbar, and a scope that outlives the swiped row.
    val swipeSnackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_action_cancel)
    val swipeScope    = rememberCoroutineScope()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // The tab roots are the only screens with no back arrow, so the menu takes the
            // leading slot and the global controls take the trailing one.
            DsTopAppBar(
                title   = stringResource(R.string.nav_achats),
                licenseBanner = true,
                leading = onOpenMenu?.let { DsTopBarLeading.Menu(it) } ?: DsTopBarLeading.None,
                size    = DsTopBarSize.Large
            ) {
                DsTopBarRootActions(
                    onNotificationsClick = onNotificationsClick,
                    onProfileClick       = onProfileClick
                )
            }

            // ── Search bar ──
            DsCompactSearchField(
                value         = viewModel.searchQuery,
                onValueChange = { viewModel.searchQuery = it },
                placeholder   = stringResource(R.string.purchases_search_order),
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
                // عداد النتائج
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
                        orderCount?.let { pluralStringResource(R.plurals.tournees_bons_count, it, it) } ?: "…",
                        fontSize   = DsTextSize.caption,
                        fontWeight = FontWeight.SemiBold,
                        color      = DsColors.TextSecondary
                    )
                }

                // Brouillons live beside the Bons count rather than in a tab strip: they are a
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

                // زر الفلترة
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
                    // نقطة عند وجود فلتر نشط
                    if (hasActiveFilters) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(DsColors.Primary)
                        )
                    }
                }
            }

            Spacer(Modifier.height(DsSpacing.sm))

            // ── Loading, error, empty, or the list ──
            val refresh = pagedOrders.loadState.refresh
            if (pagedOrders.itemCount == 0 && refresh is LoadState.Loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DsColors.Primary)
                }
            } else if (pagedOrders.itemCount == 0 && refresh is LoadState.Error) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(refresh.error.message ?: stringResource(R.string.common_load_error), color = DsColors.Danger)
                }
            } else if (pagedOrders.itemCount == 0) {
                // ── Empty State ──
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // The hint only when there is really nothing yet, not when a search or filter found nothing
                    com.distrigo.app.ui.common.EmptyState(
                        illustration = R.drawable.empty_achats,
                        title        = stringResource(R.string.purchases_empty),
                        hint         = stringResource(R.string.empty_hint_achats).takeIf { viewModel.searchQuery.isBlank() && !hasActiveFilters },
                    )
                }
            } else {
                // ── List ──
                ScrollToTopBox(listState, Modifier.weight(1f), ScrollTopClearance.BottomBar) {
                LazyColumn(
                    state               = listState,
                    contentPadding      = PaddingValues(start = DsSpacing.lg, top = DsSpacing.xs, end = DsSpacing.lg, bottom = DsSpacing.fabBottomClearance + 56.dp),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.xs),
                    modifier            = Modifier.fillMaxSize()
                ) {
                    // Keyed by bon and by day, so a page loading above or a bon changing below does
                    // not move what is on screen.
                    items(
                        count       = pagedOrders.itemCount,
                        key         = pagedOrders.itemKey { row ->
                            when (row) {
                                is AchatsListItem.DayHeader -> "date_${row.day}"
                                is AchatsListItem.Order     -> row.order.id
                            }
                        },
                        contentType = pagedOrders.itemContentType { row -> row is AchatsListItem.DayHeader }
                    ) { index ->
                        when (val row = pagedOrders[index]) {
                            is AchatsListItem.DayHeader -> Text(
                                text       = formatOrderDate(row.day),
                                fontSize   = DsTextSize.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color      = DsColors.TextSecondary,
                                modifier   = Modifier.padding(vertical = DsSpacing.sm)
                            )
                            is AchatsListItem.Order -> SwipeToConfirm(
                                enabled     = row.order.status != "received",
                                label       = stringResource(R.string.purchases_status_received),
                                icon        = Icons.Default.Inventory2,
                                onConfirmed = received@{
                                    if (license.refuses()) return@received
                                    val order = row.order
                                    viewModel.receiveOrder(
                                        id        = order.id,
                                        onSuccess = {
                                            swipeScope.launch {
                                                swipeSnackbar.showUndo(com.distrigo.app.core.text.AppStrings.write(com.distrigo.app.core.text.UiText.Res(R.string.purchases_marked_received, order.numberLabel)), undoLabel) {
                                                    viewModel.undoReceive(order.id) { err ->
                                                        swipeScope.launch { swipeSnackbar.showSnackbar(err) }
                                                    }
                                                }
                                            }
                                        },
                                        onError   = { err -> swipeScope.launch { swipeSnackbar.showSnackbar(err) } }
                                    )
                                }
                            ) {
                                PurchaseOrderCard(
                                    order   = row.order,
                                    onClick = {
                                        onOrderClick(row.order.id)
                                        viewModel.loadOrderDetail(row.order.id)
                                    },
                                    onLongClick = { longPressOrder = row.order }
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
            contentDescription = stringResource(R.string.purchases_new_title),
            onClick            = { if (drafts.isEmpty()) onAddOrder() else showDraftsSheet = true },
            modifier           = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = DsSpacing.lg, bottom = DsSpacing.fabBottomClearance)
        )

        SnackbarHost(
            hostState = swipeSnackbar,
            modifier  = Modifier.align(Alignment.BottomCenter).padding(bottom = DsSpacing.fabBottomClearance + 64.dp)
        )
    }

    if (showDraftsSheet) {
        BrouillonsSheet(
            drafts     = drafts,
            onResume   = { showDraftsSheet = false; onResumeDraft(it) },
            // Starting a new bon leaves every existing draft exactly where it is.
            onStartNew = { showDraftsSheet = false; onAddOrder() },
            onSeeAll   = { showDraftsSheet = false; onOpenBrouillons() },
            onDismiss  = { showDraftsSheet = false }
        )
    }
}

@Composable
fun UnifiedStatColumn(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(1.dp))
        Text(label, fontSize = DsTextSize.caption, color = Color.White.copy(alpha = 0.85f))
    }
}

/** Payment status derived the same way as the "Filtres" payment filter, for the corner ribbon. */
private fun paymentStatusOf(order: PurchaseOrder): String =
    com.distrigo.app.data.model.PaymentState.keyOf(com.distrigo.app.data.model.PaymentState.ofDocument(order.total, order.montant_paye, order.reste))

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
fun PurchaseOrderCard(order: PurchaseOrder, onClick: () -> Unit, onLongClick: () -> Unit) {
    val money = LocalMoneyFormatter.current
    val isReceived = order.status == "received"
    val (ribbonLabel, ribbonColor) =
        if (isReceived) stringResource(R.string.purchases_ribbon_received) to DsColors.Success else stringResource(R.string.ventes_ribbon_pending) to DsColors.Warning
    val (statut, statusColor, statusColorLight) = when (paymentStatusOf(order)) {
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
                name     = order.supplier_name,
                imageUri = order.supplier_image_uri,
                size     = 42.dp
            )
            Spacer(Modifier.width(DsSpacing.md))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    order.numberLabel,
                    fontSize   = DsTextSize.caption,
                    fontWeight = FontWeight.Medium,
                    color      = DsColors.TextSecondary
                )
                Text(
                    order.supplier_name,
                    fontSize   = DsTextSize.body,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.TextPrimary,
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis
                )
                Text(
                    (order.items_count ?: order.items?.size ?: 0).let { n -> pluralStringResource(R.plurals.ventes_card_items_time, n, n, formatOrderTime(order.created_at)) },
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
                    money.da(order.total),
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

/**
 * Diagonal corner ribbon (à la e-commerce "SALE" badge) for a status flag on a card/row — payment
 * status on the Achats and Dépôt Vente cards, delivery status on the Tournée Vente rows, etc.
 *
 * [edgeReach] is how far the flag reaches along the container's top and right edges — the only
 * knob that controls how compact it looks. The strip is centered on the midpoint of that (top,
 * right) pair, i.e. exactly on the line the flag's hypotenuse should follow, but drawn far longer
 * than [edgeReach] so both of its ends bleed well past the container's actual edges instead of
 * stopping a hair short of them — it's the container's own rounded-shape clip (a Card's Material3
 * Surface, or a plain `Modifier.clip(...)`, both draw with clip = true) that trims the overshoot
 * back down, flush with the straight edges and rounded off at the tip. `wrapContentSize(unbounded
 * = true)` is required so the strip's `.width(90.dp)` actually measures at 90dp instead of being
 * clamped to the [edgeReach] (40dp) box it's centered in — a plain Box passes its own tight
 * constraints down to children, so without this the strip's true ends land barely past the edges
 * (sub-dp), which reads as a floating diamond rather than a ribbon anchored to the corner.
 *
 * Caller must place this as a child of a Box/Card that both clips to a rounded shape and aligns
 * this composable to `Alignment.TopEnd`, so the corner it's centered on is the container's own.
 */
@Composable
fun CornerRibbon(label: String, color: Color, modifier: Modifier = Modifier) {
    val edgeReach = 40.dp
    // TopEnd is the top-left corner in Arabic: the strip slants the other way to lie across it
    val tilt = if (androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -45f else 45f
    Box(modifier = modifier.size(edgeReach), contentAlignment = Alignment.Center) {
        Text(
            text       = label,
            color      = Color.White,
            fontSize   = 7.sp,
            fontWeight = FontWeight.Bold,
            maxLines   = 1,
            textAlign  = TextAlign.Center,
            modifier   = Modifier
                .wrapContentSize(unbounded = true)
                .graphicsLayer { rotationZ = tilt }
                .width(90.dp)
                .background(color)
                .padding(vertical = 2.dp)
        )
    }
}

/**
 * "Aujourd'hui", "Hier", or the day in full. Takes a calendar date or a stored instant; an instant
 * is read in the local zone, so a sale at 00:30 is today's, not yesterday's.
 */
fun formatOrderDate(dateStr: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String =
    com.distrigo.app.core.text.AppStrings.write(orderDateText(dateStr, zone))

/** [formatOrderDate] before it is written: « Aujourd'hui » and « Hier » in the app's language, else the day in full in it. */
fun orderDateText(dateStr: String, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): com.distrigo.app.core.text.UiText {
    return try {
        val date      = java.time.LocalDate.parse(BusinessDates.localDay(dateStr, zone))
        val today     = java.time.LocalDate.now(zone)
        val yesterday = today.minusDays(1)
        when (date) {
            today     -> com.distrigo.app.core.text.UiText.Res(com.distrigo.app.R.string.common_period_today)
            yesterday -> com.distrigo.app.core.text.UiText.Res(com.distrigo.app.R.string.common_period_yesterday)
            else      -> com.distrigo.app.core.text.UiText.Raw(date.format(com.distrigo.app.core.format.AppDates.fullDay()))
        }
    } catch (e: Exception) { com.distrigo.app.core.text.UiText.Raw(dateStr) }
}

fun formatOrderTime(createdAt: String?): String {
    return try {
        if (createdAt.isNullOrEmpty()) return ""
        val instant = java.time.Instant.parse(createdAt)
        val zoneId  = java.time.ZoneId.of("Africa/Algiers")
        val local   = instant.atZone(zoneId).toLocalTime()
        local.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    } catch (e: Exception) { "" }
}