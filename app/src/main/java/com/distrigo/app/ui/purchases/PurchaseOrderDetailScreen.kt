package com.distrigo.app.ui.purchases

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.data.model.numberLabel
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import com.distrigo.app.data.model.PurchaseOrder
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.products.ProductViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.ui.components.ReceiptPreviewSheet
import com.distrigo.app.ui.components.ShareOptionsSheet
import com.distrigo.app.ui.components.toReceiptData
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Share
import androidx.compose.ui.unit.sp
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
@Composable
fun PurchaseOrderDetailScreen(
    order      : PurchaseOrder,
    onBack     : () -> Unit,
    onEdit     : () -> Unit,
    onReceived : () -> Unit,
    viewModel  : PurchaseViewModel,
    productViewModel: ProductViewModel = hiltViewModel(),
    businessViewModel: com.distrigo.app.ui.settings.receipt.BusinessSettingsViewModel = hiltViewModel()
) {
    val money = LocalMoneyFormatter.current
    val context = LocalContext.current
    val selectedOrder by viewModel.selectedOrder.collectAsStateWithLifecycle()
    // Id-guarded: `selectedOrder` is shared across the whole Achats graph and refreshed
    // asynchronously, so between this screen composing and `loadOrderDetail` returning it still
    // holds whichever bon was opened last. Reading it unguarded computed `isReceived` from the
    // wrong bon, and the overflow menu offered "Rouvrir le bon" on a pending one (and vice versa).
    // `order` is the correct bon from the list, so the fallback is always right.
    val displayOrder  = selectedOrder?.takeIf { it.id == order.id } ?: order
    val isReceived    = bonChange(displayOrder.status) == BonChange.REOPEN
    // The status read from the database, not the list's copy: right after a reception the list can still say
    // « En attente », and « Modifier » offered then could not be saved. Until it is read, neither is offered.
    val statusLoaded  = selectedOrder?.id == order.id
    val reopenFailed  = stringResource(R.string.purchases_reopen_failed)
    val receiveFailed = stringResource(R.string.purchases_receive_failed)
    var isLoading     by remember { mutableStateOf(false) }
    var showReceiveDialog by remember { mutableStateOf(false) }
    var showReopenDialog  by remember { mutableStateOf(false) }
    var showDeleteDialog  by remember { mutableStateOf(false) }
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    var showReceiptPreview by remember { mutableStateOf(false) }
    var showShareOptions    by remember { mutableStateOf(false) }
    var deleteError       by remember { mutableStateOf("") }
    // A reopen or a reception the repository refused — strict stock, most often — said in a
    // dialog instead of the button quietly doing nothing: (title, message).
    var actionError       by remember { mutableStateOf<Pair<String, String>?>(null) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    actionError?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = { actionError = null },
            icon             = { Icon(Icons.Default.Warning, contentDescription = null, tint = DsColors.Danger) },
            title            = { Text(title) },
            text             = { Text(message, fontSize = DsTextSize.bodySmall) },
            confirmButton    = { TextButton(onClick = { actionError = null }) { Text(stringResource(R.string.common_action_ok)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    if (showReopenDialog) {
        ReopenOrderDialog(
            onConfirm = {
                showReopenDialog = false
                isLoading = true
                viewModel.reopenOrder(
                    id        = displayOrder.id,
                    onSuccess = {
                        isLoading = false
                        onEdit()
                    },
                    onError   = { error ->
                        isLoading = false
                        actionError = reopenFailed to error
                    }
                )
            },
            onDismiss = { showReopenDialog = false }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false; deleteError = "" },
            title = { Text(stringResource(R.string.purchases_delete_title)) },
            text  = {
                Column {
                    Text(stringResource(R.string.purchases_delete_body_short, displayOrder.numberLabel))
                    if (deleteError.isNotEmpty()) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Text(deleteError, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteOrder(
                        id        = displayOrder.id,
                        onSuccess = {
                            showDeleteDialog = false
                            onBack()
                        },
                        onError = { error ->
                            deleteError = error
                        }
                    )
                }) {
                    Text(stringResource(R.string.common_action_delete), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false; deleteError = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // The business header comes from the database; a receipt opens once it has loaded.
    val business by businessViewModel.settings.collectAsStateWithLifecycle()

    if (showReceiptPreview) business?.let { business ->
        ReceiptPreviewSheet(
            receipt          = displayOrder.toReceiptData(business),
            onDismiss        = { showReceiptPreview = false },
            onShareRequested = {
                showReceiptPreview = false
                showShareOptions    = true
            }
        )
    }

    if (showShareOptions) business?.let { business ->
        ShareOptionsSheet(
            receipt   = displayOrder.toReceiptData(business),
            onDismiss = { showShareOptions = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceSunken)
    ) {
        // ── Header (Outside Ticket) ──
        DsTopAppBar(
            title          = displayOrder.numberLabel,
            subtitle       = displayOrder.supplier_name,
            leading        = DsTopBarLeading.Back({ onBack() }),
            // Painted on SurfaceSunken like the vente ticket, so the bar matches.
            containerColor = DsColors.SurfaceSunken
        ) {
            Box(
                modifier = Modifier
                    .clip(DsShapes.pill)
                    .background(if (isReceived) DsColors.SurfaceSunken else DsColors.WarningLight)
                    .padding(horizontal = DsSpacing.sm, vertical = 4.dp)
            ) {
                Text(
                    stringResource(if (isReceived) R.string.purchases_status_received else R.string.purchases_status_pending),
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = if (isReceived) DsColors.TextSecondary else DsColors.Warning
                )
            }
            Spacer(Modifier.width(DsSpacing.sm))

            Box {
                IconButton(onClick = { overflowMenuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_cd_options))
                }
                DropdownMenu(
                    expanded = overflowMenuExpanded,
                    onDismissRequest = { overflowMenuExpanded = false }
                ) {
                    if (!statusLoaded) {
                        // Neither « Rouvrir » nor « Modifier » until the bon's own status is known
                    } else if (isReceived) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.purchases_reopen_order), color = DsColors.Warning) },
                            leadingIcon = { Icon(Icons.Default.LockOpen, contentDescription = null, tint = DsColors.Warning) },
                            onClick = {
                                overflowMenuExpanded = false
                                license.runOrExplain { showReopenDialog = true }
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.common_action_edit), color = DsColors.Primary) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = DsColors.Primary) },
                            onClick = {
                                overflowMenuExpanded = false
                                license.runOrExplain(onEdit)
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger) },
                        onClick = {
                            overflowMenuExpanded = false
                            license.runOrExplain { showDeleteDialog = true }
                        }
                    )
                }
            }
        }

        LazyColumn(
            contentPadding      = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
            modifier            = Modifier.weight(1f)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = DsSpacing.xxl),
                    shape = com.distrigo.app.ui.common.TicketShape(),
                    colors = CardDefaults.cardColors(containerColor = DsColors.Surface),
                    elevation = CardDefaults.cardElevation(0.dp)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        // Supplier Row
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(DsShapes.pill)
                                    .background(if (isReceived) DsColors.SurfaceSunken else DsColors.PrimaryLight),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Business, contentDescription = null, tint = if (isReceived) DsColors.TextTertiary else DsColors.Primary)
                            }
                            Spacer(Modifier.width(DsSpacing.md))
                            Column {
                                Text(displayOrder.supplier_name, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
                                Text(com.distrigo.app.core.format.AppDates.shownIsoDay(displayOrder.date), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            }
                        }

                        Spacer(Modifier.height(DsSpacing.md))
                        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                        Spacer(Modifier.height(DsSpacing.md))

                        Text(
                            (displayOrder.items?.size ?: 0).let { n -> pluralStringResource(R.plurals.ventes_detail_items, n, n) },
                            fontSize   = DsTextSize.caption,
                            fontWeight = FontWeight.Bold,
                            color      = DsColors.TextSecondary,
                            letterSpacing = 1.sp
                        )
                        Spacer(Modifier.height(DsSpacing.sm))

                        displayOrder.items?.let { itemsList ->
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
                                            .background(if (isReceived) DsColors.SurfaceSunken else DsColors.PrimaryLight),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = if (isReceived) DsColors.TextTertiary else DsColors.Primary, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(DsSpacing.md))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.product_name, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary, maxLines = 1)
                                        Text(
                                            stringResource(R.string.common_qty_times_price, quantityText(item.quantity, item.unit_type).asString(), money.da(item.unit_cost)),
                                            fontSize = DsTextSize.caption,
                                            color    = DsColors.TextSecondary
                                        )
                                    }
                                    Text(
                                        money.da(item.total_cost),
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

                        // With the supplier's remise (docs/remise_plan.md, R5): the lines' total and what it took off, above
                        // what is to be paid — the receipt's own order, as on a sale
                        if (displayOrder.remise > 0) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_label_total), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
                                Text(money.da(displayOrder.gross), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
                            }
                            Spacer(Modifier.height(DsSpacing.xs))
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                val percent = displayOrder.remise_pct
                                Text(
                                    if (percent != null) stringResource(R.string.common_remise_line_percent, com.distrigo.app.core.format.percentText(com.distrigo.app.data.model.Remise.percentFigure(percent)))
                                    else stringResource(R.string.common_remise_line),
                                    fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary
                                )
                                Text(
                                    stringResource(R.string.common_remise_minus_amount, money.da(displayOrder.remise)),
                                    fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.Success
                                )
                            }
                            Spacer(Modifier.height(DsSpacing.sm))
                        }

                        // Total Row: what is to be paid — « NET À PAYER » once a remise was taken off
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                stringResource(if (displayOrder.remise > 0) R.string.ventes_detail_net_to_pay else R.string.ventes_detail_total),
                                fontSize = DsTextSize.caption, fontWeight = FontWeight.Bold, color = if (isReceived) DsColors.TextPrimary else DsColors.Primary, letterSpacing = 1.sp
                            )
                            Text(money.da(displayOrder.total), fontSize = DsTextSize.headline, fontWeight = FontWeight.ExtraBold, color = DsColors.PrimaryDark)
                        }

                        Spacer(Modifier.height(DsSpacing.md))

                        // Payment Rows: what was paid with it, what later payments settled — spent on the party's
                        // documents oldest first — and what is left (REP-02)
                        val montantPaye = displayOrder.montant_paye ?: 0.0
                        val reste       = displayOrder.reste ?: (displayOrder.total - montantPaye)
                        val settledLater = displayOrder.total - montantPaye - reste

                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.purchases_paid_with_bon), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Success)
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
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_label_remaining), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                                Text(money.da(reste), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                            }
                        } else {
                            // Paid above the total: the advance said with the stamp (owner, FIN-05 D4)
                            com.distrigo.app.data.model.Amount.advanceOf(displayOrder.total, montantPaye)?.let { advance ->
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

                        displayOrder.note?.takeIf { it.isNotBlank() }?.let { note ->
                            Spacer(Modifier.height(DsSpacing.md))
                            HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                            Spacer(Modifier.height(DsSpacing.sm))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(16.dp))
                                Text(note, fontSize = DsTextSize.caption, color = DsColors.TextSecondary, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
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
                modifier = Modifier.weight(1f).height(48.dp),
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
                modifier = Modifier.weight(1f).height(48.dp),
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

        if (!isReceived) {
            Button(
                onClick  = license.guarded { showReceiveDialog = true },
                enabled  = !isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                    .height(52.dp),
                shape    = DsShapes.large,
                colors   = ButtonDefaults.buttonColors(containerColor = DsColors.Success)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(DsSpacing.sm))
                    Text(stringResource(R.string.purchases_mark_received), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.purchases_finalized), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = DsColors.TextSecondary)
            }
        }

        if (showReceiveDialog) {
            AlertDialog(
                onDismissRequest = { showReceiveDialog = false },
                title = { Text(stringResource(R.string.purchases_confirm_receive_title), fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text(
                            stringResource(R.string.purchases_confirm_receive_body),
                            fontSize = DsTextSize.bodySmall,
                            color = DsColors.TextSecondary
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showReceiveDialog = false
                            isLoading = true
                            viewModel.receiveOrder(
                                id        = displayOrder.id,
                                onSuccess = {
                                    onReceived()
                                },
                                onError   = { error ->
                                    isLoading = false
                                    actionError = receiveFailed to error
                                }
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DsColors.Success)
                    ) { Text(stringResource(R.string.common_action_confirm)) }
                },
                dismissButton = {
                    TextButton(onClick = { showReceiveDialog = false }) { Text(stringResource(R.string.common_action_cancel)) }
                },
                containerColor    = DsColors.Surface,
                titleContentColor = DsColors.TextPrimary,
                textContentColor  = DsColors.TextSecondary
            )
        }
    }
}
