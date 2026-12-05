package com.distrigo.app.ui.navigation

import com.distrigo.app.ui.common.ScrollToTopBox
import com.distrigo.app.ui.common.ScrollTopClearance
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.diagnostics.rememberTrackedNavController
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.distrigo.app.ui.chargements.ChargementCartItem
import com.distrigo.app.ui.chargements.ChargementCartRow
import com.distrigo.app.ui.chargements.ChargementFormSessionViewModel
import com.distrigo.app.ui.chargements.ChargementViewModel
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.common.keepPlace
import com.distrigo.app.ui.chargements.ChargementGridCard
import com.distrigo.app.ui.chargements.ChargementPickButton
import com.distrigo.app.data.model.Product
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.products.ProductViewModel
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.DsCompactSearchField
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.ui.common.fieldTouchBounds

// Self-contained NavHost, invoked as a plain composable call from StockCamionScreen's existing
// legacy `showNewChargement`/`editingProduct` toggles — mirroring how VentesNavHost/TourneesNavHost
// are invoked as the « Dépôt vente » and « Tournées » tabs. Not a nested graph: ChargementFormScreen had exactly one
// caller (StockCamionScreen), so there's no cross-NavHost sharing need like Vente/Tournée/
// Purchase/Retour had, and preSelectedProductId/draftId are passed as ordinary composable
// parameters (closed over directly) rather than threaded through nav route args, since this
// NavHost is entered via a fresh function call, not via navController.navigate(...).
@Composable
fun ChargementNavHost(
    onBack                 : () -> Unit,
    onSaved                : () -> Unit,
    preSelectedProductId   : Int? = null,
    /** A Brouillon to resume, or null to start clean. */
    draftId                : Int? = null
) {
    val navController = rememberTrackedNavController()

    NavHost(
        navController      = navController,
        startDestination   = Screen.ChargementFormProducts.route,
        route              = Screen.ChargementFormGraph.route,
        enterTransition    = navEnterTransition,
        exitTransition     = navExitTransition,
        popEnterTransition = navPopEnterTransition,
        popExitTransition  = navPopExitTransition
    ) {
        composable(Screen.ChargementFormProducts.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ChargementFormGraph.route) }
            // No ChargementViewModel here any more: the only thing this step ever asked it for was
            // selectedChargement, which existed to pre-fill a correction that nothing ever started.
            val session: ChargementFormSessionViewModel = hiltViewModel(parentEntry)
            LaunchedEffect(Unit) { session.beginOrResumeSession(draftId) }
            val productViewModel: ProductViewModel = hiltViewModel()
            // Paged from the database, cached on the session — see PagedProductList.
            val pagedProducts = session.productList.items.collectAsLazyPagingItems()
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val productCount by session.productList.count.collectAsStateWithLifecycle()
            val search = session.productSearch
            // The scanner, as in the sale forms: what it reads goes in the search, which matches barcodes.
            var showScanner by remember { mutableStateOf(false) }
            if (showScanner) {
                BackHandler { showScanner = false }
                com.distrigo.app.ui.scanner.BarcodeScannerScreen(
                    onBarcodeScanned = { code -> session.productSearch = code; showScanner = false },
                    onClose = { showScanner = false }
                )
                return@composable
            }

            // preSelectedProduct: jump straight to the cart/review screen with that one product
            // pre-added — matches the original's `showCart = preSelectedProduct != null` initial
            // state exactly.
            LaunchedEffect(preSelectedProductId) {
                if (preSelectedProductId != null && cartItems.isEmpty()) {
                    val product = session.liveProduct(preSelectedProductId)
                    if (product != null) {
                        session.setFormCartItems(listOf(ChargementCartItem(product = product, targetCamion = product.camion_stock)))
                        navController.navigate(Screen.ChargementFormCart.route) {
                            popUpTo(Screen.ChargementFormProducts.route) { inclusive = false }
                        }
                    }
                }
            }

            BackHandler { onBack() }

            Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
                DsTopAppBar(
                    title         = stringResource(R.string.chargements_title),
                    subtitle      = if (cartItems.isNotEmpty()) pluralStringResource(R.plurals.common_items_count_short, cartItems.size, cartItems.size) else stringResource(R.string.chargements_select_products),
                    // Blue once something is in the cart, grey while the step is still empty.
                    subtitleColor = if (cartItems.isNotEmpty()) DsColors.Primary else DsColors.TextSecondary,
                    leading       = DsTopBarLeading.Back(onBack)
                )
                com.distrigo.app.ui.designsystem.DsUnloadOnlyNote()

                // Outside the list, not its first item: a search box that scrolls away is gone
                // exactly when a long list makes it useful. Fixed here, as Stock Camion and the
                // tournée detail already have theirs, so only the products move.
                DsCompactSearchField(
                    value         = search,
                    onValueChange = { session.productSearch = it },
                    placeholder   = stringResource(R.string.common_search_product),
                    modifier      = Modifier.padding(horizontal = DsSpacing.lg)
                ) {
                    com.distrigo.app.ui.common.DsCompactSearchAction(
                        icon = Icons.Default.QrCodeScanner, contentDescription = stringResource(R.string.common_cd_scan_barcode),
                        tint = DsColors.PrimaryDark, onClick = { showScanner = true }
                    )
                }

                // One add and one remove, for the list and the grid (docs/product_grid_plan.md)
                fun addToCart(product: Product) {
                    // Read live, not from this frame: a second tap before the screen redraws adds nothing
                    val items = session.formCartItems.value
                    if (items.any { it.product.id == product.id }) return
                    session.setFormCartItems(items + ChargementCartItem(product = product, targetCamion = product.camion_stock))
                }
                fun removeFromCart(product: Product) =
                    session.setFormCartItems(session.formCartItems.value.filter { it.product.id != product.id })

                // The count and the list / grid switch; no filters here. Both views' places, so a switch keeps the
                // product at the top.
                val productListState = rememberLazyListState()
                val productGridState = rememberLazyGridState()
                ProductCountAndFilters(
                    count         = productCount,
                    filtersActive = false,
                    onOpenFilters = null,
                    // This chargement's view (docs/product_grid_plan.md, G-D4)
                    isGrid        = session.productGrid,
                    onGridChange  = { keepPlace(it, productListState, productGridState); session.productGrid = it }
                )

                if (!session.productGrid) {
                ScrollToTopBox(productListState, Modifier.weight(1f), ScrollTopClearance.Edge) {
                LazyColumn(
                    state               = productListState,
                    modifier            = Modifier.fillMaxSize(),
                    contentPadding      = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
                ) {
                    items(count = pagedProducts.itemCount, key = pagedProducts.itemKey { "product_${it.id}" }) { index ->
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
                                if (isInCart) {
                                    Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
                                } else {
                                    EntityImage(
                                        ref                = product.image_uri,
                                        contentDescription = null,
                                        modifier           = Modifier.fillMaxSize().clip(DsShapes.medium)
                                    ) {
                                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }

                            Spacer(Modifier.width(DsSpacing.sm))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    product.name,
                                    fontSize   = DsTextSize.body,
                                    fontWeight = FontWeight.SemiBold,
                                    color      = DsColors.TextPrimary,
                                    maxLines   = 1
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                                    Text(stringResource(R.string.ventes_stock_depot, formatQty(product.stock - product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                                    Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                                }
                            }

                            Spacer(Modifier.width(DsSpacing.sm))

                            ChargementPickButton(
                                inCart   = isInCart,
                                onAdd    = { addToCart(product) },
                                onRemove = { removeFromCart(product) }
                            )
                        }
                    }
                }
                }
                } else {
                    ScrollToTopBox(productGridState, Modifier.weight(1f), ScrollTopClearance.Edge) {
                        ProductPickerGrid(
                            products       = pagedProducts,
                            state          = productGridState,
                            modifier       = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
                            key            = { "product_${it.id}" }
                        ) { product ->
                            ChargementGridCard(
                                product  = product,
                                inCart   = cartItems.any { it.product.id == product.id },
                                onAdd    = { addToCart(product) },
                                onRemove = { removeFromCart(product) }
                            )
                        }
                    }
                }

                // ── Bottom bar: cart summary pill ──
                Row(
                    modifier              = Modifier.fillMaxWidth().padding(DsSpacing.md),
                    horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(DsShapes.medium)
                            .background(if (cartItems.isNotEmpty()) DsColors.PrimaryDark else DsColors.Surface)
                            .border(1.dp, if (cartItems.isNotEmpty()) Color.Transparent else DsColors.Border, DsShapes.medium)
                            .clickable(enabled = cartItems.isNotEmpty()) { navController.navigate(Screen.ChargementFormCart.route) }
                            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
                    ) {
                        Icon(
                            Icons.Default.ShoppingCart,
                            contentDescription = null,
                            tint = if (cartItems.isNotEmpty()) Color.White else DsColors.TextTertiary
                        )
                        Text(
                            stringResource(if (cartItems.isEmpty()) R.string.common_cart_empty else R.string.common_my_selection),
                            color      = if (cartItems.isNotEmpty()) Color.White else DsColors.TextTertiary,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (cartItems.isNotEmpty()) {
                            Spacer(Modifier.weight(1f))
                            Text("${cartItems.size}", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        composable(Screen.ChargementFormCart.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ChargementFormGraph.route) }
            val viewModel: ChargementViewModel = hiltViewModel(parentEntry)
            val session: ChargementFormSessionViewModel = hiltViewModel(parentEntry)
            LaunchedEffect(Unit) { session.beginOrResumeSession(draftId) }
            val cartItems by session.formCartItems.collectAsStateWithLifecycle()
            val note by session.formNote.collectAsStateWithLifecycle()
            var isSaving by remember { mutableStateOf(false) }

            // Exactly the condition save() uses to decide whether to write anything: a line counts
            // only when its target differs from what the truck currently holds. Derived from
            // cartItems rather than tracked separately, so the button cannot drift out of step with
            // what the save would actually do.
            val hasChanges = cartItems.any { it.targetCamion != it.product.camion_stock }
            val stockPolicy by session.stockPolicy.collectAsStateWithLifecycle()
            // Strict stock: a line whose target the dépôt can no longer cover (the stock moved
            // after it was set). Its card says what to bring it back to; the save waits for that.
            val overStock = cartItems.any { ci ->
                stockPolicy.camionTargetCap(ci.product)?.let { ci.targetCamion > it + 1e-6 } ?: false
            }
            var saveError by remember { mutableStateOf("") }

            // A form open when the license stops recording: « Confirmer » explains instead (docs/license_l5_enforcement.md §2)
            val license = LocalLicense.current
            fun save() {
                isSaving = true
                saveError = ""
                val items = cartItems.mapNotNull { ci ->
                    val delta = ci.targetCamion - ci.product.camion_stock
                    if (delta == 0.0) return@mapNotNull null
                    val direction = if (delta > 0) "vers_camion" else "vers_depot"
                    mapOf(
                        "product_id" to ci.product.id,
                        "quantity"   to kotlin.math.abs(delta),
                        "direction"  to direction
                    )
                }
                if (items.isEmpty()) {
                    isSaving = false
                    return
                }
                // Unloading stays allowed whatever the license (D4); loading the truck does not
                if (items.any { it["direction"] == "vers_camion" } && license.refuses()) {
                    isSaving = false
                    return
                }
                // No draft write may land after the save deletes the draft (DATA-01); draftId is read once it has been written
                session.beforeCommit {
                    viewModel.createChargement(
                        // Deleted as the final statement inside the movement's own transaction, so the
                        // draft outlives any failure.
                        draftId   = session.draftId,
                        note      = note.trim().ifEmpty { null },
                        items     = items,
                        onSuccess = { session.onCommitted(); onSaved() },
                        // Shown: a refused save used to leave only a button that stopped spinning.
                        onError   = { session.onCommitFailed(); isSaving = false; saveError = it }
                    )
                }
            }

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
                com.distrigo.app.ui.designsystem.DsUnloadOnlyNote()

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
                            ChargementCartRow(
                                item              = item,
                                initiallyExpanded = preSelectedProductId == item.product.id,
                                camionCap         = license.camionCap(stockPolicy.camionTargetCap(item.product), item.product.camion_stock),
                                onQuantityChange  = { newTarget ->
                                    session.setFormCartItems(cartItems.map {
                                        if (it.product.id == item.product.id) it.copy(targetCamion = newTarget.coerceAtLeast(0.0)) else it
                                    })
                                },
                                onRemove = {
                                    session.setFormCartItems(cartItems.filter { it.product.id != item.product.id })
                                }
                            )
                        }

                        item {
                            OutlinedTextField(
                                value         = note,
                                onValueChange = { session.setFormNote(it) },
                                placeholder   = { Text(stringResource(R.string.common_label_note_optional), fontSize = DsTextSize.body) },
                                modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                                shape         = DsShapes.medium,
                                minLines      = 2,
                                colors = dsTextFieldColors(
                                    unfocusedBorderColor = DsColors.Border,
                                    focusedBorderColor   = DsColors.Primary
                                )
                            )
                        }
                    }

                    // A cart full of untouched lines has a zero delta on every one of them,
                    // and save() already returns without writing in that case — so the button was
                    // live and did nothing, which looks like a failure rather than a no-op. The
                    // same rule the single-product card uses: the control is dead when there is
                    // nothing for it to do, and says so.
                    if (saveError.isNotEmpty()) {
                        Text(
                            saveError,
                            fontSize = DsTextSize.bodySmall,
                            color    = DsColors.Danger,
                            modifier = Modifier.padding(horizontal = DsSpacing.lg)
                        )
                    }
                    Button(
                        onClick  = { save() },
                        enabled  = hasChanges && !isSaving && !overStock,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                            .height(52.dp),
                        shape    = DsShapes.medium,
                        colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                        } else {
                            Text(
                                stringResource(R.string.chargements_save_movement),
                                fontSize   = DsTextSize.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color      = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
