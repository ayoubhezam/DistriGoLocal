package com.distrigo.app.ui.navigation

import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.distrigo.app.core.format.westernDigits
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.data.model.ProductUnit
import com.distrigo.app.data.model.Quantity
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey

import com.distrigo.app.ui.common.documentLabel
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navArgument
import com.distrigo.app.ui.common.CartStatusLine
import com.distrigo.app.ui.common.CartStatusTone
import com.distrigo.app.ui.common.ExpiryToggleField
import com.distrigo.app.ui.common.PriceFieldWithHistory
import com.distrigo.app.ui.common.QuantityStepper
import com.distrigo.app.ui.common.SelectionCartCard
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.designsystem.DsStepBadge
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.products.ProductViewModel
import com.distrigo.app.ui.scanner.BarcodeScannerScreen
import com.distrigo.app.ui.suppliers.SupplierViewModel
import com.distrigo.app.ui.common.SessionPhase
import com.distrigo.app.ui.purchases.CartItem
import com.distrigo.app.ui.purchases.PurchaseFormSessionViewModel
import com.distrigo.app.ui.purchases.PurchaseViewModel
import com.distrigo.app.ui.purchases.Step1Fournisseur
import com.distrigo.app.ui.purchases.Step3Validation
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.purchases.withNbColis
import com.distrigo.app.ui.purchases.withUniteParColis
import com.distrigo.app.ui.purchases.ProductListFilters
import com.distrigo.app.ui.purchases.PurchaseProductFilterSheet
import com.distrigo.app.ui.purchases.matches
import com.distrigo.app.ui.purchases.matchesSearch
import java.time.LocalDate
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.designsystem.DsTopBarAddButton
import com.distrigo.app.ui.common.Step2Chip
import com.distrigo.app.ui.common.productFilterChips
import com.distrigo.app.ui.common.ActiveProductFilterChips
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.PickerCartButton
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.common.keepPlace
import com.distrigo.app.ui.common.PickerViewSwitch
import com.distrigo.app.ui.purchases.PurchaseGridCard
import com.distrigo.app.data.model.Product
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.border
import com.distrigo.app.ui.common.avatarColor
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import com.distrigo.app.ui.common.fieldTouchBounds

// The compact header shared by steps 1/2/3 in the original monolithic PurchaseFormScreen
// (back + dynamic title + step badge). Kept identical across the 3 destinations that had it —
// Cart/SupplierPicker already had their own distinct headers and are unaffected.
@Composable
private fun PurchaseFormHeader(
    isEdit       : Boolean,
    orderLabel   : String?,
    supplierName : String?,
    stepLabel    : String,
    currentStep  : Int,
    onBackClick  : () -> Unit
) {
    DsTopAppBar(
        title         = if (isEdit) (orderLabel?.let { stringResource(R.string.purchases_edit_title_with_label, it) } ?: stringResource(R.string.purchases_edit_title)) else stringResource(R.string.purchases_new_title),
        subtitle      = supplierName ?: stringResource(R.string.purchases_choose_supplier),
        // Blue once a supplier is chosen, grey while the step is still open.
        subtitleColor = if (supplierName != null) DsColors.Primary else DsColors.TextSecondary,
        leading       = DsTopBarLeading.Back(onBackClick)
    ) {
        DsStepBadge(stepLabel, currentStep, 3)
        Spacer(Modifier.width(DsSpacing.xs))
    }
    HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
}

/**
 * The session ViewModel for this pass through the form, plus everything that has to happen on
 * every destination.
 *
 * It is scoped to the form graph's own back stack entry — resolved here rather than passed in by
 * the host, so AchatsNavHost and SuppliersNavHost get the identical lifetime no matter how they
 * scope PurchaseViewModel. That lifetime is the design: the entry (and its SavedStateHandle) is
 * saved and restored across process death, and destroyed when the user pops the graph. Restoring
 * means "carry on silently"; a fresh entry means the caller was free to ask
 * "Reprendre ou recommencer ?".
 */
@Composable
private fun purchaseFormSession(
    navController: NavHostController,
    graphRoute   : String,
    route        : String?,
    orders       : PurchaseViewModel,
    onBack       : () -> Unit
): PurchaseFormSessionViewModel {
    val graphEntry = remember(navController, graphRoute) { navController.getBackStackEntry(graphRoute) }
    val session: PurchaseFormSessionViewModel = hiltViewModel(graphEntry)

    // Entering the session happens here, on every destination, rather than in the first one only.
    // Process death restores the back stack to whichever step the user was on, so the first
    // destination may never compose — a session entry that lived there alone would leave a restored
    // Cart or Validation step staring at an empty form. The call is idempotent.
    val orderId    = graphEntry.arguments?.getInt("orderId")?.takeIf { it != -1 }
    val supplierId = graphEntry.arguments?.getInt("supplierId")?.takeIf { it != -1 }
    val draftId    = graphEntry.arguments?.getInt("draftId")?.takeIf { it != -1 }
    LaunchedEffect(session) { session.beginOrResumeSession(orderId, supplierId, draftId) }
    LaunchedEffect(session) { session.checkSourceStatus(orderId, draftId) }
    ReceivedBonGuard(session, orders, onBack)

    // Record where the user is — for a future resume that lands on the step they left; nothing
    // reads it yet — and keep the ON_STOP flush attached to whichever step is actually on screen.
    LaunchedEffect(route) { route?.let { session.setLastStep(it) } }
    FlushDraftOnStop(session)

    return session
}

/**
 * An edit opened on a received bon (bonChange): « Rouvrir le bon ? » before anything is typed, since its save
 * would be refused. « Rouvrir » undoes the reception and the form carries on; « Retour » leaves the form.
 */
