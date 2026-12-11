package com.distrigo.app.ui.clients

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.core.format.westernDigits
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.ui.navigation.DrillTarget
import com.distrigo.app.ui.navigation.LocalDrillDown
import com.distrigo.app.ui.navigation.ShowsRecord
import com.distrigo.app.data.time.BusinessDates
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.distrigo.app.data.model.Client
import com.distrigo.app.data.model.FactureFilter
import com.distrigo.app.ui.common.ElasticUnderlineTabRow
import com.distrigo.app.ui.common.PaymentDialog
import com.distrigo.app.ui.common.ImageCapture
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.components.paging.PagedHistoryScreen
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.purchases.formatOrderDate
import com.distrigo.app.ui.retours.RetourClientListScreen
import com.distrigo.app.ui.retours.RetourClientViewModel
import com.distrigo.app.ui.retours.RetourRow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.distrigo.app.ui.common.QuickActionButton
import com.distrigo.app.ui.common.BalanceAdjustments
import com.distrigo.app.ui.common.BilledCell
import com.distrigo.app.ui.common.PaidCell
import com.distrigo.app.ui.common.SoldeCell
import com.distrigo.app.ui.common.WhatsAppIcon
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.IntOffset
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.data.model.Amount
import androidx.compose.material.icons.automirrored.filled.AssignmentReturn
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import com.distrigo.app.ui.common.fieldTouchBounds
@OptIn(ExperimentalFoundationApi::class)
/** How many of the latest transactions the client's card shows before « Voir tout ». */
private const val FACTURE_PREVIEW = 3

