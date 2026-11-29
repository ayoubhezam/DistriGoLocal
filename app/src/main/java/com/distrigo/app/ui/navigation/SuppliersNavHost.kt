package com.distrigo.app.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import androidx.compose.runtime.mutableIntStateOf
import com.distrigo.app.diagnostics.rememberTrackedNavController
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.paging.compose.collectAsLazyPagingItems
import com.distrigo.app.data.model.AchatFilter
import com.distrigo.app.data.model.SupplierTransaction
import com.distrigo.app.ui.components.paging.PagedHistoryScreen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.distrigo.app.data.time.BusinessDates
import com.distrigo.app.ui.common.PaymentDialog
import com.distrigo.app.ui.purchases.formatOrderDate
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.retours.RetourFournisseurListScreen
import com.distrigo.app.ui.retours.RetourFournisseurViewModel
import com.distrigo.app.ui.suppliers.*
import com.distrigo.app.ui.common.refusalText
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.core.text.UiText
import com.distrigo.app.ui.common.fieldTouchBounds

/**
 * The Fournisseurs section. [openSupplierId] opens it on that supplier's page instead of the list — a
 * drill-down (DrillTarget.Supplier): Back from that page leaves through [onBack]. [onNavigateToOrder]
 * opens a bon, which lives in Achats.
 */
