package com.distrigo.app.ui.navigation

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.diagnostics.rememberTrackedNavController
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.distrigo.app.ui.clients.ClientViewModel
import com.distrigo.app.ui.products.ProductViewModel
import com.distrigo.app.ui.tournees.*
import com.distrigo.app.ui.ventes.VenteDetailScreen
import com.distrigo.app.ui.ventes.VenteViewModel

@Composable
fun TourneesNavHost(
    onFullScreenChange: (Boolean) -> Unit = {},
    /**
     * « Aller au chargement », on a tournée whose truck is empty. No default: each copy of the section must say where
     * it goes. The Dashboard's drill-down copy had none, so the button did nothing there (2026-12-04).
     */
    onNavigateToChargement: () -> Unit,
    onBack            : (() -> Unit)? = null,
    /** Opens the section on that tournée — a drill-down from the Dashboard's « Tournée du jour ». */
    openTourneeId     : Int? = null,
    /** The tab root's controls, when this is the « Tournées » tab. */
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},
) {
    val navController = rememberTrackedNavController()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    LaunchedEffect(currentRoute) {
        onFullScreenChange(currentRoute != null && currentRoute != Screen.TourneesHome.route)
    }

    NavHost(
        navController      = navController,
        startDestination   = if (openTourneeId != null) Screen.TourneesDetail.route else Screen.TourneesHome.route,
        route              = Screen.TourneesGraph.route,
        enterTransition    = navEnterTransition,
        exitTransition     = navExitTransition,
        popEnterTransition = navPopEnterTransition,
        popExitTransition  = navPopExitTransition
    ) {
        composable(Screen.TourneesHome.route) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            TourneesScreen(
                viewModel      = viewModel,
                onBack         = onBack,
                onOpenMenu           = onOpenMenu,
                onNotificationsClick = onNotificationsClick,
                onProfileClick       = onProfileClick,
                onAddTournee   = license.guarded { navController.navigate(Screen.TourneeForm.createRoute()) },
                onTourneeClick = { tourneeId -> navController.navigate(Screen.TourneesDetail.createRoute(tourneeId)) },
            )
        }

        composable(
            route     = Screen.TourneesDetail.route,
            // Started on, it has no route to read its id from: the drill-down's id is the default.
            arguments = listOf(navArgument("tourneeId") { type = NavType.IntType; openTourneeId?.let { defaultValue = it } })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            val tourneeId = entry.arguments!!.getInt("tourneeId")

            TourneeDetailScreen(
                tourneeId             = tourneeId,
                viewModel              = viewModel,
                onBack                 = { navController.popOr { onBack?.invoke() } },
                onEditTournee          = { tournee -> license.runOrExplain { navController.navigate(Screen.TourneeForm.createRoute(tournee.id)) } },
                onAddClients           = license.guarded { navController.navigate(Screen.TourneesAddClients.createRoute(tourneeId)) },
                onCreateVente          = { clientId, clientName ->
                    license.runOrExplain {
                        if (clientId != null) {
                            navController.navigate(Screen.TourneeVenteFormGraphDirect.createRoute(tourneeId, clientId, clientName))
                        } else {
                            navController.navigate(Screen.TourneeVenteFormGraph.createRoute(tourneeId))
                        }
                    }
                },
                onOpenVente            = { vente -> navController.navigate(Screen.TourneesVenteDetail.createRoute(tourneeId, vente.id)) },
                onOpenBrouillons       = { navController.navigate(Screen.TourneeVenteBrouillons.createRoute(tourneeId)) },
                onNavigateToChargement = onNavigateToChargement,
                onOpenMap              = { navController.navigate(Screen.TourneeMap.createRoute(tourneeId)) { launchSingleTop = true } }
            )
        }

        composable(
            route     = Screen.TourneeMap.route,
            arguments = listOf(navArgument("tourneeId") { type = NavType.IntType })
        ) {
            com.distrigo.app.ui.tournees.TourneeMapScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route     = Screen.TourneeForm.route,
            arguments = listOf(navArgument("tourneeId") { type = NavType.IntType; defaultValue = -1 })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            val tourneeIdArg = entry.arguments?.getInt("tourneeId")?.takeIf { it != -1 }
            val selectedTournee by viewModel.selectedTournee.collectAsStateWithLifecycle()
            val editingTournee = tourneeIdArg?.let { id -> selectedTournee?.takeIf { it.id == id } }

            TourneeFormScreen(
                tournee   = editingTournee,
                viewModel = viewModel,
                onBack    = { navController.popBackStack() },
                onSaved   = { navController.popBackStack(); viewModel.loadTournees() }
            )
        }

        composable(
            route     = Screen.TourneesAddClients.route,
            arguments = listOf(navArgument("tourneeId") { type = NavType.IntType })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            val tourneeId = entry.arguments!!.getInt("tourneeId")
            val selectedTournee by viewModel.selectedTournee.collectAsStateWithLifecycle()
            val tourneeClients by viewModel.tourneeClients.collectAsStateWithLifecycle()
            val current = selectedTournee

            if (current == null || current.id != tourneeId) {
                LaunchedEffect(tourneeId) { navController.popBackStack() }
            } else {
                AddClientsToTourneeScreen(
                    tourneeId         = tourneeId,
                    tourneeNom        = current.nom,
                    existingClientIds = tourneeClients.map { it.client.id }.toSet(),
                    onBack            = { navController.popBackStack() },
                    onSaved           = { navController.popBackStack() },
                    tourneeViewModel  = viewModel
                )
            }
        }

        composable(
            route     = Screen.TourneeVenteBrouillons.route,
            arguments = listOf(navArgument("tourneeId") { type = NavType.IntType })
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            val tourneeId = entry.arguments!!.getInt("tourneeId")
            val tournee by viewModel.selectedTournee.collectAsStateWithLifecycle()

            TourneeVenteBrouillonsScreen(
                tourneeId   = tourneeId,
                tourneeName = tournee?.takeIf { it.id == tourneeId }?.nom ?: "",
                viewModel   = viewModel,
                onBack      = { navController.popBackStack() },
                // Straight through, with no gate: a van-sale draft edits no committed record, so
                // there is nothing to check it against before opening it.
                onResume    = { draft ->
                    navController.navigate(
                        Screen.TourneeVenteFormGraph.createRoute(
                            tourneeId = tourneeId,
                            clientId  = draft.clientId,
                            draftId   = draft.id
                        )
                    )
                }
            )
        }

        // Client unknown at entry (defensive — current callers always pass one, see onCreateVente
        // above) → starts at the client-picker step.
        tourneeVenteFormGraph(
            navController    = navController,
            graphRoute       = Screen.TourneeVenteFormGraph.route,
            routePrefix      = "tournee_vente_form",
            viewModel        = { hiltViewModel(remember(navController) { navController.getBackStackEntry(Screen.TourneesGraph.route) }) },
            venteViewModel   = { hiltViewModel() },
            productViewModel = { hiltViewModel() },
            clientViewModel  = { hiltViewModel() },
            onBack  = { navController.popBackStack(Screen.TourneeVenteFormGraph.route, inclusive = true) },
            onSaved = { navController.popBackStack(Screen.TourneeVenteFormGraph.route, inclusive = true) }
        )

        // Client already known (Tournée → City → Client → "Créer une vente") → skip straight to
        // Products, no client step at all.
        tourneeVenteFormGraph(
            navController    = navController,
            graphRoute       = Screen.TourneeVenteFormGraphDirect.route,
            routePrefix      = "tournee_vente_form_direct",
            skipClientStep   = true,
            viewModel        = { hiltViewModel(remember(navController) { navController.getBackStackEntry(Screen.TourneesGraph.route) }) },
            venteViewModel   = { hiltViewModel() },
            productViewModel = { hiltViewModel() },
            clientViewModel  = { hiltViewModel() },
            onBack  = { navController.popBackStack(Screen.TourneeVenteFormGraphDirect.route, inclusive = true) },
            onSaved = { navController.popBackStack(Screen.TourneeVenteFormGraphDirect.route, inclusive = true) }
        )

        composable(
            route     = Screen.TourneesVenteDetail.route,
            arguments = listOf(
                navArgument("tourneeId") { type = NavType.IntType },
                navArgument("venteId")   { type = NavType.IntType }
            )
        ) { entry ->
            val parentEntry = remember(entry) { navController.getBackStackEntry(Screen.TourneesGraph.route) }
            val viewModel: TourneeViewModel = hiltViewModel(parentEntry)
            val venteViewModel: VenteViewModel = hiltViewModel()
            val tourneeId = entry.arguments!!.getInt("tourneeId")
            val venteId = entry.arguments!!.getInt("venteId")
            val selectedTournee by viewModel.selectedTournee.collectAsStateWithLifecycle()
            val vente = selectedTournee?.takeIf { it.id == tourneeId }?.ventes?.find { it.id == venteId }

            LaunchedEffect(venteId) { venteViewModel.loadVenteDetail(venteId) }

            if (vente != null) {
                VenteDetailScreen(
                    vente       = vente,
                    viewModel   = venteViewModel,
                    onBack      = { navController.popBackStack() },
                    onDelivered = {
                        navController.popBackStack()
                        viewModel.loadTourneeDetail(tourneeId)
                        viewModel.refreshAfterVenteChange(tourneeId)
                    },
                    onDeleted = {
                        navController.popBackStack()
                        viewModel.loadTourneeDetail(tourneeId)
                        viewModel.refreshAfterVenteChange(tourneeId)
                    }
                )
            } else {
                LaunchedEffect(Unit) { navController.popBackStack() }
            }
        }
    }
}