@Composable
fun ClientDetailScreen(
    client           : Client,
    onBack           : () -> Unit,
    onEdit           : () -> Unit,
    onDelete         : () -> Unit,
    onNewVente       : () -> Unit,
    onRetourForm     : () -> Unit,
    onRetourHistory  : () -> Unit,
    onFactureHistory : () -> Unit,
    viewModel        : ClientViewModel = hiltViewModel(),
    retourViewModel  : RetourClientViewModel = hiltViewModel()
) {
    // Live already: the page reads its client by id (PERF-01)
    val currentClient = client
    val drill = LocalDrillDown.current
    ShowsRecord(DrillTarget.Client(client.id))

    val balanceStatus = when {
        Amount.owing(currentClient.balance)     -> "due"
        Amount.inAdvance(currentClient.balance) -> "credit"
        else                                    -> "settled"
    }

    val typeColors = when (currentClient.customer_type) {
        "wholesale" -> DsColors.TagWholesale
        "business" -> DsColors.TagBusiness
        else -> DsColors.TagRetail
    }
    val typeLabel = when (currentClient.customer_type) {
        "wholesale" -> stringResource(R.string.common_client_type_wholesale)
        "business" -> stringResource(R.string.common_client_type_business)
        else -> stringResource(R.string.common_client_type_retail)
    }
    val initials = currentClient.name.split(" ").take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")

    var showPaymentDialog by remember { mutableStateOf(false) }
    var longPressPayment by remember {
        mutableStateOf<com.distrigo.app.data.model.ClientTransaction?>(
            null
        )
    }
    var showDeletePayment by remember { mutableStateOf(false) }
    var showEditPayment by remember { mutableStateOf(false) }
    var editPaymentAmount by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf("") }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showPhotoMenu by remember { mutableStateOf(false) }
    val ledger by viewModel.ledger.collectAsStateWithLifecycle()

    val context = LocalContext.current
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val imageScope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            imageScope.launch {
                val newImageUri = ImageCapture.captureToStore(context, it)
                if (newImageUri == null) {
                    Toast.makeText(context, context.getString(R.string.common_photo_unreadable), Toast.LENGTH_SHORT).show()
                    return@launch
                }
                viewModel.updateClient(
                    id        = currentClient.id,
                    client    = clientToUpdateMap(currentClient, newImageUri),
                    onSuccess = {},
                    onError   = {}
                )
            }
        }
    }




    // This client's returns: count, total and the latest three. It used to load every client's
    // returns and filter them here, on every recomposition.
    val retourPreview by retourViewModel.detailPreview.collectAsStateWithLifecycle()

    // Le tableau de bord fusionné affiche toujours Factures & Retours en même
    // temps que les Infos — les deux doivent donc se charger dès l'ouverture.
    // Only what the dashboard shows is loaded: figures and the latest entries. The full histories
    // are the paged "Voir tout l'historique" screens'.
    LaunchedEffect(Unit) {
        viewModel.loadTransactions(currentClient.id)
        retourViewModel.loadDetailPreview(currentClient.id)
    }

    // ── Payment Dialog ──
    if (showPaymentDialog) {
        PaymentDialog(
            balance   = currentClient.balance,
            onSubmit  = { amount, note, onError, onSuccess ->
                viewModel.addPayment(
                    clientId  = currentClient.id,
                    amount    = amount,
                    note      = note,
                    onSuccess = onSuccess,
                    onError   = onError
                )
            },
            onDismiss = { showPaymentDialog = false }
        )
    }

    // ── Long-press action dialog ──
    // Another account's encaissement, or the business's on a rep's phone: a note, nothing to change (P1.6)
    val paymentLock = com.distrigo.app.ui.common.rememberDocumentLock(longPressPayment?.id) { viewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.ENCAISSEMENT, longPressPayment!!.id) }
    if (longPressPayment != null && paymentLock != null) {
        AlertDialog(
            onDismissRequest = { longPressPayment = null },
            title = { Text(stringResource(R.string.common_payment_options), fontWeight = FontWeight.Bold) },
            text = { com.distrigo.app.ui.common.DocumentLockNote(paymentLock) },
            confirmButton = { TextButton(onClick = { longPressPayment = null }) { Text(stringResource(R.string.common_action_close)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    } else if (longPressPayment != null && !showDeletePayment && !showEditPayment) {
        val payment = longPressPayment!!
        AlertDialog(
            onDismissRequest = { longPressPayment = null },
            title = { Text(stringResource(R.string.common_payment_options), fontWeight = FontWeight.Bold) },
            confirmButton = {
                TextButton(onClick = {
                    editPaymentAmount = com.distrigo.app.data.model.Amount.inputText(payment.amount ?: 0.0)
                    showEditPayment = true
                }) {
                    Text(stringResource(R.string.common_payment_edit_amount), color = DsColors.Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePayment = true }) {
                    Text(stringResource(R.string.common_action_delete), color = DsColors.Danger)
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Delete confirmation dialog ──
    if (longPressPayment != null && showDeletePayment) {
        val payment = longPressPayment!!
        AlertDialog(
            onDismissRequest = { showDeletePayment = false; longPressPayment = null },
            title = { Text(stringResource(R.string.common_payment_delete), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.common_payment_delete_dialog_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePayment(
                            clientId = currentClient.id,
                            paymentId = payment.id,
                            onSuccess = { showDeletePayment = false; longPressPayment = null },
                            onError = {}
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.Danger)
                ) {
                    Text(stringResource(R.string.common_action_delete), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePayment = false; longPressPayment = null }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Edit amount dialog ──
    if (longPressPayment != null && showEditPayment) {
        val payment = longPressPayment!!
        AlertDialog(
            onDismissRequest = { showEditPayment = false; longPressPayment = null; editError = "" },
            title = { Text(stringResource(R.string.common_payment_edit), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    OutlinedTextField(
                        value = editPaymentAmount,
                        onValueChange = { editPaymentAmount = com.distrigo.app.data.model.Amount.sanitizeInput(it); editError = "" },
                        label = { Text(stringResource(R.string.common_label_amount_da)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().fieldTouchBounds(),
                        singleLine = true,
                        isError = editError.isNotEmpty(),
                        shape = DsShapes.medium,
                        colors = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor = DsColors.Primary
                        )
                    )
                    if (editError.isNotEmpty()) {
                        Text(editError, color = DsColors.Danger, fontSize = DsTextSize.caption)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val amount = com.distrigo.app.data.model.Amount.parse(editPaymentAmount)
                        if (amount == null || amount <= 0) {
                            editError = context.getString(R.string.common_payment_invalid_amount)
                            return@Button
                        }
                        viewModel.updatePayment(
                            clientId = currentClient.id,
                            paymentId = payment.id,
                            amount = amount,
                            onSuccess = {
                                showEditPayment = false; longPressPayment = null; editError = ""
                            },
                            onError = { editError = it }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                ) {
                    Text(stringResource(R.string.common_action_confirm), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showEditPayment = false; longPressPayment = null; editError = ""
                }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }




    val pagerState = rememberPagerState(pageCount = { 3 })
    // « Retours » on the card opens its tab
    val tabScope = rememberCoroutineScope()
    val tabTitles = listOf(stringResource(R.string.clients_tab_info), stringResource(R.string.clients_tab_invoices), stringResource(R.string.common_label_returns))

    // A return opened from "Retours récents" shows over the page, as it does over its list.
    var openRetour by remember { mutableStateOf<com.distrigo.app.data.model.RetourClient?>(null) }

    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        // The bar stays put; everything under it scrolls as one page, the way the product detail
        // does. A collapsing header over a pager of short tabs made flings race the header away
        // and then stop dead, and relaid the whole pager out on every frame of it.
        DsTopAppBar(
            title          = stringResource(R.string.common_label_client),
            leading        = DsTopBarLeading.Back(onBack),
            containerColor = DsColors.SurfaceMuted
        ) {
            IconButton(
                onClick  = onDelete,
                modifier = Modifier.size(40.dp).clip(DsShapes.medium).background(DsColors.DangerLight)
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_action_delete), tint = DsColors.Danger, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(DsSpacing.sm))
            IconButton(
                onClick  = onEdit,
                modifier = Modifier.size(40.dp).clip(DsShapes.medium).background(DsColors.PrimaryLight)
            ) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_action_edit), tint = DsColors.Primary, modifier = Modifier.size(20.dp))
            }
            // These are 40dp tinted squares rather than 48dp icon buttons, so they make up the
            // difference to the bar's standard end margin themselves.
            Spacer(Modifier.width(DsSpacing.md))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
            ) {
                    // ── Carte d'identité (dégradé) ──
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.large)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(DsColors.Primary, lerp(DsColors.Primary, Color.Black, 0.35f))
                            )
                        )
                        .padding(DsSpacing.lg)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(76.dp), contentAlignment = Alignment.BottomEnd) {
                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(DsShapes.pill)
                                    .background(Color.White.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                EntityImage(
                                    ref                = currentClient.image_uri,
                                    contentDescription = null,
                                    modifier           = Modifier.fillMaxSize().clip(DsShapes.pill)
                                ) {
                                    Text(initials, fontSize = DsTextSize.headline, fontWeight = FontWeight.Bold, color = Color.White)
                                }
                            }
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(DsShapes.pill)
                                        .background(Color.White)
                                        .clickable(
                                            indication        = null,
                                            interactionSource  = remember { MutableInteractionSource() }
                                        ) { license.runOrExplain { showPhotoMenu = true } },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = stringResource(R.string.clients_cd_photo), tint = DsColors.Primary, modifier = Modifier.size(14.dp))
                                }
                                DropdownMenu(expanded = showPhotoMenu, onDismissRequest = { showPhotoMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.clients_photo_add_new)) },
                                        leadingIcon = { Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = DsColors.Primary) },
                                        onClick = { showPhotoMenu = false; photoPicker.launch("image/*") }
                                    )
                                    if (currentClient.image_uri != null) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.clients_photo_delete_current)) },
                                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger) },
                                            onClick = {
                                                showPhotoMenu = false
                                                viewModel.updateClient(
                                                    id        = currentClient.id,
                                                    client    = clientToUpdateMap(currentClient, null),
                                                    onSuccess = {},
                                                    onError   = {}
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.width(DsSpacing.md))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(currentClient.name, fontSize = DsTextSize.title, fontWeight = FontWeight.Bold, color = Color.White)
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .clip(DsShapes.pill)
                                    .background(Color.White.copy(alpha = 0.22f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(typeLabel, fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }
                            if (!currentClient.phone.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Default.Phone, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(12.dp))
                                    Text(westernDigits(currentClient.phone), fontSize = DsTextSize.bodySmall, color = Color.White.copy(alpha = 0.85f))
                                }
                            }
                            if (!currentClient.commune_name.isNullOrBlank() || !currentClient.wilaya_name.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                val location = com.distrigo.app.ui.common.placeLine(currentClient.commune_name, currentClient.wilaya_name).orEmpty()
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(12.dp))
                                    Text(location, fontSize = DsTextSize.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                                }
                            }
                        }
                    }
                }

                // ── Statistiques (Total facturé / Total payé / Solde) ──
                // Summed in SQL over the client's whole history (see getClientLedgerPreview), not here on
                // every recomposition.
                val totalFacture = ledger.totalFacture
                val totalPaye = ledger.totalPaye

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.large)
                        .background(DsColors.Surface)
                        .border(1.dp, DsColors.Border, DsShapes.large)
                        .padding(DsSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                        BilledCell(modifier = Modifier.weight(1f).fillMaxHeight(), value = totalFacture)
                        PaidCell(modifier = Modifier.weight(1f).fillMaxHeight(), value = totalPaye)
                        // Paying more than billed is an advance, shown as such rather than as a negative debt.
                        SoldeCell(modifier = Modifier.weight(1f).fillMaxHeight(), balance = currentClient.balance)
                    }

                    // What turns "Total facturé − Total payé" into the Solde beside them.
                    BalanceAdjustments(returns = retourPreview.total, onReturns = { tabScope.launch { pagerState.animateScrollToPage(2) } })

                    if (balanceStatus == "due") {
                        Button(
                            onClick        = license.guarded { showPaymentDialog = true },
                            modifier       = Modifier.fillMaxWidth(),
                            shape          = DsShapes.medium,
                            colors         = ButtonDefaults.buttonColors(containerColor = DsColors.Danger),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.clients_pay), color = Color.White, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // ── Actions rapides (rangée défilante horizontalement) ──
                val hasPhone = !currentClient.phone.isNullOrBlank()
                val hasLocation = currentClient.latitude != null && currentClient.longitude != null

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    item {
                        QuickActionButton(icon = Icons.Default.Call, label = stringResource(R.string.tournees_call), tint = DsColors.Success, bg = DsColors.SuccessLight)  {
                            if (hasPhone) {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_DIAL,
                                        Uri.parse("tel:${currentClient.phone}")
                                    )
                                )
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.tournees_no_phone),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    item {
                        QuickActionButton(icon = Icons.Default.Navigation, label = stringResource(R.string.clients_route)) {
                            if (hasLocation) {
                                try {
                                    val uri =
                                        Uri.parse("google.navigation:q=${currentClient.latitude},${currentClient.longitude}")
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            uri
                                        ).apply { setPackage("com.google.android.apps.maps") })
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.tournees_no_maps_app),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.tournees_no_position),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    item {
                        QuickActionButton(icon = WhatsAppIcon, label = "WhatsApp", tint = Color.White, bg = DsColors.WhatsApp) {
                            if (hasPhone) {
                                val digits = westernDigits(currentClient.phone!!).filter { it.isDigit() }
                                try {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://wa.me/$digits")
                                        ).apply { setPackage("com.whatsapp") }
                                    )
                                } catch (e: ActivityNotFoundException) {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://wa.me/$digits")
                                            )
                                        )
                                    } catch (e2: ActivityNotFoundException) {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.clients_no_whatsapp),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.tournees_no_phone),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    item {
                        QuickActionButton(
                            icon = Icons.Default.Receipt,
                            label = stringResource(R.string.clients_new_invoice)
                        ) {
                            onNewVente()
                        }
                    }
                    item {
                        QuickActionButton(icon = Icons.Default.CreditCard, label = stringResource(R.string.clients_versement), tint = DsColors.Success, bg = DsColors.SuccessLight) {
                            license.runOrExplain { showPaymentDialog = true }
                        }
                    }
                    item {
                        QuickActionButton(
                            icon = Icons.AutoMirrored.Filled.AssignmentReturn,
                            label = stringResource(R.string.clients_return)
                        ) {
                            onRetourForm()
                        }
                    }
                    item {
                        Box {
                            QuickActionButton(
                                icon = Icons.Default.MoreHoriz,
                                label = stringResource(R.string.more_title),
                                tint = DsColors.TextSecondary,
                                bg = DsColors.SurfaceSunken
                            ) {
                                showMoreMenu = true
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.clients_edit)) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = null,
                                            tint = DsColors.Primary
                                        )
                                    },
                                    onClick = { showMoreMenu = false; onEdit() }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.clients_delete_title)) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = DsColors.Danger
                                        )
                                    },
                                    onClick = { showMoreMenu = false; onDelete() }
                                )
                            }
                        }
                    }
                }
                }


            ElasticUnderlineTabRow(tabs = tabTitles, pagerState = pagerState)

            // Tabs still swipe sideways inside the one vertical scroll. The pager has no height of
            // its own here: it takes its current page's, so a short tab leaves no blank space under
            // it. Pages sit at the top while two share the screen mid-swipe.
            HorizontalPager(
                state             = pagerState,
                verticalAlignment = Alignment.Top,
                modifier          = Modifier.fillMaxWidth()
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                ) {
                    when (page) {
                        0 -> {
                            // ── Informations ──
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.large)
                                    .background(DsColors.Surface)
                                    .border(1.dp, DsColors.Border, DsShapes.large)
                                    .padding(DsSpacing.lg),
                                verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
                            ) {
                                ClientInfoRow(
                                    icon = Icons.Default.Phone,
                                    label = stringResource(R.string.common_label_phone),
                                    value = currentClient.phone?.takeIf { it.isNotBlank() } ?: stringResource(R.string.clients_not_set))
                                ClientInfoRow(
                                    icon = Icons.Default.LocationOn,
                                    label = stringResource(R.string.common_label_wilaya),
                                    value = com.distrigo.app.ui.common.wilayaShownName(currentClient.wilaya_name?.takeIf { it.isNotBlank() })
                                        ?: stringResource(R.string.clients_not_set_f))
                                ClientInfoRow(
                                    icon = Icons.Default.Map,
                                    label = stringResource(R.string.common_label_commune),
                                    value = com.distrigo.app.ui.common.communeShownName(currentClient.wilaya_name, currentClient.commune_name?.takeIf { it.isNotBlank() })
                                        ?: stringResource(R.string.clients_not_set_f))
                                ClientInfoRow(
                                    icon = Icons.Default.Place,
                                    label = stringResource(R.string.common_label_secteur),
                                    value = currentClient.secteur_name?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.clients_no_secteur),
                                    onClick = currentClient.secteur_id?.let { id -> { drill(DrillTarget.Secteur(id)) } })
                                ClientInfoRow(
                                    icon = Icons.Default.HomeWork,
                                    label = stringResource(R.string.common_label_quartier),
                                    value = currentClient.quartier_name?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.common_no_quartier),
                                    onClick = currentClient.quartier_id?.let { id -> { drill(DrillTarget.Quartier(id)) } })
                                ClientInfoRow(
                                    icon = Icons.Default.Home,
                                    label = stringResource(R.string.clients_address),
                                    value = currentClient.address?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.clients_not_set_f))
                                if (!currentClient.note.isNullOrBlank()) {
                                    ClientInfoRow(
                                        icon = Icons.AutoMirrored.Filled.Notes,
                                        label = stringResource(R.string.clients_note),
                                        value = currentClient.note
                                    )
                                }
                            }
                        }
                        1 -> {
                            // ── Factures & Paiements ──
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.large)
                                    .background(DsColors.Surface)
                                    .border(1.dp, DsColors.Border, DsShapes.large)
                                    .padding(DsSpacing.lg),
                                verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        stringResource(R.string.clients_recent_transactions),
                                        fontSize = DsTextSize.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = DsColors.TextSecondary
                                    )
                                    // The whole history, and the button that adds to it, live on their
                                    // own screen; this card only shows the last few.
                                    Row(
                                        modifier = Modifier
                                            .clip(DsShapes.pill)
                                            .clickable(
                                                indication        = null,
                                                interactionSource = remember { MutableInteractionSource() }
                                            ) { onFactureHistory() }
                                            .padding(horizontal = DsSpacing.sm, vertical = DsSpacing.xs),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(R.string.common_action_see_all),
                                            fontSize = DsTextSize.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = DsColors.Primary
                                        )
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = DsColors.Primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                if (ledger.count == 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = DsSpacing.xxxl),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                Icons.Default.Receipt,
                                                contentDescription = null,
                                                tint = DsColors.TextTertiary,
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Spacer(Modifier.height(DsSpacing.sm))
                                            Text(
                                                stringResource(R.string.clients_no_transaction),
                                                fontSize = DsTextSize.body,
                                                color = DsColors.TextSecondary
                                            )
                                        }
                                    }
                                } else {
                                    // Flat and short: three rows, no date headings. The grouped, paged
                                    // history is a screen of its own behind « Voir tout ».
                                    ledger.latest.take(FACTURE_PREVIEW).forEach { transaction ->
                                        FactureRow(
                                            transaction,
                                            onLongPressPaiement = { payment -> license.runOrExplain { longPressPayment = payment } },
                                            onOpenVente = { drill(DrillTarget.Vente(it)) }
                                        )
                                    }
                                }
                            }
                        }
                        2 -> {
                            // ── Retours ──
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.large)
                                    .background(DsColors.Surface)
                                    .border(1.dp, DsColors.Border, DsShapes.large)
                                    .padding(DsSpacing.lg),
                                verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                            ) {
                                Row(
                                    modifier              = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment     = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(R.string.clients_recent_returns), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextSecondary)
                                    // A new return starts from the « Retour » quick action; the whole
                                    // history lives on its own screen.
                                    Row(
                                        modifier = Modifier
                                            .clip(DsShapes.pill)
                                            .clickable(
                                                indication        = null,
                                                interactionSource = remember { MutableInteractionSource() }
                                            ) { onRetourHistory() }
                                            .padding(horizontal = DsSpacing.sm, vertical = DsSpacing.xs),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(R.string.common_action_see_all),
                                            fontSize = DsTextSize.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = DsColors.Primary
                                        )
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = DsColors.Primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                if (retourPreview.count == 0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = DsSpacing.xxl),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                Icons.AutoMirrored.Filled.AssignmentReturn,
                                                contentDescription = null,
                                                tint = DsColors.TextTertiary,
                                                modifier = Modifier.size(48.dp)
                                            )
                                            Spacer(Modifier.height(DsSpacing.sm))
                                            Text(
                                                stringResource(R.string.clients_no_return),
                                                fontSize = DsTextSize.body,
                                                color = DsColors.TextSecondary
                                            )
                                        }
                                    }
                                } else {
                                    retourPreview.latest.take(3).forEach { retour ->
                                        RetourRow(retour = retour, onClick = { openRetour = retour })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    openRetour?.let { retour ->
        BackHandler { openRetour = null }
        // A Surface, so a tap on the detail never reaches the page beneath it.
        Surface(Modifier.fillMaxSize(), color = DsColors.Surface) {
        com.distrigo.app.ui.retours.RetourClientDetailScreen(
            retourSummary = retour,
            viewModel     = retourViewModel,
            onBack        = { openRetour = null },
            // A deleted return changes the balance and the preview: both reload.
            onDeleted     = {
                openRetour = null
                viewModel.loadTransactions(currentClient.id)
                retourViewModel.loadDetailPreview(currentClient.id)
            }
        )
        }
    }
    }
}


