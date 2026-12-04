package com.distrigo.app.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.diagnostics.rememberTrackedNavController
import kotlinx.coroutines.flow.flowOf

import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.distrigo.app.ui.products.*
import androidx.navigation.compose.currentBackStackEntryAsState
import com.distrigo.app.ui.mouvements.MouvementsScreen
import androidx.navigation.compose.navigation
import com.distrigo.app.ui.mouvements.*
@Composable
fun ProduitsNavHost(
    onFullScreenChange   : (Boolean) -> Unit = {},
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},
    /** Opens the section on that product's page instead of the list — a drill-down: Back then leaves. */
    openProductId        : Int? = null,
    onBack               : (() -> Unit)? = null,
) {
    val navController = rememberTrackedNavController()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val exit = { onBack?.invoke(); Unit }
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route

    // Two things can want the bottom nav out of the way: being on any route other than the list,
    // and the list itself opening the photo viewer over the top of it. Combining them here keeps
    // one source of truth — two separate callers would race, and whichever fired last would win.
    var photoViewerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(currentRoute, photoViewerOpen) {
        onFullScreenChange(currentRoute != Screen.ProduitsHome.route || photoViewerOpen)
    }
    NavHost(
        navController      = navController,
        startDestination   = if (openProductId != null) Screen.ProduitsDetail.route else Screen.ProduitsHome.route,
        route              = Screen.ProduitsGraph.route,
        enterTransition    = navEnterTransition,
        exitTransition     = navExitTransition,
        popEnterTransition = navPopEnterTransition,
        popExitTransition  = navPopExitTransition
    ) {
        // Bulk onboarding from a workbook — products and clients. Here, beside the lists it fills, rather
        // than beside Backup and Restore, where it was taken for a way to restore data.
        composable(Screen.ProduitsImport.route) {
            com.distrigo.app.ui.settings.data.importer.ImportScreen(
                sheet  = com.distrigo.app.data.importer.ImportSheet.PRODUITS,
                onBack = { navController.popBackStack() },
            )
        }

        composable(Screen.ProduitsHome.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
            val viewModel: ProductViewModel = hiltViewModel(parentEntry)
            ProductsScreen(
                onImport             = license.guarded { navController.navigate(Screen.ProduitsImport.route) },
                viewModel      = viewModel,
                onOpenMenu           = onOpenMenu,
                onNotificationsClick = onNotificationsClick,
                onProfileClick       = onProfileClick,
                onFullScreenChange   = { photoViewerOpen = it },

                onAddProduct   = license.guarded { navController.navigate(Screen.ProduitsForm.createRoute()) },
                onEditProduct  = { productId -> license.runOrExplain { navController.navigate(Screen.ProduitsForm.createRoute(productId)) } },
                onProductClick = { productId -> navController.navigate(Screen.ProduitsDetail.createRoute(productId)) }
            )
        }

        composable(
            route     = Screen.ProduitsForm.route,
            arguments = listOf(navArgument("productId") { type = NavType.IntType; defaultValue = -1 })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
            val viewModel: ProductViewModel = hiltViewModel(parentEntry)
            val productId = entry.arguments!!.getInt("productId").takeIf { it != -1 }
            // A new product has nothing to wait for; an edit waits for its product rather than opening
            // as an empty new-product form for the moment it takes to read it.
            val lookup by remember(productId) {
                productId?.let { viewModel.observeProduct(it) } ?: flowOf(ProductLookup.Gone)
            }.collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)

            when {
                productId == null -> ProductFormScreen(
                    product   = null,
                    viewModel = viewModel,
                    onBack    = { navController.popBackStack() },
                    onSaved   = { navController.popBackStack() }
                )
                lookup is ProductLookup.Found -> ProductFormScreen(
                    product   = (lookup as ProductLookup.Found).product,
                    viewModel = viewModel,
                    onBack    = { navController.popBackStack() },
                    onSaved   = { navController.popBackStack() }
                )
                lookup == ProductLookup.Gone -> LeaveWhenGone(navController, entry)
            }
        }

        composable(
            route     = Screen.ProduitsDetail.route,
            // Started on, it has no route to read its id from: the drill-down's id is the default.
            arguments = listOf(navArgument("productId") { type = NavType.IntType; openProductId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
            val viewModel: ProductViewModel = hiltViewModel(parentEntry)
            val productId = entry.arguments!!.getInt("productId")
            // Observed on its own: the Produits list holds only the page on screen.
            val lookup by remember(productId) { viewModel.observeProduct(productId) }
                .collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)
            val product = (lookup as? ProductLookup.Found)?.product

            if (product != null) {
                ProductDetailScreen(
                    product         = product,
                    viewModel       = viewModel,
                    onBack          = { navController.popOr(exit) },
                    // Deletes, and does not pop. The screen owns the confirmation, and the branch
                    // below already pops once the product is gone from the catalogue.
                    //
                    // Doing both raced, and the race is what left the Produits tab blank: the row
                    // vanished, `product` went null, the branch below popped the detail — and the
                    // pop that used to sit here took a second destination off the stack with it.
                    // A second dialog lived here too, asking what the screen had just asked.
                    onDelete        = license.guarded { viewModel.deleteProduct(productId) },
                    onEdit          = license.guarded { navController.navigate(Screen.ProduitsForm.createRoute(productId)) },
                    onViewMovements = { navController.navigate(Screen.ProduitsMovementsGraph.createRoute(productId)) },
                    // The detail lives inside the movements graph, which has to be entered first:
                    // Back from it then passes through the full list on its way to the product.
                    onOpenMovement  = { movementId ->
                        navController.navigate(Screen.ProduitsMovementsGraph.createRoute(productId))
                        navController.navigate(Screen.ProduitsMovementDetail.createRoute(movementId))
                    },
                    onPriceHistory  = { navController.navigate(Screen.ProduitsPriceHistory.createRoute(productId)) }
                )
            } else if (lookup == ProductLookup.Gone) {
                // Opened from a report (DrillTarget.Produit), the detail has nothing under it: deleting the product
                // there left a blank page until Back, as no exit was given (2026-12-04)
                LeaveWhenGone(navController, entry, exit = exit)
            }
        }

        composable(
            route     = Screen.ProduitsPriceHistory.route,
            arguments = listOf(navArgument("productId") { type = NavType.IntType })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
            val viewModel: ProductViewModel = hiltViewModel(parentEntry)
            val productId = entry.arguments!!.getInt("productId")
            val lookup by remember(productId) { viewModel.observeProduct(productId) }
                .collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)
            val product = (lookup as? ProductLookup.Found)?.product

            // Loaded here as well as on the detail screen: the back stack can be restored straight
            // onto this destination after process death, with the detail never composed.
            LaunchedEffect(productId) { viewModel.loadPriceMovements(productId) }
            val movements by viewModel.priceMovements.collectAsStateWithLifecycle()
            val isLoading by viewModel.priceHistoryLoading.collectAsStateWithLifecycle()
            val error by viewModel.priceHistoryError.collectAsStateWithLifecycle()

            if (product != null) {
                PriceHistoryScreen(
                    productName = product.name,
                    movements   = movements,
                    isLoading   = isLoading,
                    error       = error,
                    filters     = viewModel.priceFilters,
                    onFilters   = { viewModel.priceFilters = it },
                    onRetry     = { viewModel.loadPriceMovements(productId) },
                    onBack      = { navController.popBackStack() },
                    onSeeAll    = { navController.navigate(Screen.ProduitsPriceMovements.createRoute(productId)) }
                )
            } else if (lookup == ProductLookup.Gone) {
                LeaveWhenGone(navController, entry)
            }
        }

        // Historique des prix › Voir tout: the same movements, period and side, every one of them.
        composable(
            route     = Screen.ProduitsPriceMovements.route,
            arguments = listOf(navArgument("productId") { type = NavType.IntType })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
            val viewModel: ProductViewModel = hiltViewModel(parentEntry)
            val productId = entry.arguments!!.getInt("productId")
            val lookup by remember(productId) { viewModel.observeProduct(productId) }
                .collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)
            val product = (lookup as? ProductLookup.Found)?.product
            val movements by viewModel.priceMovements.collectAsStateWithLifecycle()

            if (product != null) {
                PriceMovementsScreen(
                    productName = product.name,
                    movements   = movements,
                    filters     = viewModel.priceFilters,
                    onBack      = { navController.popBackStack() }
                )
            } else if (lookup == ProductLookup.Gone) {
                LeaveWhenGone(navController, entry)
            }
        }

        navigation(
            startDestination = Screen.ProduitsMovementsList.route,
            route            = Screen.ProduitsMovementsGraph.route,
            arguments        = listOf(navArgument("productId") { type = NavType.IntType })
        ) {
            composable(Screen.ProduitsMovementsList.route) { entry ->
                val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsMovementsGraph.route) }
                val movementsViewModel: StockMovementViewModel = hiltViewModel(parentEntry)
                val movementsProductId = parentEntry.arguments!!.getInt("productId")
                val parentProductsEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
                val productsViewModel: ProductViewModel = hiltViewModel(parentProductsEntry)
                val lookup by remember(movementsProductId) { productsViewModel.observeProduct(movementsProductId) }
                    .collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)
                val product = (lookup as? ProductLookup.Found)?.product

                if (product != null) {
                    MouvementsScreen(
                        product         = product,
                        viewModel       = movementsViewModel,
                        onBack          = { navController.popBackStack() },
                        onMovementClick = { movement -> navController.navigate(Screen.ProduitsMovementDetail.createRoute(movement.id)) }
                    )
                } else if (lookup == ProductLookup.Gone) {
                    LeaveWhenGone(navController, entry)
                }
            }

            composable(
                route     = Screen.ProduitsMovementDetail.route,
                arguments = listOf(navArgument("movementId") { type = NavType.IntType })
            ) { entry ->
                val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsMovementsGraph.route) }
                val movementsViewModel: StockMovementViewModel = hiltViewModel(parentEntry)
                val movementId = entry.arguments!!.getInt("movementId")
                // Its movement gone — its perte, sale, bon… deleted from the record « Voir … » opened — it leaves rather
                // than spin on a movement that will never load
                val goneId by movementsViewModel.goneMovementId.collectAsStateWithLifecycle()
                if (goneId == movementId) LeaveWhenGone(navController, entry)
                // The product's unit, so the quantity reads « 3 cartons » rather than a fixed « Pièces »
                val productId = parentEntry.arguments!!.getInt("productId")
                val parentProductsEntry = remember(entry) { navController.getBackStackEntry(Screen.ProduitsGraph.route) }
                val productsViewModel: ProductViewModel = hiltViewModel(parentProductsEntry)
                val lookup by remember(productId) { productsViewModel.observeProduct(productId) }
                    .collectAsStateWithLifecycle(initialValue = ProductLookup.Loading)
                MovementDetailView(
                    movementId = movementId,
                    viewModel  = movementsViewModel,
                    onBack     = { navController.popBackStack() },
                    unit       = (lookup as? ProductLookup.Found)?.product?.unit_type
                )
            }
        }
    }


}