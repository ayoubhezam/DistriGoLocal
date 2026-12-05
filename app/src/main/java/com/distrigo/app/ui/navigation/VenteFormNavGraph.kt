package com.distrigo.app.ui.navigation

import com.distrigo.app.data.model.Remise
import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.ui.common.productRowSkeletons
import androidx.paging.LoadState
import com.distrigo.app.data.model.Quantity
import com.distrigo.app.ui.common.formatQty
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey

import com.distrigo.app.ui.common.documentLabel
import androidx.activity.compose.BackHandler
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.distrigo.app.ui.tournees.TourneeVenteCartItem
import com.distrigo.app.ui.tournees.TourneeVenteCartRow
import com.distrigo.app.ui.ventes.*
import com.distrigo.app.ui.ventes.VenteFormSessionViewModel
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.common.searchProducts
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.PickerCartButton
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.common.keepPlace
import com.distrigo.app.ui.common.PickerViewSwitch
import com.distrigo.app.data.model.Product
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.distrigo.app.ui.common.ActiveProductFilterChips
import com.distrigo.app.ui.common.productFilterChips
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource

/**
 * Resolves the session that owns this pass through the form, and enters it.
 *
 * Scoped to the graph's back stack entry, so it lives exactly as long as one visit to the form:
 * restored with the entry after process death, destroyed with it when the user leaves. A restored
 * session means "carry on silently"; a fresh entry means the caller was free to ask
 * "Reprendre ou recommencer ?".
 */
@Composable
private fun venteFormSession(
    navController: NavHostController,
    graphRoute   : String,
    route        : String
): VenteFormSessionViewModel {
    val graphEntry = remember(navController, graphRoute) { navController.getBackStackEntry(graphRoute) }
    val session: VenteFormSessionViewModel = hiltViewModel(graphEntry)

    // Entering the session happens here, on every destination, rather than in the first one only.
    // Process death restores the back stack to whichever step the user was on, so the first
    // destination may never compose — a session entry that lived there alone would leave a restored
    // Cart or Validation step staring at an empty form. The call is idempotent.
    val venteId  = graphEntry.arguments?.getInt("venteId")?.takeIf { it != -1 }
    val clientId = graphEntry.arguments?.getInt("clientId")?.takeIf { it != -1 }
    val draftId  = graphEntry.arguments?.getInt("draftId")?.takeIf { it != -1 }
    LaunchedEffect(session) { session.beginOrResumeSession(venteId, clientId, draftId) }

    // Record where the user is — for a future resume that lands on the step they left; nothing
    // reads it yet — and keep the ON_STOP flush attached to whichever step is actually on screen.
    LaunchedEffect(route) { session.setLastStep(route) }
    FlushDraftOnStop(session)

    return session
}

/**
 * Writes the draft on ON_STOP rather than waiting out the autosave debounce, which would otherwise
 * lose its tail if the process died inside the window.
 */
@Composable
private fun FlushDraftOnStop(session: VenteFormSessionViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) session.flushDraft()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

