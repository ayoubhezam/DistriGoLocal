package com.distrigo.app.ui.navigation

import com.distrigo.app.data.model.Remise
import com.distrigo.app.core.text.appText
import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.ui.common.productRowSkeletons
import androidx.paging.LoadState
import com.distrigo.app.data.model.Quantity
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey

import com.distrigo.app.data.model.barcodeContains
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navArgument
import com.distrigo.app.ui.clients.ClientViewModel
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
import com.distrigo.app.ui.tournees.Step1Client
import com.distrigo.app.ui.tournees.Step3Validation
import com.distrigo.app.ui.tournees.TourneeVenteCartItem
import com.distrigo.app.ui.tournees.TourneeVenteCartRow
import com.distrigo.app.ui.tournees.TourneeVenteFormSessionViewModel
import com.distrigo.app.ui.tournees.TourneeViewModel
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.ventes.VenteViewModel
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.PickerCartButton
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.common.keepPlace
import com.distrigo.app.ui.common.PickerViewSwitch
import com.distrigo.app.data.model.Product
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.distrigo.app.ui.tournees.TourneeSaleGridCard
import com.distrigo.app.ui.common.ActiveProductFilterChips
import com.distrigo.app.ui.common.productFilterChips
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource

// Mirrors venteFormGraph (VenteFormNavGraph.kt): form state (client/cart/note/montantPaye) lives
// on the outer TourneesGraph-scoped TourneeViewModel — shared with TourneesHome/TourneesDetail —
// not on a ViewModel scoped to this nested graph, so it's the SAME instance across all 5 steps.
// See TourneeViewModel.formClient/formCartItems/formNote/formMontantPaye.
// `routePrefix` namespaces this graph instance's child routes so the SAME function can be
// registered twice per NavHost under two different graph routes (see
// Screen.TourneeVenteFormGraph / Screen.TourneeVenteFormGraphDirect) without route collisions:
//  - skipClientStep = false: client unknown at entry → starts at the client-picker step.
//  - skipClientStep = true : client already known at entry → starts directly at Products. The
//    client step composable is never registered in this mode, so it can never be navigated to,
//    composed, or animated — not even for a single frame.
/**
 * Resolves the session that owns this pass through the form, and enters it.
 *
 * Scoped to the graph's back stack entry, so it lives exactly as long as one visit to the form:
 * restored with the entry after process death, destroyed with it when the user leaves. A restored
 * session means "carry on silently"; a fresh entry means the caller was free to ask
 * "Reprendre ou recommencer ?".
 *
 * Entering happens here, on every destination, rather than in the first one only. Process death
 * restores the back stack to whichever step the user was on, so the first destination may never
 * compose — a session entry that lived there alone would leave a restored Cart or Validation step
 * staring at an empty form. The call is idempotent.
 */
@Composable
private fun tourneeVenteFormSession(
    navController: NavHostController,
    graphRoute   : String
): TourneeVenteFormSessionViewModel {
    val graphEntry = remember(navController, graphRoute) { navController.getBackStackEntry(graphRoute) }
    val session: TourneeVenteFormSessionViewModel = hiltViewModel(graphEntry)

    val tourneeId = graphEntry.arguments?.getInt("tourneeId") ?: 0
    val clientId  = graphEntry.arguments?.getInt("clientId")?.takeIf { it != -1 }
    val draftId   = graphEntry.arguments?.getInt("draftId")?.takeIf { it != -1 }
    LaunchedEffect(Unit) { session.beginOrResumeSession(tourneeId, clientId, draftId) }
    BonLocationPrompt(session)

    return session
}

/**
 * A rep's sale (docs/p1_plan.md P1.5): once its client is known, Android's own location prompt, once per sale, when
 * the app may not use the location yet. Whatever the answer, the sale goes on; a refusal is the bon's
 * `gps_issue = no_permission`. A manager's phone and every Solo phone never get here ([locatesBon] false).
 */