private fun clientToUpdateMap(client: Client, newImageUri: String?) = mapOf(
    "name"          to client.name,
    "phone"         to client.phone,
    "wilaya_name"   to client.wilaya_name,
    "commune_name"  to client.commune_name,
    "secteur_id"    to client.secteur_id,
    "secteur_name"  to client.secteur_name,
    "address"       to client.address,
    "note"          to client.note,
    "customer_type" to client.customer_type,
    "image_uri"     to newImageUri,
    "latitude"      to client.latitude,
    "longitude"     to client.longitude
)

@Composable
private fun ClientInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    /** Opens the record the row names (a secteur, a quartier), with a chevron; null leaves it as text. */
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = if (onClick == null) Modifier else Modifier
            .fillMaxWidth()
            .clip(DsShapes.small)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.clients_cd_open, label), onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.md)
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(DsShapes.small)
                .background(DsColors.PrimaryLight),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = DsColors.Primary,
                modifier = Modifier.size(16.dp)
            )
        }
        Column(if (onClick == null) Modifier else Modifier.weight(1f)) {
            Text(label, fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
            Text(
                value,
                fontSize = DsTextSize.bodySmall,
                fontWeight = FontWeight.Medium,
                color = DsColors.TextPrimary
            )
        }
        if (onClick != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}