// `viewModel`/`productViewModel`/`clientViewModel` are `@Composable` providers rather than
// pre-resolved instances: NavHost's `builder: NavGraphBuilder.() -> Unit` runs inside a plain
// `remember { navController.createGraph(...) }` call, NOT a @Composable context, so `hiltViewModel()`
// cannot be invoked directly as an argument at the call site (in the raw NavHost{} block). Each
// provider is instead invoked lazily inside this graph's own `composable(...) { }` content
// lambdas, which ARE @Composable — letting the caller decide the scoping (e.g. parent-graph vs.
// per-destination) while keeping this file compilable.
// `routePrefix` namespaces this graph instance's child routes so the SAME function can be
// registered twice per NavHost under two different graph routes (see Screen.VenteFormGraph /
// Screen.VenteFormGraphDirect) without route collisions:
//  - skipClientStep = false: client/vente unknown at entry → starts at the client-picker step.
//  - skipClientStep = true : client or vente already known at entry → starts directly at Products.
//    The client step composable is never registered in this mode, so it can never be navigated
//    to, composed, or animated — not even for a single frame.
//
// The form's own state (client / cart / note / montantPaye) is NOT on the
// `viewModel` provider any more: it lives on VenteFormSessionViewModel, scoped to this graph's
// back stack entry, which is also what enters the session and keeps its Brouillon. The provider
// still supplies the ventes list and the create/update commands. See venteFormSession above.
fun NavGraphBuilder.venteFormGraph(
    navController    : NavHostController,
    graphRoute       : String,
    routePrefix      : String,
    skipClientStep   : Boolean = false,
    viewModel        : @Composable () -> VenteViewModel,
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
            navArgument("venteId")  { type = NavType.IntType; defaultValue = -1 },
            navArgument("clientId") { type = NavType.IntType; defaultValue = -1 },
            navArgument("draftId")  { type = NavType.IntType; defaultValue = -1 },
            navArgument("clientName") { type = NavType.StringType; nullable = true; defaultValue = null }
        )
    ) {
        if (!skipClientStep) {
        composable(clientRoute) { entry ->
            remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = venteFormSession(navController, graphRoute, clientRoute)
            val formClient by session.formClient.collectAsStateWithLifecycle()

            // The one-time init that used to live here -- resetVenteForm() behind a
            // rememberSaveable("initialized") flag, plus two effects resolving the client from the
            // vente or from the clientId argument -- is now the session's beginOrResumeSession.
            // It had to be duplicated on the products step for the skipClientStep entry, and the
            // flag outlived the ViewModel it described across process death. The session owns both
            // halves and cannot get out of step with itself.

            BackHandler { onBack() }

            Step1Client(
                selectedClient = formClient,
                onChooseClient = { navController.navigate(clientPickerRoute) },
                onNext         = { navController.navigate(productsRoute) },
                onBack         = onBack
            )
        }

        composable(clientPickerRoute) { entry ->
            remember(entry) { navController.getBackStackEntry(graphRoute) }
            val session = venteFormSession(navController, graphRoute, clientPickerRoute)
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
            val session = venteFormSession(navController, graphRoute, productsRoute)
            val viewModel = viewModel()
            val productViewModel = productViewModel()
            val venteId = parentEntry.arguments?.getInt("venteId")?.takeIf { it != -1 }
            val clientNameArg = parentEntry.arguments?.getString("clientName")
            val editSource by session.editSource.collectAsStateWithLifecycle()
            // Held by the section the form opens from, so its pages are cached from one sale to the
            // next — see ProductPicker; cleared for each new sale.
            val picker = viewModel.saleProducts
            remember(parentEntry.id) { picker.startSale(parentEntry.id); true }
            val pagedProducts = picker.list.items.collectAsLazyPagingItems()
            val productCount by picker.list.count.collectAsStateWithLifecycle()
            val formClient by session.formClient.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val stockPolicy by session.stockPolicy.collectAsStateWithLifecycle()
            val search = picker.search
            val filters = picker.filters
            var showFilterSheet by remember { mutableStateOf(false) }
            val categories by productViewModel.categories.collectAsStateWithLifecycle()
            val sousCategories by productViewModel.sousCategories.collectAsStateWithLifecycle()
            val marques by productViewModel.marques.collectAsStateWithLifecycle()
            val filterSuppliers by productViewModel.suppliers.collectAsStateWithLifecycle()
            var showScanner by remember { mutableStateOf(false) }

            // Two blocks used to live here and are now the session's:
            //  - a copy of the client step's one-time init, needed because in skipClientStep mode
            //    that step is never entered. The session enters on every destination, so there is
            //    nothing left to duplicate.
            //  - the edit prefill that rebuilt the cart from the vente. It ran off whichever
            //    destination happened to compose first, which a process-death restore does not
            //    guarantee; prefillEditFromVente runs on every path into the graph instead, and
            //    it is also the half that has to stay in step with the fingerprint's mirror of it.

            // Each cart line's product is kept current by the session now (resyncCart), watching the
            // cart's own products rather than the whole catalogue.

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
                    title         = if (venteId != null) (documentLabel("vente", venteId, session::documentLabel)?.let { stringResource(R.string.ventes_edit_title_with_number, it) } ?: stringResource(R.string.ventes_edit_sale)) else stringResource(R.string.dashboard_sale_depot),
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
                                )
                            }

                            // One add and one remove, for the list and the grid (docs/product_grid_plan.md).
                            // Strict stock: a product the dépôt has none of cannot start a line. A camion
                            // sale being edited is capped by the camion instead.
                            fun isDepotEmpty(product: Product) = editSource != "camion" &&
                                (stockPolicy.depotCap(product)?.let { it <= 0.0 } ?: false)
                            fun addToCart(product: Product) {
                                // Read live, not from this frame: a second tap before the screen redraws adds nothing
                                val items = session.formCartItems.value
                                if (items.any { it.product.id == product.id }) return
                                // Strict stock: a first line of 1 unless the dépôt holds less than one (half a carton).
                                val cap = if (editSource == "camion") null else stockPolicy.depotCap(product)
                                session.setFormCartItems(
                                    items + VenteCartItem(
                                        product   = product,
                                        quantity  = Quantity.firstLine(product.unit_type, cap),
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
                                    val depotEmpty = isDepotEmpty(product)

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
                                            Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                                                Text(
                                                    if (depotEmpty && !isInCart) stringResource(R.string.ventes_stock_depot_out, formatQty(product.stock - product.camion_stock))
                                                    else stringResource(R.string.ventes_stock_depot, formatQty(product.stock - product.camion_stock)),
                                                    fontSize = DsTextSize.caption,
                                                    color    = if (depotEmpty && !isInCart) DsColors.Danger else DsColors.TextSecondary
                                                )
                                                Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                                            }
                                        }

                                        Spacer(Modifier.width(DsSpacing.sm))

                                        PickerCartButton(
                                            inCart   = isInCart,
                                            onAdd    = { addToCart(product) },
                                            onRemove = { removeFromCart(product) },
                                            enabled  = !depotEmpty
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
                                        DepotSaleGridCard(
                                            product    = product,
                                            inCart     = cartItems.any { it.product.id == product.id },
                                            depotEmpty = isDepotEmpty(product),
                                            onAdd      = { addToCart(product) },
                                            onRemove   = { removeFromCart(product) }
                                        )
                                    }
                                }
                            }
                        }
                    }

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
            val session = venteFormSession(navController, graphRoute, cartRoute)
            val productViewModel = productViewModel()
            val venteId = parentEntry.arguments?.getInt("venteId")?.takeIf { it != -1 }
            val editSource by session.editSource.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            val stockPolicy by session.stockPolicy.collectAsStateWithLifecycle()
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
                            val isRowExpanded = expandedCartItemId == item.product.id
                            val toggleExpand: () -> Unit = {
                                expandedCartItemId = if (isRowExpanded) null else item.product.id
                            }
                            val changeQuantity: (Double) -> Unit = { newQty ->
                                session.setFormCartItems(cartItems.map {
                                    if (it.product.id == item.product.id) it.copy(quantity = newQty) else it
                                })
                            }
                            val changePrice: (Double) -> Unit = { newPrice ->
                                session.setFormCartItems(cartItems.map {
                                    if (it.product.id == item.product.id) it.copy(unitPrice = newPrice) else it
                                })
                            }
                            val removeItem: () -> Unit = {
                                session.setFormCartItems(cartItems.filter { it.product.id != item.product.id })
                            }

                            if (editSource == "camion") {
                                TourneeVenteCartRow(
                                    item = TourneeVenteCartItem(
                                        product   = item.product,
                                        quantity  = item.quantity,
                                        unitPrice = item.unitPrice
                                    ),
                                    isExpanded       = isRowExpanded,
                                    onToggleExpand   = toggleExpand,
                                    onQuantityChange = changeQuantity,
                                    onPriceChange    = changePrice,
                                    onRemove         = removeItem
                                )
                            } else {
                                VenteCartRow(
                                    item             = item,
                                    // A restored draft can name a product that has since been
                                    // deleted. The line stays visible, under the name the draft
                                    // stored, because dropping it silently would change a total
                                    // the user remembers — but validation is blocked until they
                                    // remove it themselves.
                                    isMissingProduct = item.product.id in missingProductIds,
                                    depotCap         = stockPolicy.depotCap(item.product),
                                    isExpanded       = isRowExpanded,
                                    onToggleExpand   = toggleExpand,
                                    onQuantityChange = changeQuantity,
                                    onPriceChange    = changePrice,
                                    onRemove         = removeItem
                                )
                            }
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
            val money = LocalMoneyFormatter.current
            val parentEntry = remember(entry) { navController.getBackStackEntry(graphRoute) }
            val viewModel = viewModel()
            val session = venteFormSession(navController, graphRoute, validationRoute)
            val clientViewModel = clientViewModel()
            val venteId = parentEntry.arguments?.getInt("venteId")?.takeIf { it != -1 }
            val isEdit = venteId != null
            val formClient by session.formClient.collectAsStateWithLifecycle()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            val montantPaye by session.formMontantPaye.collectAsStateWithLifecycle()
            val missingProductIds by session.missingProductIds.collectAsStateWithLifecycle()
            val stockPolicy by session.stockPolicy.collectAsStateWithLifecycle()
            val editSource by session.editSource.collectAsStateWithLifecycle()
            var isSaving by remember { mutableStateOf(false) }
            var saveError by remember { mutableStateOf("") }
            // Edit mode: the saved sale and what saving over it changes, while the user decides.
            var editConfirm by remember { mutableStateOf<Pair<com.distrigo.app.data.model.Vente, List<com.distrigo.app.core.text.UiText>>?>(null) }
            val remiseInput by session.formRemiseInput.collectAsStateWithLifecycle()
            val remiseIsPct by session.formRemiseIsPct.collectAsStateWithLifecycle()
            val remiseMaxPct by session.remiseMaxPct.collectAsStateWithLifecycle()
            // The lines' total, the remise as typed (docs/remise_plan.md), and what is left to pay: the payment, the
            // advance check and « Confirmer » count on that net
            val gross = com.distrigo.app.data.model.Amount.documentTotal(cartItems.map { com.distrigo.app.data.model.Amount.lineTotal(it.quantity, it.unitPrice) })
            val remise = Remise.entry(gross, remiseInput, remiseIsPct, remiseMaxPct)
            val total = remise.net
            // Strict stock: a line the dépôt can no longer cover, marked in the cart. A camion sale
            // being edited is checked against the camion by the repository instead.
            val overStockProduct = if (editSource == "camion") null
                else cartItems.firstOrNull { stockPolicy.exceedsDepot(it.product, it.quantity) }?.product?.name
            // What « Montant payé » holds, read as it is saved: null for text a draft kept from before the field cleaned
            // what was typed, which the field marks and « Confirmer » refuses rather than saving 0 (audit 2026-11-09, FIN-01).
            val paid = com.distrigo.app.data.model.Amount.paidOrNull(montantPaye)
            // An amount paid above the total, while the user decides whether it is an advance or a slip.
            var advanceToConfirm by remember { mutableStateOf<Double?>(null) }

            // A form open when the license stops recording: « Confirmer » explains instead (docs/license_l5_enforcement.md §2)
            val license = LocalLicense.current
            fun doSave() {
                if (formClient == null) return
                if (license.refuses()) return
                // A restored draft can reference a product that has since been deleted. Saving
                // anyway throws "Produit introuvable" inside the commit transaction — it rolls
                // back, so nothing is corrupted, but the button appears to do nothing at all.
                // The line has to go first. The cart step marks it; this is the block behind
                // that marker, matching what Achats has always done.
                if (missingProductIds.isNotEmpty() || overStockProduct != null) return
                val paidAmount = paid ?: return
                // The field says what is wrong with it; « Confirmer » is off until it is right
                val typedRemise = remise.typed?.takeIf { remise.valid } ?: return
                isSaving = true; saveError = ""
                val items = cartItems.map { ci ->
                    mapOf("product_id" to ci.product.id, "quantity" to ci.quantity, "unit_price" to ci.unitPrice)
                }
                // No draft write may land after the save deletes the draft (DATA-01); draftId is read once it has
                // been written, so a draft just created goes with the sale
                session.beforeCommit {
                    if (isEdit) {
                        viewModel.updateVente(
                            id = venteId!!, clientId = formClient!!.id, items = items,
                            note = note.trim().ifEmpty { null }, montantPaye = paidAmount,
                            draftId = session.draftId,
                            remise = typedRemise,
                            onSuccess = {
                                session.onCommitted()
                                clientViewModel.loadTransactions(formClient!!.id)
                                viewModel.saleProducts.reset()
                                onSaved()
                            },
                            onError = { error -> session.onCommitFailed(); isSaving = false; saveError = error }
                        )
                    } else {
                        viewModel.createVente(
                            clientId = formClient!!.id, tourneeId = null, source = "depot", items = items,
                            note = note.trim().ifEmpty { null }, montantPaye = paidAmount,
                            draftId = session.draftId,
                            remise = typedRemise,
                            onSuccess = {
                                session.onCommitted()
                                clientViewModel.loadTransactions(formClient!!.id)
                                viewModel.saleProducts.reset()
                                onSaved()
                            },
                            onError = { error -> session.onCommitFailed(); isSaving = false; saveError = error }
                        )
                    }
                }
            }

            // An edit rewrites the sale's stock, total and payment, so it first says what changes —
            // compared against the sale as saved now, not as it was when the form opened. Nothing
            // changed, nothing to ask. A blocked save (missing product, strict stock) goes straight
            // to doSave, which shows why.
            //
            // Before either, an amount paid above the total is said once more ([advanceConfirmed] false): paying
            // ahead is allowed, but it is also what a slip of the keyboard looks like (FIN-01).
            fun requestSave(advanceConfirmed: Boolean = false) {
                if (license.refuses()) return
                val blocked = formClient == null || missingProductIds.isNotEmpty() || overStockProduct != null
                val paidAmount = paid ?: return
                if (!advanceConfirmed && !blocked) {
                    com.distrigo.app.data.model.Amount.advanceOf(total, paidAmount)?.let { advanceToConfirm = it; return }
                }
                val id = venteId
                if (id == null || blocked) {
                    doSave(); return
                }
                viewModel.loadSavedVente(id) { saved ->
                    if (saved == null) { doSave(); return@loadSavedVente }
                    val effects = com.distrigo.app.ui.ventes.venteEditEffects(
                        original = saved,
                        lines    = cartItems.map {
                            com.distrigo.app.ui.ventes.EditedLine(it.product.id, it.product.name, it.product.unit_type, it.quantity)
                        },
                        newTotal  = total,
                        newPaid   = paidAmount,
                        newRemise = remise.applied.amount,
                        money    = money
                    )
                    if (effects.isEmpty()) doSave() else editConfirm = saved to effects
                }
            }

            advanceToConfirm?.let { surplus ->
                com.distrigo.app.ui.common.PaidAdvanceDialog(
                    surplus = surplus,
                    onKeep  = { advanceToConfirm = null; requestSave(advanceConfirmed = true) },
                    onFix   = { advanceToConfirm = null }
                )
            }

            editConfirm?.let { (saved, effects) ->
                com.distrigo.app.ui.ventes.VenteEditConfirmDialog(
                    original  = saved,
                    effects   = effects,
                    onConfirm = { editConfirm = null; doSave() },
                    onDismiss = { editConfirm = null }
                )
            }

            BackHandler { navController.popBackStack() }

            Step3Validation(
                title               = if (venteId != null) (documentLabel("vente", venteId, session::documentLabel)?.let { stringResource(R.string.ventes_edit_title_with_number, it) } ?: stringResource(R.string.ventes_edit_sale)) else stringResource(R.string.dashboard_sale_depot),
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
                saveError           = saveError,
                hasMissingProducts  = missingProductIds.isNotEmpty(),
                overStockProduct    = overStockProduct,
                onBack              = { navController.popBackStack() },
                onConfirm           = { requestSave() }
            )
        }
    }
}