@Composable
private fun BonLocationPrompt(session: TourneeVenteFormSessionViewModel) {
    if (!session.locatesBon) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val client by session.formClient.collectAsStateWithLifecycle()
    val prompt = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { session.locateBon() }
    LaunchedEffect(client != null) {
        if (client == null || session.locationAsked) return@LaunchedEffect
        val granted = listOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { androidx.core.content.ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (granted) return@LaunchedEffect
        session.locationAsked = true
        prompt.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}

fun NavGraphBuilder.tourneeVenteFormGraph(
    navController    : NavHostController,
    graphRoute       : String,
    routePrefix      : String,
    skipClientStep   : Boolean = false,
    viewModel        : @Composable () -> TourneeViewModel,
    venteViewModel   : @Composable () -> VenteViewModel,
    productViewModel : @Composable () -> ProductViewModel,
    clientViewModel  : @Composable () -> ClientViewModel,
    onBack  : () -> Unit,
    onSaved : () -> Unit
) {
    val clientRoute       = "${routePrefix}_client"
    val clientPickerRoute = "${routePrefix}_client_picker"
    val productsRoute     = "${routePrefix}_products"
    val cartRoute         = "${routePrefix}_cart"
    val validationRoute   = "${routePrefix}_validation"

    navigation(
        startDestination = if (skipClientStep) productsRoute else clientRoute,
        route = graphRoute,
        arguments = listOf(
            navArgument("tourneeId") { type = NavType.IntType },
            navArgument("clientId")  { type = NavType.IntType; defaultValue = -1 },
            navArgument("draftId")   { type = NavType.IntType; defaultValue = -1 },
            navArgument("clientName") { type = NavType.StringType; nullable = true; defaultValue = null }
        )
    ) {
        if (!skipClientStep) {
        composable(clientRoute) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = tourneeVenteFormSession(navController, graphRoute)
            val viewModel = viewModel()
            val clientViewModel = clientViewModel()
            val clientIdArg = parentEntry.arguments?.getInt("clientId")?.takeIf { it != -1 }
            val formClient by session.formClient.collectAsStateWithLifecycle()

            BackHandler { onBack() }

            Step1Client(
                title          = stringResource(R.string.tournees_sale_title, parentEntry.arguments?.getInt("tourneeId") ?: 0),
                selectedClient = formClient,
                onChooseClient = { navController.navigate(clientPickerRoute) },
                onNext         = { navController.navigate(productsRoute) },
                onBack         = onBack
            )
        }

        composable(clientPickerRoute) { entry ->
            remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = tourneeVenteFormSession(navController, graphRoute)
            val viewModel = viewModel()
            val clientViewModel = clientViewModel()
            var showAddClientScreen by remember { mutableStateOf(false) }

            if (showAddClientScreen) {
                BackHandler { showAddClientScreen = false }
                com.distrigo.app.ui.clients.ClientFormScreen(
                    onBack  = { showAddClientScreen = false },
                    onSaved = { newClientId ->
                        showAddClientScreen = false
                        clientViewModel.loadClientsAndUpdate(newClientId) { newClient ->
                            if (newClient != null) {
                                session.setFormClient(newClient)
                                navController.popBackStack()
                            }
                        }
                    }
                )
                return@composable
            }

            BackHandler { navController.popBackStack() }

            val selectedClient = session.formClient.collectAsStateWithLifecycle().value

            com.distrigo.app.ui.common.ClientSearchPicker(
                picker           = clientViewModel.picker,
                selectedClient   = selectedClient,
                onClientSelected = { client ->
                    session.setFormClient(client)
                    navController.popBackStack()
                },
                onBack         = { navController.popBackStack() },
                onAddNewClient = { showAddClientScreen = true }
            )
        }
        }

        composable(productsRoute) { entry ->
            val money = LocalMoneyFormatter.current
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = tourneeVenteFormSession(navController, graphRoute)
            val viewModel = viewModel()
            val productViewModel = productViewModel()
            val tourneeId = parentEntry.arguments!!.getInt("tourneeId")
            val clientNameArg = parentEntry.arguments?.getString("clientName")
            // Only what the camion carries, held by the Tournées section so its pages are cached
            // from one sale to the next; cleared for each new sale.
            val picker = viewModel.camionProducts
            remember(parentEntry.id) { picker.startSale(parentEntry.id); true }
            val pagedProducts = picker.list.items.collectAsLazyPagingItems()
            val productCount by picker.list.count.collectAsStateWithLifecycle()
            val formClient by session.formClient.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val search = picker.search
            val filters = picker.filters
            var showFilterSheet by remember { mutableStateOf(false) }
            val categories by productViewModel.categories.collectAsStateWithLifecycle()
            val sousCategories by productViewModel.sousCategories.collectAsStateWithLifecycle()
            val marques by productViewModel.marques.collectAsStateWithLifecycle()
            val filterSuppliers by productViewModel.suppliers.collectAsStateWithLifecycle()
            var showScanner by remember { mutableStateOf(false) }

            // Each cart line's camion stock is kept current by the session now (resyncCart), watching
            // the cart's own products rather than the whole catalogue.

            if (showScanner) {
                BackHandler { showScanner = false }
                BarcodeScannerScreen(
                    onBarcodeScanned = { code -> picker.search = code; showScanner = false },
                    onClose = { showScanner = false }
                )
                return@composable
            }

            BackHandler {
                if (skipClientStep) { picker.reset(); onBack() } else navController.popBackStack()
            }

            val total = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitPrice) })

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                DsTopAppBar(
                    title         = stringResource(R.string.tournees_sale_title, tourneeId),
                    // The name passed with the route until the client itself is read: right on frame 1.
                    subtitle      = formClient?.name ?: clientNameArg ?: stringResource(R.string.common_choose_client),
                    // Blue once a client is chosen, grey while the step is still open.
                    subtitleColor = if (formClient != null || clientNameArg != null) DsColors.Primary else DsColors.TextSecondary,
                    leading       = DsTopBarLeading.Back({ if (skipClientStep) { picker.reset(); onBack() } else navController.popBackStack() })
                ) {
                    DsStepBadge(stringResource(R.string.common_step_products), 2, 3)
                    Spacer(Modifier.width(DsSpacing.xs))
                }
                HorizontalDivider(color = DsColors.Border, thickness = 1.dp)

                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Both views' places, so a switch keeps the product at the top (docs/product_grid_plan.md)
                            val productListState = rememberLazyListState()
                            val productGridState = rememberLazyGridState()
                            DsCompactSearchField(
                                value         = search,
                                onValueChange = { picker.search = it },
                                placeholder   = stringResource(R.string.common_search_product),
                                modifier      = Modifier.padding(horizontal = DsSpacing.lg).padding(top = DsSpacing.md)
                            ) {
                                // This sale's view, beside the scanner (docs/product_grid_plan.md, G-D4 and §5)
                                PickerViewSwitch(isGrid = picker.grid, onGridChange = { keepPlace(it, productListState, productGridState); picker.grid = it })
                                DsCompactSearchAction(
                                    icon               = Icons.Default.QrCodeScanner,
                                    contentDescription = stringResource(R.string.common_cd_scan_barcode),
                                    tint               = DsColors.PrimaryDark,
                                    onClick            = { showScanner = true }
                                )
                            }

                            // Achats' count / Filtres row and chips: one tool across the three step 02s.
                            ProductCountAndFilters(
                                count         = productCount,
                                filtersActive = filters.isActive,
                                onOpenFilters = { showFilterSheet = true }
                            )
                            ActiveProductFilterChips(
                                productFilterChips(LocalContext.current.resources, filters, categories, sousCategories, marques, filterSuppliers, stringResource(R.string.common_label_sale_price), money),
                                onChange = { picker.filters = it }
                            )
                            if (showFilterSheet) {
                                com.distrigo.app.ui.purchases.PurchaseProductFilterSheet(
                                    filters        = filters,
                                    categories     = categories,
                                    sousCategories = sousCategories,
                                    marques        = marques,
                                    suppliers      = filterSuppliers,
                                    resultCount    = productCount ?: 0,
                                    onChange       = { picker.filters = it },
                                    onDismiss      = { showFilterSheet = false },
                                    priceLabel     = stringResource(R.string.common_label_sale_price),
                                    // The camion's list: dépôt stock bands would say nothing here.
                                    showStockLevel = false,
                                )
                            }

                            // One add and one remove, for the list and the grid (docs/product_grid_plan.md)
                            fun addToCart(product: Product) {
                                // Read live, not from this frame: a second tap before the screen redraws adds nothing
                                val items = session.formCartItems.value
                                if (items.any { it.product.id == product.id }) return
                                session.setFormCartItems(
                                    items + TourneeVenteCartItem(
                                        product   = product,
                                        // One, or what the camion has left when that is less (half a carton).
                                        quantity  = Quantity.firstLine(product.unit_type, product.camion_stock),
                                        unitPrice = product.selling_price
                                    )
                                )
                            }
                            fun removeFromCart(product: Product) =
                                session.setFormCartItems(session.formCartItems.value.filter { it.product.id != product.id })

                            if (!picker.grid) {
                            ScrollToTopBox(productListState, Modifier, ScrollTopClearance.Edge) {
                            LazyColumn(
                                state               = productListState,
                                contentPadding      = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = 80.dp),
                                verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                            ) {
                                // Nothing yet and the first page on its way: rows in place of a blank list.
                                if (pagedProducts.itemCount == 0 && pagedProducts.loadState.refresh is LoadState.Loading) {
                                    productRowSkeletons()
                                }
                                items(count = pagedProducts.itemCount, key = pagedProducts.itemKey { it.id }) { index ->
                                    val product = pagedProducts[index] ?: return@items
                                    val isInCart = cartItems.any { it.product.id == product.id }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(DsShapes.large)
                                            .background(DsColors.Surface)
                                            .border(1.dp, if (isInCart) DsColors.Primary else DsColors.Border, DsShapes.large)
                                            .padding(DsSpacing.md),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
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

                                        Spacer(Modifier.width(DsSpacing.sm))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                product.name,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize   = DsTextSize.body,
                                                color      = DsColors.TextPrimary,
                                                maxLines   = 1
                                            )
                                            Text(
                                                buildAnnotatedString {
                                                    // The category isolated: an Arabic one otherwise pulled the price and « DA » apart
                                                    append("\u2068${product.category_name ?: "—"}\u2069 · ")
                                                    withStyle(SpanStyle(color = DsColors.Primary, fontWeight = FontWeight.SemiBold)) {
                                                        append(money.da(product.selling_price))
                                                    }
                                                },
                                                fontSize = DsTextSize.caption,
                                                color    = DsColors.TextSecondary
                                            )
                                            Text(
                                                stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)),
                                                fontSize = DsTextSize.caption,
                                                color    = DsColors.TextSecondary
                                            )
                                        }

                                        Spacer(Modifier.width(DsSpacing.sm))

                                        PickerCartButton(
                                            inCart   = isInCart,
                                            onAdd    = { addToCart(product) },
                                            onRemove = { removeFromCart(product) }
                                        )
                                    }
                                }
                            }
                            }
                            } else {
                                ScrollToTopBox(productGridState, Modifier, ScrollTopClearance.Edge) {
                                    ProductPickerGrid(
                                        products       = pagedProducts,
                                        state          = productGridState,
                                        contentPadding = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = 80.dp),
                                    ) { product ->
                                        TourneeSaleGridCard(
                                            product  = product,
                                            inCart   = cartItems.any { it.product.id == product.id },
                                            onAdd    = { addToCart(product) },
                                            onRemove = { removeFromCart(product) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ── Cart summary + Suivant ──
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DsSpacing.xl, vertical = DsSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.large)
                                .background(if (cartItems.isNotEmpty()) DsColors.PrimaryDark else DsColors.Surface)
                                .border(1.dp, if (cartItems.isNotEmpty()) Color.Transparent else DsColors.Border, DsShapes.large)
                                .clickable(enabled = cartItems.isNotEmpty()) { navController.navigate(cartRoute) }
                                .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.sm),
                            verticalAlignment     = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                        ) {
                            Box(
                                modifier = Modifier.size(20.dp).clip(DsShapes.pill)
                                    .background(if (cartItems.isNotEmpty()) DsColors.Surface else DsColors.TextTertiary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${cartItems.size}", color = if (cartItems.isNotEmpty()) DsColors.PrimaryDark else Color.White, fontSize = DsTextSize.caption, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                stringResource(R.string.common_my_selection), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold,
                                color = if (cartItems.isNotEmpty()) Color.White else DsColors.TextTertiary
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                money.da(total), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold,
                                color = if (cartItems.isNotEmpty()) Color.White else DsColors.TextTertiary
                            )
                        }
                    }
                }
            }
        }

        composable(cartRoute) { entry ->
            val money = LocalMoneyFormatter.current
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = tourneeVenteFormSession(navController, graphRoute)
            val viewModel = viewModel()
            val productViewModel = productViewModel()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            var expandedCartItemId by remember { mutableStateOf<Int?>(null) }

            val total = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitPrice) })

            BackHandler { navController.popBackStack() }

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                DsTopAppBar(
                    title    = stringResource(R.string.common_my_selection),
                    subtitle = pluralStringResource(R.plurals.common_items_count_short, cartItems.size, cartItems.size),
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

                Spacer(Modifier.height(DsSpacing.sm))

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
                        verticalArrangement = Arrangement.spacedBy(DsSpacing.md),
                        modifier            = Modifier.weight(1f)
                    ) {
                        items(cartItems, key = { "cart_${it.product.id}" }) { item ->
                            TourneeVenteCartRow(
                                item             = item,
                                isMissingProduct = item.product.id in missingProductIds,
                                isExpanded       = expandedCartItemId == item.product.id,
                                onToggleExpand   = {
                                    expandedCartItemId = if (expandedCartItemId == item.product.id) null else item.product.id
                                },
                                onQuantityChange = { newQty ->
                                    session.setFormCartItems(cartItems.map {
                                        if (it.product.id == item.product.id) it.copy(quantity = newQty) else it
                                    })
                                    // An over-stock line has a second cure the others do not:
                                    // asking for less. Re-checked here so lowering the quantity
                                    // lifts the block without the line having to go.
                                    session.reviseOverStock()
                                },
                                onPriceChange = { newPrice ->
                                    session.setFormCartItems(cartItems.map {
                                        if (it.product.id == item.product.id) it.copy(unitPrice = newPrice) else it
                                    })
                                },
                                onRemove = {
                                    session.setFormCartItems(cartItems.filter { it.product.id != item.product.id })
                                }
                            )
                        }

                        // No note here: the validation has the sale's note (2026-10-19).

                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(DsShapes.medium)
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
                        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                    ) {
                        OutlinedButton(
                            onClick  = { navController.popBackStack() },
                            modifier = Modifier.weight(1f).height(52.dp),
                            shape    = DsShapes.medium
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(stringResource(R.string.common_action_back), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            onClick  = { navController.navigate(validationRoute) },
                            enabled  = cartItems.isNotEmpty(),
                            modifier = Modifier.weight(1f).height(52.dp),
                            shape    = DsShapes.medium,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                        ) {
                            Text(stringResource(R.string.common_action_next), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        composable(validationRoute) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = tourneeVenteFormSession(navController, graphRoute)
            val viewModel = viewModel()
            val venteViewModel = venteViewModel()
            val tourneeId = parentEntry.arguments!!.getInt("tourneeId")
            val clientIdArg = parentEntry.arguments?.getInt("clientId")?.takeIf { it != -1 }
            val formClient by session.formClient.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val montantPaye by session.formMontantPaye.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            val overStockProductIds by session.overStockProductIds.collectAsStateWithLifecycle()
            var isSaving by remember { mutableStateOf(false) }
            // Why the last save failed: it rolled back and the draft is kept, so the reason is said by the button
            var saveError by remember { mutableStateOf("") }
            val remiseInput by session.formRemiseInput.collectAsStateWithLifecycle()
            val remiseIsPct by session.formRemiseIsPct.collectAsStateWithLifecycle()
            val remiseMaxPct by session.remiseMaxPct.collectAsStateWithLifecycle()
            // The lines' total, the remise as typed (docs/remise_plan.md), and what is left to pay: the payment, the
            // advance check and « Confirmer » count on that net
            val gross = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitPrice) })
            val remise = Remise.entry(gross, remiseInput, remiseIsPct, remiseMaxPct)
            val total = remise.net

            // One reason at a time, deleted first: a product that no longer exists cannot also be
            // over-stocked, and telling someone to reduce a quantity on a line they have to remove
            // anyway would send them the wrong way.
            val blockedReason = when {
                missingProductIds.isNotEmpty() ->
                    stringResource(R.string.tournees_banner_missing_product)
                overStockProductIds.isNotEmpty() ->
                    stringResource(R.string.tournees_banner_truck_changed)
                else -> null
            }

            // What « Montant payé » holds, read as it is saved: null for text a draft kept from before the field cleaned
            // what was typed, which the field marks and « Confirmer » refuses rather than saving 0 (audit 2026-11-09, FIN-01).
            val paid = com.distrigo.app.data.model.Amount.paidOrNull(montantPaye)
            // An amount paid above the total, while the user decides whether it is an advance or a slip.
            var advanceToConfirm by remember { mutableStateOf<Double?>(null) }

            // A form open when the license stops recording: « Confirmer » explains instead (docs/license_l5_enforcement.md §2)
            val license = LocalLicense.current
            val appContext = LocalContext.current.applicationContext
            fun doSave() {
                if (formClient == null) return
                if (license.refuses()) return
                // The block behind the marker on the cart line. Saving anyway would throw inside
                // createVente's transaction — it rolls back, so nothing is corrupted, but the
                // button would appear to do nothing at all.
                if (blockedReason != null) return
                val paidAmount = paid ?: return
                // The field says what is wrong with it; « Confirmer » is off until it is right
                val typedRemise = remise.typed?.takeIf { remise.valid } ?: return
                isSaving = true; saveError = ""
                val items = cartItems.map { ci ->
                    mapOf(
                        "product_id" to ci.product.id,
                        "quantity"   to ci.quantity,
                        "unit_price" to ci.unitPrice
                    )
                }
                // No draft write may land after the save deletes the draft (DATA-01); draftId is read once it has been written
                session.beforeCommit {
                    venteViewModel.createVente(
                        clientId    = formClient!!.id,
                        tourneeId   = tourneeId,
                        source      = "camion",
                        items       = items,
                        note        = note.trim().ifEmpty { null },
                        montantPaye = paidAmount,
                        // Deleted as the final statement inside the sale's transaction, so the draft
                        // outlives any failure: if the insert, the stock deltas or the balance
                        // recalculation throw, the whole thing rolls back and the unsaved work is
                        // still there to resume.
                        tourneeDraftId = session.draftId,
                        remise      = typedRemise,
                        // A rep's bon: where it was made, read now and never waited for (P1.5)
                        place       = session.bonPlace(),
                        onSuccess   = {
                            session.onCommitted()
                            viewModel.refreshAfterVenteChange(tourneeId)
                            if (clientIdArg != null) {
                                viewModel.markTourneeClientVisited(
                                    tourneeId, clientIdArg,
                                    onSuccess = { viewModel.refreshAfterVenteChange(tourneeId) },
                                    // The sale is saved and this form is gone by now: the tournée it returns to says so
                                    onError   = { error ->
                                        android.widget.Toast.makeText(
                                            appContext, appText(R.string.tournees_visit_not_marked, error), android.widget.Toast.LENGTH_LONG
                                        ).show()
                                    }
                                )
                            } else {
                                viewModel.loadTourneeClients(tourneeId)
                            }
                            viewModel.camionProducts.reset()
                            onSaved()
                        },
                        onError = { error -> session.onCommitFailed(); isSaving = false; saveError = error }
                    )
                }
            }

            // An amount paid above the total is said once more before the sale is saved: paying ahead is allowed,
            // but it is also what a slip of the keyboard looks like (FIN-01). A blocked sale goes to doSave, as before.
            fun requestSave(advanceConfirmed: Boolean = false) {
                if (license.refuses()) return
                val paidAmount = paid
                if (!advanceConfirmed && formClient != null && blockedReason == null && paidAmount != null) {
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

            Step3Validation(
                title               = stringResource(R.string.tournees_sale_title, tourneeId),
                selectedClient      = formClient,
                cartItems           = cartItems,
                remise              = remise,
                remiseMaxPct        = remiseMaxPct,
                onRemiseInputChange = { session.setFormRemiseInput(it) },
                onRemiseIsPctChange = { session.setFormRemiseIsPct(it) },
                montantPaye         = montantPaye,
                onMontantPayeChange = { session.setFormMontantPaye(it) },
                note                = note,
                onNoteChange        = { session.setFormNote(it) },
                isSaving            = isSaving,
                blockedReason       = blockedReason,
                saveError           = saveError,
                onBack              = { navController.popBackStack() },
                onFixBlocked        = { navController.navigate(cartRoute) },
                onConfirm           = { requestSave() }
            )
        }
    }
}