@Composable
private fun ReceivedBonGuard(session: PurchaseFormSessionViewModel, orders: PurchaseViewModel, onBack: () -> Unit) {
    val received by session.receivedSource.collectAsStateWithLifecycle()
    var reopenError by remember { mutableStateOf<String?>(null) }
    val id = received ?: return
    reopenError?.let { error ->
        AlertDialog(
            onDismissRequest = { reopenError = null; onBack() },
            title            = { Text(stringResource(R.string.purchases_reopen_failed)) },
            text             = { Text(error, fontSize = DsTextSize.bodySmall) },
            confirmButton    = { TextButton(onClick = { reopenError = null; onBack() }) { Text(stringResource(R.string.common_action_ok)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
        return
    }
    com.distrigo.app.ui.purchases.ReopenOrderDialog(
        onConfirm    = {
            orders.reopenOrder(
                id        = id,
                onSuccess = { session.sourceReopened() },
                onError   = { error -> reopenError = error }
            )
        },
        onDismiss    = onBack,
        dismissLabel = stringResource(R.string.common_action_back)
    )
}

/**
 * Writes the draft on ON_STOP rather than waiting out the autosave debounce, which would otherwise
 * lose its tail if the process died inside the window.
 */
@Composable
private fun FlushDraftOnStop(session: PurchaseFormSessionViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) session.flushDraft()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

// The form's own state (supplier/cart/note/montantPaye) lives on PurchaseFormSessionViewModel,
// scoped to this graph's back stack entry — see purchaseFormSession above. It used to live on the
// PurchaseViewModel instance the caller provides, which outlived the form and could not survive
// process death; that provider now supplies only the orders list, selectedOrder and the
// create/update/receive commands. It stays graph-scoped to AchatsGraph when invoked from
// AchatsNavHost (reusing the same instance AchatsHome/AchatsDetail already share, so edit-mode's
// selectedOrder lookup works), or scoped to this graph's own entry when invoked from
// SuppliersNavHost (no outer PurchaseViewModel to reuse there).
fun NavGraphBuilder.purchaseFormGraph(
    navController     : NavHostController,
    graphRoute        : String,
    viewModel         : @Composable () -> PurchaseViewModel,
    productViewModel  : @Composable () -> ProductViewModel,
    supplierViewModel : @Composable () -> SupplierViewModel,
    onBack  : () -> Unit,
    onSaved : () -> Unit
) {
    navigation(
        startDestination = Screen.PurchaseFormSupplier.route,
        route = graphRoute,
        arguments = listOf(
            navArgument("orderId")    { type = NavType.IntType; defaultValue = -1 },
            navArgument("supplierId") { type = NavType.IntType; defaultValue = -1 },
            navArgument("draftId")    { type = NavType.IntType; defaultValue = -1 }
        )
    ) {
        composable(Screen.PurchaseFormSupplier.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = purchaseFormSession(navController, graphRoute, entry.destination.route, viewModel, onBack)
            val supplierViewModel = supplierViewModel()
            val orderIdArg = parentEntry.arguments?.getInt("orderId")?.takeIf { it != -1 }
            val isEdit = orderIdArg != null
            val selectedOrder by viewModel.selectedOrder.collectAsStateWithLifecycle()
            val formSupplier by session.formSupplier.collectAsStateWithLifecycle()
            val phase by session.phase.collectAsStateWithLifecycle()

            // `var initialized by rememberSaveable` used to live here. It survived process death
            // while the ViewModel it described did not, so after a kill it reported "already set
            // up" against an empty ViewModel — skipping loadOrderDetail and leaving the edit-mode
            // gate below spinning forever. The session answers that question from a
            // SavedStateHandle with exactly the ViewModel's lifetime, so it cannot disagree with
            // it, and it is entered in purchaseFormSession() rather than in this one destination.

            // Unconditional, and guarded on the data rather than on a boolean: after process death
            // this re-issues the load the old flag suppressed.
            LaunchedEffect(orderIdArg, selectedOrder?.id) {
                if (orderIdArg != null && selectedOrder?.id != orderIdArg) {
                    viewModel.loadOrderDetail(orderIdArg)
                }
            }

            // Preserve the original "wait for order detail before rendering the wizard" gate.
            if (isEdit && selectedOrder?.id != orderIdArg) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DsColors.Primary)
                }
                return@composable
            }
            val editingOrder = if (isEdit) selectedOrder else null

            // Edit prefill (note, supplier, cart) belongs to the session, for the same reason
            // session entry does: it must not depend on which destination happens to be composed.
            // This effect only covers the case where the session has prefilled without the
            // supplier, which would otherwise leave the header without a name. Read by id (PERF-01).
            LaunchedEffect(editingOrder, phase) {
                if (isEdit && formSupplier == null && editingOrder != null &&
                    phase == SessionPhase.READY
                ) {
                    session.setFormSupplier(supplierViewModel.getSupplier(editingOrder.supplier_id))
                }
            }
            // The supplier carried in by "Nouvel achat" from a supplier page is applied by the
            // session, before autosave is armed — arriving from a supplier page is navigation, not
            // data entry, and on its own it must not spawn a Brouillon. It used to be set from here,
            // after arming, which left an empty draft behind on every stray tap.
            // An auto-advance to Step 2 used to live here, firing whenever a supplier was known.
            // "A supplier is known" is a *state* — permanently true in edit mode and after a
            // supplier is picked — not the *event* "the user just chose one", so it re-fired every
            // time Step 1 came back into composition. With `popUpTo(inclusive = false)` keeping
            // Step 1 on the back stack, Back from Step 2 popped to Step 1 and was immediately
            // pushed forward again: Step 1 could be seen but never reached, and a reopened bon
            // could only be left by saving it.
            //
            // Forward navigation is Step1Fournisseur's own "Suivant" button, which is an actual
            // user event. Step 1 is a real destination on every path into the graph.

            BackHandler { onBack() }

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                PurchaseFormHeader(
                    isEdit       = isEdit,
                    orderLabel   = documentLabel("purchase_order", orderIdArg, session::documentLabel),
                    supplierName = formSupplier?.name,
                    stepLabel    = stringResource(R.string.common_label_supplier),
                    currentStep  = 1,
                    onBackClick  = onBack
                )
                Step1Fournisseur(
                    selectedSupplier   = formSupplier,
                    canChangeSupplier  = !isEdit,
                    onChooseSupplier   = { navController.navigate(Screen.PurchaseFormSupplierPicker.route) },
                    onNext             = { navController.navigate(Screen.PurchaseFormProducts.route) }
                )
            }
        }

        composable(Screen.PurchaseFormSupplierPicker.route) { entry ->
            remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = purchaseFormSession(navController, graphRoute, entry.destination.route, viewModel, onBack)
            val supplierViewModel = supplierViewModel()
            // Searched and paged in SQL (PERF-01): the picker no longer holds every supplier
            val picker = supplierViewModel.picker
            val pagedSuppliers = picker.items.collectAsLazyPagingItems()
            // The picker outlives this screen (its pages are cached in the ViewModel): each visit starts unsearched
            DisposableEffect(picker) { onDispose { picker.search = "" } }
            val formSupplier by session.formSupplier.collectAsStateWithLifecycle()
            var showAddSupplierDialog by remember { mutableStateOf(false) }
            var newSupplierName by remember { mutableStateOf("") }
            var newSupplierPhone by remember { mutableStateOf("") }
            // Why the new supplier was not saved: the dialog stays open with what was typed
            var newSupplierError by remember { mutableStateOf("") }

            if (showAddSupplierDialog) {
                AlertDialog(
                    onDismissRequest = { showAddSupplierDialog = false; newSupplierName = ""; newSupplierPhone = ""; newSupplierError = "" },
                    title = { Text(stringResource(R.string.products_form_new_supplier)) },
                    text  = {
                        Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                            OutlinedTextField(
                                value         = newSupplierName,
                                onValueChange = { newSupplierName = it },
                                placeholder   = { Text(stringResource(R.string.purchases_supplier_name_required)) },
                                singleLine    = true,
                                shape         = DsShapes.medium,
                                modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                                colors        = dsTextFieldColors(
                                    focusedBorderColor   = DsColors.Primary,
                                    unfocusedBorderColor = DsColors.Border
                                )
                            )
                            OutlinedTextField(
                                value         = newSupplierPhone,
                                onValueChange = { newSupplierPhone = westernDigits(it) },
                                placeholder   = { Text(stringResource(R.string.purchases_phone_optional)) },
                                singleLine    = true,
                                shape         = DsShapes.medium,
                                modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                                colors        = dsTextFieldColors(
                                    focusedBorderColor   = DsColors.Primary,
                                    unfocusedBorderColor = DsColors.Border
                                )
                            )
                            if (newSupplierError.isNotEmpty()) {
                                Text(newSupplierError, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            if (newSupplierName.isNotBlank()) {
                                newSupplierError = ""
                                supplierViewModel.addSupplier(
                                    supplier = mapOf(
                                        "name"            to newSupplierName.trim(),
                                        "phone"           to newSupplierPhone.trim().ifEmpty { null },
                                        "balance"         to 0.0,
                                        "initial_balance" to 0.0
                                    ),
                                    onSuccess = {
                                        showAddSupplierDialog = false
                                        newSupplierName  = ""
                                        newSupplierPhone = ""
                                    },
                                    onError = { error -> newSupplierError = error },
                                    // The new supplier, as saved, is the one chosen
                                    onAdded = { added ->
                                        session.setFormSupplier(added)
                                        navController.popBackStack()
                                    }
                                )
                            }
                        }) {
                            Text(stringResource(R.string.common_action_add), color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAddSupplierDialog = false; newSupplierName = ""; newSupplierPhone = ""; newSupplierError = "" }) {
                            Text(stringResource(R.string.common_action_cancel))
                        }
                    },
                    containerColor    = DsColors.Surface,
                    titleContentColor = DsColors.TextPrimary,
                    textContentColor  = DsColors.TextSecondary
                )
            }

            BackHandler { navController.popBackStack() }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DsColors.SurfaceMuted)
            ) {
                DsTopAppBar(
                    title   = stringResource(R.string.purchases_choose_supplier),
                    leading = DsTopBarLeading.Back({ navController.popBackStack() })
                ) {
                    DsTopBarAddButton(
                        contentDescription = stringResource(R.string.products_form_new_supplier),
                        onClick            = { showAddSupplierDialog = true },
                        containerColor     = DsColors.PrimaryDark,
                        modifier           = Modifier.padding(end = DsSpacing.md)
                    )
                }
                DsCompactSearchField(
                    value         = picker.search,
                    onValueChange = { picker.search = it },
                    placeholder   = stringResource(R.string.purchases_search_supplier),
                    modifier      = Modifier.padding(horizontal = DsSpacing.lg)
                )
                Spacer(Modifier.height(DsSpacing.sm))
                val supplierListState = rememberLazyListState()
                ScrollToTopBox(supplierListState, Modifier, ScrollTopClearance.Edge) {
                LazyColumn(
                    state               = supplierListState,
                    contentPadding      = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    items(count = pagedSuppliers.itemCount, key = pagedSuppliers.itemKey { it.id }, contentType = { "supplier" }) { index ->
                        val supplier = pagedSuppliers[index]
                        if (supplier == null) { com.distrigo.app.ui.common.PartyRowPlaceholder(); return@items }
                        Card(
                            modifier  = Modifier.fillMaxWidth().clickable {
                                session.setFormSupplier(supplier)
                                navController.popBackStack()
                            },
                            shape     = DsShapes.large,
                            colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
                            elevation = CardDefaults.cardElevation(0.dp),
                            border    = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                        ) {
                            Row(
                                modifier          = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val color        = avatarColor(supplier.name)
                                val initials     = supplier.name.split(" ").take(2)
                                    .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
                                Box(
                                    modifier         = Modifier.size(40.dp).clip(DsShapes.pill),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(modifier = Modifier.fillMaxSize().background(color.copy(alpha = 0.13f)))
                                    Text(initials, fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = color)
                                }
                                Spacer(Modifier.width(DsSpacing.md))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(supplier.name, fontWeight = FontWeight.SemiBold, fontSize = DsTextSize.body, color = DsColors.TextPrimary)
                                    Row(
                                        verticalAlignment     = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Phone, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(11.dp))
                                        Text(westernDigits(supplier.phone ?: ""), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
                                    }
                                }
                                if (formSupplier?.id == supplier.id) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
                }
            }
        }

        composable(Screen.PurchaseFormProducts.route) { entry ->
            val money = LocalMoneyFormatter.current
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = purchaseFormSession(navController, graphRoute, entry.destination.route, viewModel, onBack)
            val productViewModel = productViewModel()
            val orderIdArg = parentEntry.arguments?.getInt("orderId")?.takeIf { it != -1 }
            val supplierIdArg = parentEntry.arguments?.getInt("supplierId")?.takeIf { it != -1 }
            val isEdit = orderIdArg != null
            // Paged from the database with the search and filters applied there, and cached on the
            // session — see PagedProductList. The list no longer holds the whole catalogue.
            val pagedProducts = session.productList.items.collectAsLazyPagingItems()
            val productCount by session.productList.count.collectAsStateWithLifecycle()
            val formSupplier by session.formSupplier.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            var showScanner by remember { mutableStateOf(false) }
            var showAddProductScreen by remember { mutableStateOf(false) }
            var pendingNewProductId by remember { mutableStateOf<Int?>(null) }
            var showFilterSheet by remember { mutableStateOf(false) }
            val categories by productViewModel.categories.collectAsStateWithLifecycle()
            val sousCategories by productViewModel.sousCategories.collectAsStateWithLifecycle()
            val marques by productViewModel.marques.collectAsStateWithLifecycle()
            val suppliers by productViewModel.suppliers.collectAsStateWithLifecycle()

            // Search, filters and scroll position belong to the session, not to this destination —
            // see "Step 02 browsing state" on PurchaseFormSessionViewModel. The list reopens as it
            // was left whether the user went back to the supplier, on to the cart, or to validation.
            val search  = session.productSearch
            val filters = session.productFilters
            val step2ListState = rememberLazyListState(
                initialFirstVisibleItemIndex        = session.productListIndex,
                initialFirstVisibleItemScrollOffset = session.productListOffset
            )
            // The grid's place, from the same index: a product's index is the same in both views (docs/product_grid_plan.md)
            val step2GridState = rememberLazyGridState(
                initialFirstVisibleItemIndex        = session.productListIndex,
                initialFirstVisibleItemScrollOffset = session.productListOffset
            )
            DisposableEffect(step2ListState, step2GridState) {
                onDispose {
                    // Where the view on screen was left is where Step 02 reopens, in either view
                    val grid = session.productGrid
                    session.productListIndex  = if (grid) step2GridState.firstVisibleItemIndex else step2ListState.firstVisibleItemIndex
                    session.productListOffset = if (grid) step2GridState.firstVisibleItemScrollOffset else step2ListState.firstVisibleItemScrollOffset
                }
            }

            // Auto-add a freshly created product ("Nouveau produit") to the cart. Read by id once
            // it is saved — onSaved fires after the insert has committed — rather than waited for
            // in a catalogue this screen no longer holds.
            LaunchedEffect(pendingNewProductId) {
                val id = pendingNewProductId ?: return@LaunchedEffect
                val newProduct = session.liveProduct(id) ?: return@LaunchedEffect
                // Seeded exactly as a tap on the list is, so a product starts with the same
                // line however it reached the cart.
                session.addToCart(newProduct)
                pendingNewProductId = null
            }

            // Edit prefill lives on PurchaseFormSessionViewModel, which is the only writer of the
            // form state and the only place the draft fingerprint is captured. A second prefill
            // here would re-add the original lines with defaulted colis/expiry values whenever an
            // edit's cart was emptied, silently rewriting the bon on the next save.

            if (showAddProductScreen) {
                BackHandler { showAddProductScreen = false }
                com.distrigo.app.ui.products.ProductFormScreen(
                    onBack  = { showAddProductScreen = false },
                    onSaved = { newProductId ->
                        showAddProductScreen = false
                        pendingNewProductId = newProductId
                    }
                )
                return@composable
            }

            if (showScanner) {
                BackHandler { showScanner = false }
                BarcodeScannerScreen(
                    onBarcodeScanned = { code -> session.productSearch = code; showScanner = false },
                    onClose = { showScanner = false }
                )
                return@composable
            }

            BackHandler {
                if (supplierIdArg != null) onBack() else navController.popBackStack()
            }

            val activeFilterChips = productFilterChips(LocalContext.current.resources, filters, categories, sousCategories, marques, suppliers, stringResource(R.string.common_label_purchase_price), money)
            val total = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitCost) })

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                PurchaseFormHeader(
                    isEdit       = isEdit,
                    orderLabel   = documentLabel("purchase_order", orderIdArg, session::documentLabel),
                    supplierName = formSupplier?.name,
                    stepLabel    = stringResource(R.string.common_step_products),
                    currentStep  = 2,
                    onBackClick  = { if (supplierIdArg != null) onBack() else navController.popBackStack() }
                )

                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {

                    // ── Search ── compact and filled, in the proportions of a messaging app's search
                    // bar rather than a form field's. The query rules are unchanged; the placeholder
                    // is shorter because the scanner beside it already says "or scan a barcode".
                    DsCompactSearchField(
                        value         = search,
                        onValueChange = { session.productSearch = it },
                        placeholder   = stringResource(R.string.common_search_product),
                        modifier      = Modifier
                            .padding(horizontal = DsSpacing.lg)
                            .padding(top = DsSpacing.md)
                    ) {
                        // This bon's view, beside the scanner (docs/product_grid_plan.md, G-D4 and §5)
                        PickerViewSwitch(isGrid = session.productGrid, onGridChange = { keepPlace(it, step2ListState, step2GridState); session.productGrid = it })
                        DsCompactSearchAction(
                            icon               = Icons.Default.QrCodeScanner,
                            contentDescription = stringResource(R.string.common_cd_scan_barcode),
                            tint               = DsColors.PrimaryDark,
                            onClick            = { showScanner = true }
                        )
                    }

                    // ── Count · Filtres · Nouveau produit ── one fixed row; it no longer collapses
                    // on scroll. The count is the one that ellipsizes on a narrow screen, so neither
                    // action is ever clipped.
                    ProductCountAndFilters(
                        count         = productCount,
                        filtersActive = filters.isActive,
                        onOpenFilters = { showFilterSheet = true }
                    ) {
                        Spacer(Modifier.width(DsSpacing.sm))
                        Step2Chip(
                            icon      = Icons.Default.Add,
                            label     = stringResource(R.string.products_form_new_title),
                            container = DsColors.PrimaryDark,
                            content   = Color.White,
                            onClick   = { showAddProductScreen = true }
                        )
                    }

                    ActiveProductFilterChips(activeFilterChips, onChange = { session.productFilters = it })

                    if (showFilterSheet) {
                        PurchaseProductFilterSheet(
                            filters        = filters,
                            categories     = categories,
                            sousCategories = sousCategories,
                            marques        = marques,
                            suppliers      = suppliers,
                            resultCount    = productCount ?: 0,
                            onChange       = { session.productFilters = it },
                            onDismiss      = { showFilterSheet = false }
                        )
                    }

                    fun removeFromCart(product: Product) =
                        session.setFormCartItems(session.formCartItems.value.filter { it.product.id != product.id })

                    // Filtering can leave nothing; say so, and offer the way back, instead of an
                    // empty white list that looks like a missing catalogue. The same in both views.
                    val filtering = search.isNotBlank() || filters.isActive
                    val noMatch: @Composable () -> Unit = {
                        Column(
                            modifier            = Modifier.fillMaxWidth().padding(top = DsSpacing.xxl),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(stringResource(R.string.purchases_no_product_match), color = DsColors.TextSecondary, fontWeight = FontWeight.Medium)
                            TextButton(onClick = {
                                session.productSearch  = ""
                                session.productFilters = ProductListFilters()
                            }) {
                                Text(stringResource(R.string.purchases_clear_search_filters), color = DsColors.Primary, fontSize = DsTextSize.bodySmall)
                            }
                        }
                    }

                    if (!session.productGrid) {
                    ScrollToTopBox(step2ListState, Modifier.weight(1f), ScrollTopClearance.Edge) {
                    LazyColumn(
                        state               = step2ListState,
                        modifier            = Modifier.fillMaxSize(),
                        contentPadding      = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.lg),
                        verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                    ) {
                        items(count = pagedProducts.itemCount, key = pagedProducts.itemKey { it.id }) { index ->
                            val product = pagedProducts[index] ?: return@items
                            val isInCart = cartItems.any { it.product.id == product.id }
                            val isLow    = product.stock < product.min_stock

                            Card(
                                modifier  = Modifier.fillMaxWidth(),
                                shape     = DsShapes.large,
                                colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
                                elevation = CardDefaults.cardElevation(0.dp),
                                border    = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    when {
                                        isInCart -> DsColors.Primary
                                        isLow    -> DsColors.Danger
                                        else     -> DsColors.Border
                                    }
                                )
                            ) {
                                Row(
                                    modifier          = Modifier.padding(DsSpacing.md),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier         = Modifier
                                            .size(42.dp)
                                            .clip(DsShapes.medium)
                                            .background(if (isInCart) DsColors.PrimaryLight else DsColors.SurfaceSunken),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        EntityImage(
                                            ref                = product.image_uri,
                                            contentDescription = null,
                                            modifier           = Modifier.fillMaxSize()
                                        ) {
                                            Icon(
                                                if (isInCart) Icons.Default.Check else Icons.Default.ShoppingCart,
                                                contentDescription = null,
                                                tint     = if (isInCart) DsColors.Primary else DsColors.TextSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            product.name,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize   = DsTextSize.bodySmall,
                                            color      = DsColors.TextPrimary,
                                            maxLines   = 1
                                        )
                                        Text(
                                            buildAnnotatedString {
                                                // The category isolated: an Arabic one otherwise pulled the price and « DA » apart
                                                append("\u2068${product.category_name ?: "—"}\u2069 · ")
                                                withStyle(SpanStyle(color = DsColors.Primary, fontWeight = FontWeight.SemiBold)) {
                                                    append(money.da(product.purchase_price))
                                                }
                                            },
                                            fontSize = DsTextSize.caption,
                                            color    = DsColors.TextSecondary
                                        )
                                        Text(
                                            stringResource(R.string.purchases_stock_line, quantityText(product.stock, product.unit_type).asString()),
                                            fontSize = DsTextSize.caption,
                                            color    = if (isLow) DsColors.Danger else DsColors.TextSecondary
                                        )
                                    }
                                    Spacer(Modifier.width(DsSpacing.sm))
                                    // One colis to start: for a `pièce` product that is its catalogue packaging, still
                                    // editable for this bon. At the supplier's last price (docs/remise_plan.md, D5 as amended)
                                    PickerCartButton(
                                        inCart   = isInCart,
                                        onAdd    = { session.addToCart(product) },
                                        onRemove = { removeFromCart(product) }
                                    )
                                }
                            }
                        }

                        if (pagedProducts.itemCount == 0 && pagedProducts.loadState.refresh is LoadState.NotLoading && filtering) {
                            item(key = "no-match") { noMatch() }
                        }
                    }
                    }
                    } else {
                        ScrollToTopBox(step2GridState, Modifier.weight(1f), ScrollTopClearance.Edge) {
                            ProductPickerGrid(
                                products       = pagedProducts,
                                state          = step2GridState,
                                modifier       = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.lg),
                                whenEmpty      = noMatch.takeIf { filtering }
                            ) { product ->
                                PurchaseGridCard(
                                    product  = product,
                                    inCart   = cartItems.any { it.product.id == product.id },
                                    onAdd    = { session.addToCart(product) },
                                    onRemove = { removeFromCart(product) }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DsSpacing.xl, vertical = DsSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.pill)
                                .background(if (cartItems.isNotEmpty()) DsColors.PrimaryDark else DsColors.Surface)
                                .border(1.dp, if (cartItems.isNotEmpty()) Color.Transparent else DsColors.Border, DsShapes.pill)
                                .clickable(enabled = cartItems.isNotEmpty()) { navController.navigate(Screen.PurchaseFormCart.route) }
                                .padding(horizontal = 14.dp, vertical = DsSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                        ) {
                            Box(
                                modifier = Modifier.size(20.dp).clip(DsShapes.pill)
                                    .background(if (cartItems.isNotEmpty()) DsColors.Surface else DsColors.TextSecondary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${cartItems.size}", color = if (cartItems.isNotEmpty()) DsColors.PrimaryDark else Color.White, fontSize = DsTextSize.caption, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                stringResource(R.string.common_my_selection), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold,
                                color = if (cartItems.isNotEmpty()) Color.White else DsColors.TextSecondary
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                money.da(total), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold,
                                color = if (cartItems.isNotEmpty()) Color.White else DsColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        composable(Screen.PurchaseFormCart.route) { entry ->
            val money = LocalMoneyFormatter.current
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = purchaseFormSession(navController, graphRoute, entry.destination.route, viewModel, onBack)
            val productViewModel = productViewModel()
            val orderIdArg = parentEntry.arguments?.getInt("orderId")?.takeIf { it != -1 }
            val isEdit = orderIdArg != null
            val selectedOrder by viewModel.selectedOrder.collectAsStateWithLifecycle()
            val editingOrder = if (isEdit) selectedOrder?.takeIf { it.id == orderIdArg } else null
            val formSupplier by session.formSupplier.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            var expandedCartItemId by remember { mutableStateOf<Int?>(null) }
            val total = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitCost) })

            BackHandler { navController.popBackStack() }

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                DsTopAppBar(
                    title    = stringResource(R.string.common_my_selection),
                    subtitle = formSupplier?.name ?: "",
                    leading  = DsTopBarLeading.Back({ navController.popBackStack() })
                ) {
                    if (cartItems.isNotEmpty()) {
                        TextButton(onClick = { session.setFormCartItems(emptyList()) }) {
                            Text(stringResource(R.string.common_action_empty), color = DsColors.Danger, fontSize = DsTextSize.bodySmall)
                        }
                    }
                    // TextButton brings its own inset; this makes up the standard end margin.
                    Spacer(Modifier.width(DsSpacing.xs))
                }

                if (cartItems.isEmpty()) {
                    Box(
                        modifier         = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(R.drawable.empty_selection),
                                contentDescription = null,
                                modifier = Modifier.size(160.dp)
                            )
                            Spacer(Modifier.height(DsSpacing.sm))
                            Text(stringResource(R.string.common_cart_empty), color = DsColors.TextSecondary, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(DsSpacing.sm))
                            Button(
                                onClick = { navController.popBackStack() },
                                shape   = DsShapes.medium,
                                colors  = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                            ) { Text(stringResource(R.string.common_action_browse_products)) }
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding      = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                        modifier            = Modifier.weight(1f)
                    ) {
                        items(cartItems, key = { it.product.id }) { item ->
                            val isExpanded = expandedCartItemId == item.product.id
                            val history by productViewModel.priceHistory.collectAsStateWithLifecycle()

                            LaunchedEffect(isExpanded, item.product.id) {
                                if (isExpanded) productViewModel.loadPriceHistory(item.product.id)
                            }

                            val priceHistoryValues = history
                                // Not this bon's own prices: by the bon they were paid on — after a remise its price is
                                // the net cost, not the line's (docs/remise_plan.md) — or for a price from before bons
                                // were linked, by its day and price
                                .filterNot {
                                    isEdit && (it.purchase_order_id == orderIdArg ||
                                        (it.purchase_order_id == null && editingOrder != null && it.date.take(10) == editingOrder.date.take(10) && it.unit_cost == item.unitCost))
                                }
                                .take(4)
                                .map { it.unit_cost }

                            val metaLine = if (item.product.unit_type == "pièce")
                                stringResource(R.string.purchases_cart_colis_meta, formatQty(item.nbColis), item.uniteParColis, quantityText(item.quantity, item.product.unit_type).asString())
                            else
                                stringResource(R.string.common_qty_times_price, quantityText(item.quantity, item.product.unit_type).asString(), money.da(item.unitCost))

                            // A restored draft can name a product that has since been deleted. The
                            // line stays visible, under the name the draft stored, because dropping
                            // it silently would change a total the user remembers — but validation
                            // is blocked until they remove it themselves.
                            val isMissingProduct = item.product.id in missingProductIds

                            SelectionCartCard(
                                avatarIcon      = Icons.Default.ShoppingCart,
                                title           = item.product.name,
                                metaLine        = metaLine,
                                totalPriceLabel = money.da(item.quantity * item.unitCost),
                                priceColor      = DsColors.PrimaryDark,
                                imageRef        = item.product.image_uri,
                                neutralAvatar   = true,
                                isExpanded      = isExpanded,
                                onToggleExpand  = { expandedCartItemId = if (isExpanded) null else item.product.id },
                                statusLine      = {
                                    if (isMissingProduct) CartStatusLine(
                                        icon = Icons.Default.WarningAmber,
                                        text = stringResource(R.string.common_cart_product_deleted),
                                        tone = CartStatusTone.DANGER,
                                        // Two lines: this one is an instruction, and at one line the
                                        // column cut it at "pour co…" — the actionable half.
                                        maxLines = 2
                                    ) else CartStatusLine(
                                        icon = Icons.Default.ArrowUpward,
                                        text = stringResource(R.string.purchases_cart_stock_change, formatQty(item.product.stock), quantityText(item.product.stock + item.quantity, item.product.unit_type).asString()),
                                        tone = CartStatusTone.OK
                                    )
                                },
                                expandedContent = {
                                    if (item.product.unit_type == "pièce") {
                                        var uniteParColisStr by remember(item.uniteParColis) { mutableStateOf(item.uniteParColis.toString()) }

                                        // Counted by the colis, so "+" and "−" step one whole colis
                                        // and the pieces follow: 30 to a colis, "+" adds 30. The same
                                        // stepper the carton branch below uses, stepping colis instead
                                        // of cartons. A colis may be split — half a colis of 30 is 15
                                        // pieces — but the pieces it makes must be whole: the line
                                        // says so below, and the bon cannot be confirmed until it is.
                                        QuantityStepper(
                                            label          = stringResource(R.string.purchases_cart_nb_colis),
                                            value          = item.nbColis,
                                            onValueChange  = { newNb ->
                                                session.setFormCartItems(cartItems.map { ci ->
                                                    if (ci.product.id == item.product.id) ci.withNbColis(newNb) else ci
                                                })
                                            },
                                            formatValue    = ::formatQty,
                                            min            = Quantity.STEP,
                                            allowFractions = true
                                        )

                                        Spacer(Modifier.height(DsSpacing.md))

                                        // Seeded from the product's packaging, editable for this bon
                                        // only. Never written back to the product.
                                        OutlinedTextField(
                                            value         = uniteParColisStr,
                                            onValueChange = { raw ->
                                                val digits = westernDigits(raw).filter { it.isDigit() }
                                                uniteParColisStr = digits
                                                val upe = digits.toIntOrNull()
                                                if (upe != null && upe >= 1) {
                                                    session.setFormCartItems(cartItems.map { ci ->
                                                        if (ci.product.id == item.product.id) ci.withUniteParColis(upe) else ci
                                                    })
                                                }
                                            },
                                            modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
                                            label           = { Text(stringResource(R.string.purchases_cart_units_per_colis), fontSize = DsTextSize.caption) },
                                            singleLine      = true,
                                            shape           = DsShapes.medium,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            colors          = dsTextFieldColors(
                                                unfocusedBorderColor = DsColors.Border,
                                                focusedBorderColor   = DsColors.Primary
                                            )
                                        )
                                        Spacer(Modifier.height(DsSpacing.sm))
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(DsShapes.small)
                                                .background(DsColors.SurfaceMuted)
                                                .padding(horizontal = DsSpacing.md, vertical = 8.dp)
                                        ) {
                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                                                Text(stringResource(R.string.purchases_cart_total_pieces) + " ", fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
                                                Text(
                                                    quantityText(item.quantity, item.product.unit_type).asString(),
                                                    fontSize   = DsTextSize.bodySmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color      = if (Quantity.isWhole(item.quantity)) DsColors.Primary else DsColors.Danger
                                                )
                                            }
                                        }
                                        if (!Quantity.isWhole(item.quantity)) {
                                            Spacer(Modifier.height(DsSpacing.xs))
                                            Text(
                                                stringResource(R.string.purchases_cart_whole_pieces),
                                                fontSize = DsTextSize.caption,
                                                color    = DsColors.Danger
                                            )
                                        }
                                    } else {
                                        // A carton product counts cartons; a kg product is bought as
                                        // one total weight (15.750), since bulk weight has no fixed colis.
                                        QuantityStepper(
                                            label         = stringResource(if (item.product.unit_type == ProductUnit.KG) R.string.purchases_cart_total_weight else R.string.purchases_cart_nb_cartons),
                                            value         = item.quantity,
                                            onValueChange = { newQty ->
                                                session.setFormCartItems(cartItems.map { ci ->
                                                    if (ci.product.id == item.product.id) ci.copy(nbColis = newQty, quantity = newQty) else ci
                                                })
                                            },
                                            formatValue   = ::formatQty,
                                            min = Quantity.STEP
                                        )
                                    }

                                    Spacer(Modifier.height(DsSpacing.md))

                                    PriceFieldWithHistory(
                                        price         = item.unitCost,
                                        onPriceChange = { newCost ->
                                            session.setFormCartItems(cartItems.map { ci ->
                                                if (ci.product.id == item.product.id) ci.copy(unitCost = newCost) else ci
                                            })
                                        },
                                        priceHistory  = priceHistoryValues
                                    )

                                    Spacer(Modifier.height(DsSpacing.md))

                                    ExpiryToggleField(
                                        hasExpiry          = item.hasExpiry,
                                        expiryDate         = item.expiryDate,
                                        onHasExpiryChange  = { checked ->
                                            session.setFormCartItems(cartItems.map { ci ->
                                                if (ci.product.id == item.product.id) ci.copy(hasExpiry = checked) else ci
                                            })
                                        },
                                        onExpiryDateChange = { date ->
                                            session.setFormCartItems(cartItems.map { ci ->
                                                if (ci.product.id == item.product.id) ci.copy(expiryDate = date) else ci
                                            })
                                        }
                                    )

                                    Spacer(Modifier.height(4.dp))

                                    TextButton(
                                        onClick  = { session.setFormCartItems(cartItems.filter { it.product.id != item.product.id }) },
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.common_action_remove), color = DsColors.Danger, fontSize = DsTextSize.bodySmall)
                                    }
                                }
                            )
                        }

                        // No note here: the validation step has the bon's note (the owner, 2026-10-19).

                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.large)
                                    .background(DsColors.PrimaryLight)
                                    .padding(DsSpacing.lg),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.common_label_total), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.PrimaryDark)
                                Text(money.da(total), fontSize = DsTextSize.headline, fontWeight = FontWeight.ExtraBold, color = DsColors.PrimaryDark)
                            }
                        }
                    }

                    // ── Bottom action bar: Retour + Suivant ──
                    // popUpTo(Products, inclusive=false) removes Cart from the back stack when
                    // advancing, so back-from-Validation lands directly on Products — matching
                    // the original monolith, where Cart was a modal overlay on step 2 rather than
                    // a real intermediate step, and jumping to Validation always bypassed it.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick  = { navController.popBackStack() },
                            modifier = Modifier.weight(1f).height(52.dp),
                            shape    = DsShapes.large
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(stringResource(R.string.common_action_back), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            onClick  = {
                                navController.navigate(Screen.PurchaseFormValidation.route) {
                                    popUpTo(Screen.PurchaseFormProducts.route) { inclusive = false }
                                }
                            },
                            enabled  = cartItems.isNotEmpty(),
                            modifier = Modifier.weight(1f).height(52.dp),
                            shape    = DsShapes.large,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                        ) {
                            Text(stringResource(R.string.common_action_next), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        composable(Screen.PurchaseFormValidation.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = purchaseFormSession(navController, graphRoute, entry.destination.route, viewModel, onBack)
            val orderIdArg = parentEntry.arguments?.getInt("orderId")?.takeIf { it != -1 }
            val isEdit = orderIdArg != null
            val formSupplier by session.formSupplier.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val montantPaye by session.formMontantPaye.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            // A pièce line whose colis make part of a piece: marked in the cart, and the bon waits for it.
            val fractionalPieces = cartItems.firstOrNull { !Quantity.fitsUnit(it.quantity, it.product.unit_type) }?.product?.name
            var isSaving by remember { mutableStateOf(false) }
            // Why the last save failed: it rolled back and the draft is kept, so the reason is said by the button
            var saveError by remember { mutableStateOf("") }
            val remiseInput by session.formRemiseInput.collectAsStateWithLifecycle()
            val remiseIsPct by session.formRemiseIsPct.collectAsStateWithLifecycle()
            // The lines' total at the supplier's prices, the supplier's remise as typed (docs/remise_plan.md, R5), and what
            // is left to pay: the payment, the advance check and « Confirmer » count on that net. No maximum: « Remise
            // maximale » is for sales (owner, 2026-12-05).
            val gross = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitCost) })
            val remise = com.distrigo.app.data.model.Remise.entry(gross, remiseInput, remiseIsPct, null)
            val total = remise.net

            // What « Montant payé » holds, read as it is saved: null for text a draft kept from before the field cleaned
            // what was typed, which the field marks and « Confirmer » refuses rather than saving 0 (audit 2026-11-09, FIN-01).
            val paid = com.distrigo.app.data.model.Amount.paidOrNull(montantPaye)
            // An amount paid above the total, while the user decides whether it is an advance or a slip.
            var advanceToConfirm by remember { mutableStateOf<Double?>(null) }

            // A form open when the license stops recording: « Confirmer » explains instead (docs/license_l5_enforcement.md §2)
            val license = LocalLicense.current
            fun doSave() {
                if (formSupplier == null) return
                if (license.refuses()) return
                // A restored draft can reference a product that has since been deleted. Saving
                // anyway would throw "Produit introuvable" deep inside the transaction and roll
                // back with nothing the user can act on, so the line has to go first. Part 3 marks
                // it in the cart; this is the block behind that marker.
                if (missingProductIds.isNotEmpty() || fractionalPieces != null) return
                val paidAmount = paid ?: return
                // The field says what is wrong with it; « Confirmer » is off until it is right
                val typedRemise = remise.typed?.takeIf { remise.valid } ?: return
                isSaving = true; saveError = ""
                val orderItems = cartItems.map { ci ->
                    mapOf(
                        "product_id" to ci.product.id,
                        "quantity"   to ci.quantity,
                        "unit_cost"  to ci.unitCost,
                        "nb_colis" to ci.nbColis,
                        "unite_par_colis" to ci.uniteParColis,
                        "has_expiry" to ci.hasExpiry,
                        "expiry_date" to ci.expiryDate
                    )
                }
                // No draft write may land after the save deletes the draft (DATA-01); draftId is read once it has been written
                session.beforeCommit {
                    if (isEdit) {
                        viewModel.updateOrder(
                            id          = orderIdArg!!,
                            supplierId  = formSupplier!!.id,
                            items       = orderItems,
                            note        = note.trim().ifEmpty { null },
                            montantPaye = paidAmount,
                            draftId     = session.draftId,
                            remise      = typedRemise,
                            onSuccess   = { session.onCommitted(); onSaved() },
                            onError     = { error -> session.onCommitFailed(); isSaving = false; saveError = error }
                        )
                    } else {
                        viewModel.createOrder(
                            supplierId  = formSupplier!!.id,
                            date        = LocalDate.now().toString(),
                            items       = orderItems,
                            note        = note.trim().ifEmpty { null },
                            montantPaye = paidAmount,
                            draftId     = session.draftId,
                            remise      = typedRemise,
                            onSuccess   = { session.onCommitted(); onSaved() },
                            onError     = { error -> session.onCommitFailed(); isSaving = false; saveError = error }
                        )
                    }
                }
            }

            // An amount paid above the total is said once more before the bon is saved: paying ahead is allowed, but
            // it is also what a slip of the keyboard looks like (FIN-01). A blocked bon goes to doSave, as before.
            fun requestSave(advanceConfirmed: Boolean = false) {
                if (license.refuses()) return
                val blocked = formSupplier == null || missingProductIds.isNotEmpty() || fractionalPieces != null
                val paidAmount = paid
                if (!advanceConfirmed && !blocked && paidAmount != null) {
                    com.distrigo.app.data.model.Amount.advanceOf(total, paidAmount)?.let { advanceToConfirm = it; return }
                }
                doSave()
            }

            advanceToConfirm?.let { surplus ->
                com.distrigo.app.ui.common.PaidAdvanceDialog(
                    surplus = surplus,
                    onKeep  = { advanceToConfirm = null; requestSave(advanceConfirmed = true) },
                    onFix   = { advanceToConfirm = null }
                )
            }

            BackHandler { navController.popBackStack() }

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                PurchaseFormHeader(
                    isEdit       = isEdit,
                    orderLabel   = documentLabel("purchase_order", orderIdArg, session::documentLabel),
                    supplierName = formSupplier?.name,
                    stepLabel    = stringResource(R.string.common_step_validation),
                    currentStep  = 3,
                    onBackClick  = { navController.popBackStack() }
                )
                Step3Validation(
                    selectedSupplier    = formSupplier,
                    cartItems           = cartItems,
                    remise              = remise,
                    onRemiseInputChange = { session.setFormRemiseInput(it) },
                    onRemiseIsPctChange = { session.setFormRemiseIsPct(it) },
                    montantPaye         = montantPaye,
                    onMontantPayeChange = { session.setFormMontantPaye(it) },
                    note                = note,
                    onNoteChange        = { session.setFormNote(it) },
                    isEdit              = isEdit,
                    isSaving            = isSaving,
                    hasMissingProducts  = missingProductIds.isNotEmpty(),
                    fractionalPieces    = fractionalPieces,
                    saveError           = saveError,
                    onBack              = { navController.popBackStack() },
                    // The cart, not popBackStack: reaching this step pops the cart off
                    // (see the cart's own "Suivant", which popUpTo's the product list), so
                    // going back would land on the products rather than on the line to remove.
                    onFixMissing        = { navController.navigate(Screen.PurchaseFormCart.route) },
                    onConfirm           = { requestSave() }
                )
            }
        }
    }
}