@Composable
fun SuppliersNavHost(
    openSupplierId     : Int? = null,
    /** Opens the section on that supplier's returns — a drill-down from a return's movement. */
    openRetoursOfSupplierId : Int? = null,
    onFullScreenChange : (Boolean) -> Unit = {},
    onNavigateToOrder  : (Int) -> Unit = {},
    onBack             : (() -> Unit)? = null
) {
    val navController = rememberTrackedNavController()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val exit = { onBack?.invoke(); Unit }

    NavHost(
        navController      = navController,
        startDestination   = when {
            openRetoursOfSupplierId != null -> Screen.SuppliersRetourHistory.route
            openSupplierId != null          -> Screen.SuppliersDetail.route
            else                            -> Screen.SuppliersHome.route
        },
        route              = Screen.SuppliersGraph.route,
        enterTransition    = navEnterTransition,
        exitTransition     = navExitTransition,
        popEnterTransition = navPopEnterTransition,
        popExitTransition  = navPopExitTransition
    ) {
        composable(Screen.SuppliersHome.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val viewModel: SupplierViewModel = hiltViewModel(parentEntry)
            SuppliersScreen(
                viewModel       = viewModel,
                onBack          = onBack,
                onAddSupplier   = license.guarded { navController.navigate(Screen.SuppliersForm.createRoute()) },
                onSupplierClick = { supplierId -> navController.navigate(Screen.SuppliersDetail.createRoute(supplierId)) }
            )
        }

        composable(
            route     = Screen.SuppliersForm.route,
            arguments = listOf(navArgument("supplierId") { type = NavType.IntType; defaultValue = -1 })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val viewModel: SupplierViewModel = hiltViewModel(parentEntry)
            val supplierId = entry.arguments!!.getInt("supplierId").takeIf { it != -1 }
            val record = supplierId?.let { id -> com.distrigo.app.ui.common.liveRecord(id) { viewModel.observeSupplier(id) } }
            val supplier = record?.value
            // An edit waits for its supplier: opened empty, the form would be a new supplier's
            if (record != null && !record.loaded) return@composable

            SupplierFormScreen(
                supplier  = supplier,
                viewModel = viewModel,
                onBack    = { navController.popBackStack() },
                onSaved   = { navController.popBackStack() }
            )
        }

        composable(
            route     = Screen.SuppliersDetail.route,
            // Started on, it has no route to read its id from: the drill-down's id is the default.
            arguments = listOf(navArgument("supplierId") { type = NavType.IntType; openSupplierId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val viewModel: SupplierViewModel = hiltViewModel(parentEntry)
            val retourParentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val retourViewModel: RetourFournisseurViewModel = hiltViewModel(retourParentEntry)
            val supplierId = entry.arguments!!.getInt("supplierId")
            val money = LocalMoneyFormatter.current
            val record = com.distrigo.app.ui.common.liveRecord(supplierId) { viewModel.observeSupplier(supplierId) }
            val supplier = record.value
            var showDeleteConfirm by remember { mutableStateOf(false) }
            // Deleting pops this screen, and so does the entity vanishing from the list a moment later:
            // only the first may pop, or the second takes the list and the graph with it.
            val leave = { if (navController.currentBackStackEntry?.id == entry.id) navController.popOr(exit) }

            when {
                supplier != null -> {
                    SupplierDetailScreen(
                        supplier          = supplier,
                        viewModel         = viewModel,
                        retourViewModel   = retourViewModel,
                        onBack            = { navController.popOr(exit) },
                        onEdit            = license.guarded { navController.navigate(Screen.SuppliersForm.createRoute(supplierId)) },
                        onDelete          = license.guarded { showDeleteConfirm = true },
                        onNewAchat        = license.guarded { navController.navigate(Screen.PurchaseFormGraph.createRoute(supplierId = supplierId)) },
                        onRetourForm      = license.guarded { navController.navigate(Screen.SuppliersRetourFormGraph.createRoute(supplierId)) },
                        onRetourHistory   = { navController.navigate(Screen.SuppliersRetourHistory.createRoute(supplierId)) },
                        onAchatHistory    = { navController.navigate(Screen.SuppliersAchatHistory.createRoute(supplierId)) },
                        onNavigateToOrder = onNavigateToOrder
                    )
                    if (showDeleteConfirm) {
                        var deleteError by remember { mutableStateOf("") }
                        val refusalContext = androidx.compose.ui.platform.LocalContext.current
                        AlertDialog(
                            onDismissRequest = { showDeleteConfirm = false; deleteError = "" },
                            title = { Text(stringResource(R.string.suppliers_delete)) },
                            text = {
                                Column {
                                    Text(stringResource(R.string.products_delete_body, supplier.name))
                                    if (deleteError.isNotEmpty()) {
                                        Spacer(Modifier.height(DsSpacing.sm))
                                        Text(deleteError, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    viewModel.deleteSupplier(
                                        id        = supplierId,
                                        onSuccess = { showDeleteConfirm = false; leave() },
                                        onError   = { deleteError = refusalText(it, money).resolve(refusalContext) }
                                    )
                                }) { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) }
                            },
                            dismissButton = { TextButton(onClick = { showDeleteConfirm = false; deleteError = "" }) { Text(stringResource(R.string.common_action_cancel)) } },
                            containerColor    = DsColors.Surface,
                            titleContentColor = DsColors.TextPrimary,
                            textContentColor  = DsColors.TextSecondary
                        )
                    }
                }
                !record.loaded -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DsColors.Primary)
                    }
                }
                else -> {
                    LaunchedEffect(Unit) { leave() }
                }
            }
        }

        purchaseFormGraph(
            navController     = navController,
            graphRoute        = Screen.PurchaseFormGraph.route,
            viewModel         = { hiltViewModel(remember(navController) { navController.getBackStackEntry(Screen.PurchaseFormGraph.route) }) },
            productViewModel  = { hiltViewModel() },
            supplierViewModel = { hiltViewModel() },
            onBack  = { navController.popBackStack(Screen.PurchaseFormGraph.route, inclusive = true) },
            onSaved = {
                val supplierId = navController.getBackStackEntry(Screen.PurchaseFormGraph.route)
                    .arguments?.getInt("supplierId")?.takeIf { it != -1 }
                if (supplierId != null) {
                    ViewModelProvider(navController.getBackStackEntry(Screen.SuppliersGraph.route))[SupplierViewModel::class.java]
                        .loadTransactions(supplierId)
                }
                navController.popBackStack(Screen.PurchaseFormGraph.route, inclusive = true)
            }
        )

        retourFournisseurFormGraph(
            navController = navController,
            graphRoute    = Screen.SuppliersRetourFormGraph.route,
            onDone        = { navController.popBackStack(Screen.SuppliersRetourFormGraph.route, inclusive = true) }
        )

        composable(
            route     = Screen.SuppliersRetourHistory.route,
            arguments = listOf(navArgument("supplierId") { type = NavType.IntType; openRetoursOfSupplierId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val viewModel: SupplierViewModel = hiltViewModel(parentEntry)
            val retourParentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val retourViewModel: RetourFournisseurViewModel = hiltViewModel(retourParentEntry)
            val supplierId = entry.arguments!!.getInt("supplierId")
            val record = com.distrigo.app.ui.common.liveRecord(supplierId) { viewModel.observeSupplier(supplierId) }
            val supplier = record.value

            if (supplier != null) {
                RetourFournisseurListScreen(
                    supplierId   = supplier.id,
                    supplierName = supplier.name,
                    viewModel    = retourViewModel,
                    onBack       = { navController.popOr(exit) },
                    onAddRetour  = license.guarded { navController.navigate(Screen.SuppliersRetourFormGraph.createRoute(supplierId)) }
                )
            } else if (record.loaded) {
                // Gone — not merely not loaded yet: see the client's returns, above.
                LaunchedEffect(Unit) { if (navController.currentBackStackEntry?.id == entry.id) navController.popOr(exit) }
            }
        }

        composable(
            route     = Screen.SuppliersAchatHistory.route,
            arguments = listOf(navArgument("supplierId") { type = NavType.IntType })
        ) { entry ->
            val historyViewModel: AchatHistoryViewModel = hiltViewModel()
            val supplierId = entry.arguments!!.getInt("supplierId")
            LaunchedEffect(Unit) { historyViewModel.bind(supplierId) }
            val controller = historyViewModel.bind(supplierId)
            val historyQuery by controller.query.collectAsStateWithLifecycle()
            val historyFilter by controller.filter.collectAsStateWithLifecycle()
            val historyTotalCount by historyViewModel.totalCount.collectAsStateWithLifecycle()
            val pagingItems = controller.items.collectAsLazyPagingItems()

            var longPressPayment by remember { mutableStateOf<SupplierTransaction?>(null) }
            var showPaymentDialog by remember { mutableStateOf(false) }
            var showDeletePayment by remember { mutableStateOf(false) }
            var showEditPayment by remember { mutableStateOf(false) }
            var editPaymentAmount by remember { mutableStateOf("") }
            var editError by remember { mutableStateOf("") }
            var deleteError by remember { mutableStateOf("") }
            var newestRequests by remember { mutableIntStateOf(0) }

            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.SuppliersGraph.route) }
            val supplierViewModel: SupplierViewModel = hiltViewModel(parentEntry)

            if (showPaymentDialog) {
                val supplier = com.distrigo.app.ui.common.liveRecord(supplierId) { supplierViewModel.observeSupplier(supplierId) }.value
                if (supplier != null) {
                    PaymentDialog(
                        balance   = supplier.balance,
                        onSubmit  = { amount, note, onError, onSuccess ->
                            supplierViewModel.addPayment(
                                supplierId = supplierId,
                                amount     = amount,
                                note       = note,
                                onSuccess  = { newestRequests++; onSuccess() },
                                onError    = onError
                            )
                        },
                        onDismiss = { showPaymentDialog = false }
                    )
                }
            }

            PagedHistoryScreen(
                title             = stringResource(R.string.suppliers_tab_purchases),
                countLabel        = pluralStringResource(R.plurals.common_results_count, historyTotalCount, historyTotalCount),
                query             = historyQuery,
                onQueryChange     = controller::onQueryChange,
                searchPlaceholder = stringResource(R.string.clients_search_history),
                filters           = AchatFilter.entries,
                selectedFilter    = historyFilter,
                onFilterSelected  = controller::onFilterChange,
                filterLabel       = { stringResource(it.label) },
                pagingItems       = pagingItems,
                itemKey           = { "${it.type}_${it.id}" },
                onBack            = { navController.popBackStack() },
                // The day each entry falls on, as the supplier's card used to head its groups.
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
                AchatRow(
                    transaction,
                    onLongPressPaiement = { payment -> license.runOrExplain { longPressPayment = payment } },
                    onClickFacture = { onNavigateToOrder(it.id) }
                )
            }

            if (longPressPayment != null && !showDeletePayment && !showEditPayment) {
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
                                supplierViewModel.deletePayment(
                                    supplierId = supplierId,
                                    paymentId  = payment.id,
                                    onSuccess  = { showDeletePayment = false; longPressPayment = null; deleteError = "" },
                                    onError    = { deleteError = it }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DsColors.Danger)
                        ) { Text(stringResource(R.string.common_action_delete), color = Color.White) }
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
                                supplierViewModel.updatePayment(
                                    supplierId = supplierId,
                                    paymentId  = payment.id,
                                    amount     = amount,
                                    onSuccess  = { showEditPayment = false; longPressPayment = null; editError = "" },
                                    onError    = { editError = it }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                        ) { Text(stringResource(R.string.common_action_confirm), color = Color.White) }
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