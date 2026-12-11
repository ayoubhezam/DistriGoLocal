package com.distrigo.app.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import androidx.compose.runtime.mutableIntStateOf
import com.distrigo.app.diagnostics.rememberTrackedNavController
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.paging.compose.collectAsLazyPagingItems
import com.distrigo.app.data.model.ClientTransaction
import com.distrigo.app.data.model.FactureFilter
import com.distrigo.app.ui.clients.*
import com.distrigo.app.ui.components.paging.PagedHistoryScreen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.graphics.Color
import com.distrigo.app.data.time.BusinessDates
import com.distrigo.app.ui.common.PaymentDialog
import com.distrigo.app.ui.purchases.formatOrderDate
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.retours.RetourClientListScreen
import com.distrigo.app.ui.retours.RetourClientViewModel
import com.distrigo.app.ui.common.refusalText
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.core.text.UiText
import com.distrigo.app.ui.common.fieldTouchBounds

/**
 * The Clients section. [openClientId] opens it on that client's page instead of the list — a
 * drill-down (DrillTarget.Client): Back from that page then leaves the section through [onBack],
 * returning to whatever opened it.
 */
@Composable
fun ClientsNavHost(
    openClientId        : Int? = null,
    /** Opens the section on that client's returns — a drill-down from a return's movement. */
    openRetoursOfClientId : Int? = null,
    onFullScreenChange  : (Boolean) -> Unit = {},
    onBack              : () -> Unit = {}
) {
    val navController = rememberTrackedNavController()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current

    NavHost(
        navController      = navController,
        startDestination   = when {
            openRetoursOfClientId != null -> Screen.ClientsRetourHistory.route
            openClientId != null          -> Screen.ClientsDetail.route
            else                          -> Screen.ClientsHome.route
        },
        route              = Screen.ClientsGraph.route,
        enterTransition    = navEnterTransition,
        exitTransition     = navExitTransition,
        popEnterTransition = navPopEnterTransition,
        popExitTransition  = navPopExitTransition
    ) {
        // Bulk onboarding from a workbook — products and clients. Here, beside the lists it fills, rather
        // than beside Backup and Restore, where it was taken for a way to restore data.
        composable(Screen.ClientsImport.route) {
            com.distrigo.app.ui.settings.data.importer.ImportScreen(
                sheet  = com.distrigo.app.data.importer.ImportSheet.CLIENTS,
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.ClientsHome.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val viewModel: ClientViewModel = hiltViewModel(parentEntry)
            ClientsScreen(
                onImport      = license.guarded { navController.navigate(Screen.ClientsImport.route) },
                viewModel     = viewModel,
                onBack        = onBack,
                onAddClient   = license.guarded { navController.navigate(Screen.ClientsForm.createRoute()) },
                onEditClient  = { clientId -> license.runOrExplain { navController.navigate(Screen.ClientsForm.createRoute(clientId)) } },
                onClientClick = { clientId -> navController.navigate(Screen.ClientsDetail.createRoute(clientId)) }
            )
        }

        composable(
            route     = Screen.ClientsForm.route,
            arguments = listOf(navArgument("clientId") { type = NavType.IntType; defaultValue = -1 })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val viewModel: ClientViewModel = hiltViewModel(parentEntry)
            val clientId = entry.arguments!!.getInt("clientId").takeIf { it != -1 }
            val record = clientId?.let { id -> com.distrigo.app.ui.common.liveRecord(id) { viewModel.observeClient(id) } }
            val client = record?.value
            // An edit waits for its client: opened empty, the form would be a new client's
            if (record != null && !record.loaded) return@composable

            ClientFormScreen(
                client    = client,
                viewModel = viewModel,
                onBack    = { navController.popBackStack() },
                onSaved   = { navController.popBackStack() }
            )
        }

        composable(
            route     = Screen.ClientsDetail.route,
            // Started on, it has no route to read its id from: the drill-down's id is the default.
            arguments = listOf(navArgument("clientId") { type = NavType.IntType; openClientId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val viewModel: ClientViewModel = hiltViewModel(parentEntry)
            val retourParentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val retourViewModel: RetourClientViewModel = hiltViewModel(retourParentEntry)
            val clientId = entry.arguments!!.getInt("clientId")
            val money = LocalMoneyFormatter.current
            val record = com.distrigo.app.ui.common.liveRecord(clientId) { viewModel.observeClient(clientId) }
            val client = record.value
            var showDeleteConfirm by remember { mutableStateOf(false) }
            // Deleting pops this screen, and so does the entity vanishing from the list a moment later:
            // only the first may pop, or the second takes the list and the graph with it.
            val leave = { if (navController.currentBackStackEntry?.id == entry.id) navController.popOr(onBack) }

            when {
                client != null -> {
                    ClientDetailScreen(
                        client           = client,
                        viewModel        = viewModel,
                        retourViewModel  = retourViewModel,
                        onBack           = { navController.popOr(onBack) },
                        onEdit           = license.guarded { navController.navigate(Screen.ClientsForm.createRoute(clientId)) },
                        onDelete         = license.guarded { showDeleteConfirm = true },
                        onNewVente       = license.guarded { navController.navigate(Screen.VenteFormGraphDirect.createRoute(clientId = clientId, clientName = client.name)) },
                        onRetourForm     = license.guarded { navController.navigate(Screen.ClientsRetourFormGraph.createRoute(clientId)) },
                        onRetourHistory  = { navController.navigate(Screen.ClientsRetourHistory.createRoute(clientId)) },
                        onFactureHistory = { navController.navigate(Screen.ClientsFactureHistory.createRoute(clientId)) }
                    )
                    if (showDeleteConfirm) {
                        var deleteError by remember { mutableStateOf("") }
                        val refusalContext = androidx.compose.ui.platform.LocalContext.current
                        AlertDialog(
                            onDismissRequest = { showDeleteConfirm = false },
                            title = { Text(stringResource(R.string.clients_delete_title)) },
                            text  = {
                                Column {
                                    Text(stringResource(R.string.products_delete_body, client.name))
                                    if (deleteError.isNotEmpty()) {
                                        Spacer(Modifier.height(DsSpacing.sm))
                                        Text(deleteError, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    viewModel.deleteClient(
                                        id        = clientId,
                                        onSuccess = { showDeleteConfirm = false; leave() },
                                        onError   = { deleteError = refusalText(it, money).resolve(refusalContext) }
                                    )
                                }) { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) }
                            },
                            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.common_action_cancel)) } },
                            containerColor    = DsColors.Surface,
                            titleContentColor = DsColors.TextPrimary,
                            textContentColor  = DsColors.TextSecondary
                        )
                    }
                }
                !record.loaded -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        CircularProgressIndicator(color = DsColors.Primary)
                    }
                }
                else -> {
                    LaunchedEffect(Unit) { leave() }
                }
            }
        }

        // "Nouvelle facture" always starts from a specific client (see onNewVente above), so this
        // only needs the direct-entry graph — the client-picker step never applies here.
        venteFormGraph(
            navController    = navController,
            graphRoute        = Screen.VenteFormGraphDirect.route,
            routePrefix       = "clients_vente_form",
            skipClientStep    = true,
            // Scoped to the Clients graph (like clientViewModel below), not a bare hiltViewModel():
            // each of Client/Products/Cart/Validation is a separate NavBackStackEntry with its own
            // ViewModelStore, so an unscoped hiltViewModel() would hand each step a fresh VenteViewModel
            // and silently drop the selected client / cart between steps.
            viewModel         = { hiltViewModel(remember(navController) { navController.getBackStackEntry(Screen.ClientsGraph.route) }) },
            productViewModel  = { hiltViewModel() },
            clientViewModel   = { hiltViewModel(remember(navController) { navController.getBackStackEntry(Screen.ClientsGraph.route) }) },
            onBack  = { navController.popBackStack(Screen.VenteFormGraphDirect.route, inclusive = true) },
            onSaved = { navController.popBackStack(Screen.VenteFormGraphDirect.route, inclusive = true) }
        )

        retourClientFormGraph(
            navController = navController,
            graphRoute    = Screen.ClientsRetourFormGraph.route,
            onDone        = { navController.popBackStack(Screen.ClientsRetourFormGraph.route, inclusive = true) }
        )

        composable(
            route     = Screen.ClientsRetourHistory.route,
            arguments = listOf(navArgument("clientId") { type = NavType.IntType; openRetoursOfClientId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val viewModel: ClientViewModel = hiltViewModel(parentEntry)
            val retourParentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val retourViewModel: RetourClientViewModel = hiltViewModel(retourParentEntry)
            val clientId = entry.arguments!!.getInt("clientId")
            val record = com.distrigo.app.ui.common.liveRecord(clientId) { viewModel.observeClient(clientId) }
            val client = record.value

            if (client != null) {
                RetourClientListScreen(
                    client      = client,
                    viewModel   = retourViewModel,
                    onBack      = { navController.popOr(onBack) },
                    onAddRetour = license.guarded { navController.navigate(Screen.ClientsRetourFormGraph.createRoute(clientId)) }
                )
            } else if (record.loaded) {
                // Gone — not merely not loaded yet: opened first, from a drill-down, the list is empty
                // on the first frame, and leaving then would pop the only screen to a blank page.
                LaunchedEffect(Unit) { if (navController.currentBackStackEntry?.id == entry.id) navController.popOr(onBack) }
            }
        }

        composable(
            route     = Screen.ClientsFactureHistory.route,
            arguments = listOf(navArgument("clientId") { type = NavType.IntType })
        ) { entry ->
            // ── FactureHistoryViewModel: محصورة بهذه الوجهة فقط، غير مشتركة مع الرسم البياني ──
            val historyViewModel: FactureHistoryViewModel = hiltViewModel()
            val clientId = entry.arguments!!.getInt("clientId")
            val drill = LocalDrillDown.current
            LaunchedEffect(Unit) { historyViewModel.bind(clientId) }
            val controller = historyViewModel.bind(clientId)
            val historyQuery by controller.query.collectAsStateWithLifecycle()
            val historyFilter by controller.filter.collectAsStateWithLifecycle()
            val historyTotalCount by historyViewModel.totalCount.collectAsStateWithLifecycle()
            val pagingItems = controller.items.collectAsLazyPagingItems()

            var longPressPayment by remember { mutableStateOf<ClientTransaction?>(null) }
            var showPaymentDialog by remember { mutableStateOf(false) }
            var showDeletePayment by remember { mutableStateOf(false) }
            var showEditPayment by remember { mutableStateOf(false) }
            var editPaymentAmount by remember { mutableStateOf("") }
            var editError by remember { mutableStateOf("") }
            var deleteError by remember { mutableStateOf("") }
            var newestRequests by remember { mutableIntStateOf(0) }

            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ClientsGraph.route) }
            val clientViewModel: ClientViewModel = hiltViewModel(parentEntry)

            PagedHistoryScreen(
                title             = stringResource(R.string.clients_tab_invoices),
                countLabel        = pluralStringResource(R.plurals.common_results_count, historyTotalCount, historyTotalCount),
                query             = historyQuery,
                onQueryChange     = controller::onQueryChange,
                searchPlaceholder = stringResource(R.string.clients_search_history),
                filters           = FactureFilter.entries,
                selectedFilter    = historyFilter,
                onFilterSelected  = controller::onFilterChange,
                filterLabel       = { stringResource(it.label) },
                pagingItems       = pagingItems,
                itemKey           = { "${it.type}_${it.id}" },
                onBack            = { navController.popBackStack() },
                // The day each entry falls on, as the client's card used to head its groups.
                groupLabel        = { formatOrderDate(BusinessDates.localDay(it.created_at)) },
                // Recording a payment belongs where the payments are listed.
                newestRequests    = newestRequests,
                floatingAction    = {
                    ExtendedFloatingActionButton(
                        onClick        = license.guarded { showPaymentDialog = true },
                        containerColor = DsColors.Success,
                        contentColor   = Color.White,
                        shape          = DsShapes.pill,
                        icon           = { Icon(Icons.Default.Add, contentDescription = null) },
                        text           = { Text(stringResource(R.string.clients_versement), fontWeight = FontWeight.SemiBold) }
                    )
                }
            ) { transaction ->
                com.distrigo.app.ui.clients.FactureRow(
                    transaction,
                    onLongPressPaiement = { payment -> license.runOrExplain { longPressPayment = payment } },
                    onOpenVente = { drill(DrillTarget.Vente(it)) }
                )
            }

            if (showPaymentDialog) {
                val client = com.distrigo.app.ui.common.liveRecord(clientId) { clientViewModel.observeClient(clientId) }.value
                if (client != null) {
                    PaymentDialog(
                        balance   = client.balance,
                        onSubmit  = { amount, note, onError, onSuccess ->
                            clientViewModel.addPayment(
                                clientId  = clientId,
                                amount    = amount,
                                note      = note,
                                onSuccess = { newestRequests++; onSuccess() },
                                onError   = onError
                            )
                        },
                        onDismiss = { showPaymentDialog = false }
                    )
                }
            }

            // ── حوارات إدارة الدفعة، منقولة حرفياً من ClientDetailScreen — نفس النص، نفس السلوك ──
            // Another account's encaissement, or the business's on a rep's phone: a note, nothing to change (P1.6)
            val paymentLock = com.distrigo.app.ui.common.rememberDocumentLock(longPressPayment?.id) { clientViewModel.lockOf(com.distrigo.app.data.pilot.LockedDocument.ENCAISSEMENT, longPressPayment!!.id) }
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
                        }) { Text(stringResource(R.string.common_payment_edit_amount), color = DsColors.Primary) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDeletePayment = true }) { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) }
                    },
                    containerColor    = DsColors.Surface,
                    titleContentColor = DsColors.TextPrimary,
                    textContentColor  = DsColors.TextSecondary
                )
            }
            if (longPressPayment != null && showDeletePayment) {
                val payment = longPressPayment!!
                AlertDialog(
                    onDismissRequest = { showDeletePayment = false; longPressPayment = null; deleteError = "" },
                    title = { Text(stringResource(R.string.common_payment_delete), fontWeight = FontWeight.Bold) },
                    // A refusal is said here, in the dialog it came from: it used to be dropped (onError = {}),
                    // leaving a button that did nothing.
                    text  = {
                        Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                            Text(stringResource(R.string.common_payment_delete_dialog_body))
                            if (deleteError.isNotEmpty()) {
                                Text(deleteError, color = DsColors.Danger, fontSize = DsTextSize.caption)
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                clientViewModel.deletePayment(
                                    clientId  = clientId,
                                    paymentId = payment.id,
                                    onSuccess = { showDeletePayment = false; longPressPayment = null; deleteError = "" },
                                    onError   = { deleteError = it }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DsColors.Danger)
                        ) { Text(stringResource(R.string.common_action_delete), color = androidx.compose.ui.graphics.Color.White) }
                    },
                    dismissButton = { TextButton(onClick = { showDeletePayment = false; longPressPayment = null; deleteError = "" }) { Text(stringResource(R.string.common_action_cancel)) } },
                    containerColor    = DsColors.Surface,
                    titleContentColor = DsColors.TextPrimary,
                    textContentColor  = DsColors.TextSecondary
                )
            }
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
                                if (amount == null || amount <= 0) { editError = com.distrigo.app.core.text.AppStrings.write(UiText.Res(R.string.common_payment_invalid_amount)); return@Button }
                                clientViewModel.updatePayment(
                                    clientId  = clientId,
                                    paymentId = payment.id,
                                    amount    = amount,
                                    onSuccess = { showEditPayment = false; longPressPayment = null; editError = "" },
                                    onError   = { editError = it }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                        ) { Text(stringResource(R.string.common_action_confirm), color = androidx.compose.ui.graphics.Color.White) }
                    },
                    dismissButton = { TextButton(onClick = { showEditPayment = false; longPressPayment = null; editError = "" }) { Text(stringResource(R.string.common_action_cancel)) } },
                    containerColor    = DsColors.Surface,
                    titleContentColor = DsColors.TextPrimary,
                    textContentColor  = DsColors.TextSecondary
                )
            }
        }
    }
}