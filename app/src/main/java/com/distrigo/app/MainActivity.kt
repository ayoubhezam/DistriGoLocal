package com.distrigo.app

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.diagnostics.rememberTrackedNavController
import kotlinx.coroutines.withContext
import com.distrigo.app.ui.common.RestoringScreen
import com.distrigo.app.data.backup.RestoreStartup
import android.graphics.Rect
import android.app.Activity
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.distrigo.app.ui.navigation.switchToTab
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.distrigo.app.ui.navigation.DRILL_ID
import com.distrigo.app.ui.navigation.DrillDown
import com.distrigo.app.ui.navigation.DrillTarget
import com.distrigo.app.ui.navigation.RootDrillDown
import com.distrigo.app.ui.navigation.LocalDrillDown
import androidx.core.view.WindowCompat
import com.distrigo.app.R
import com.distrigo.app.ui.clients.ClientsScreen
import com.distrigo.app.ui.dashboard.DashboardScreen
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsElevation
import com.distrigo.app.ui.designsystem.DsGradients
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.more.MoreScreen
import com.distrigo.app.ui.navigation.Screen
import com.distrigo.app.ui.navigation.navEnterTransition
import com.distrigo.app.ui.navigation.navExitTransition
import com.distrigo.app.ui.navigation.navPopEnterTransition
import com.distrigo.app.ui.navigation.navPopExitTransition
import com.distrigo.app.ui.products.ProductsScreen
import com.distrigo.app.ui.purchases.PurchasesScreen
import com.distrigo.app.ui.suppliers.SuppliersScreen
import com.distrigo.app.ui.theme.DistriGoTheme
import com.distrigo.app.core.format.MoneyFormat
import com.distrigo.app.data.repository.BusinessSettingsRepository
import com.distrigo.app.ui.format.ProvideMoneyFormat
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import com.distrigo.app.ui.tournees.StockCamionScreen
import kotlin.math.abs
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.license.holdsLicense
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Lazy, and built on IO below: injection runs inside super.onCreate, on the main thread, and building the
    // database waits for the restore check — which also kept the "restoring" screen from ever showing, as
    // injection blocked before the code that decides to show it.
    @javax.inject.Inject
    lateinit var database: dagger.Lazy<com.distrigo.app.data.local.database.AppDatabase>

    // Lazy for the same reason, and opened on IO: the repository needs that database.
    @javax.inject.Inject
    lateinit var businessSettings: dagger.Lazy<BusinessSettingsRepository>

    // Lazy and read on IO, like the database: the account's initials for every avatar (LocalAccountInitials).
    @javax.inject.Inject
    lateinit var authRepository: dagger.Lazy<com.distrigo.app.data.auth.AuthRepository>

    // Lazy and read on IO too: the account's profile picture for every avatar (LocalAccountPhoto).
    @javax.inject.Inject
    lateinit var accountPhotos: dagger.Lazy<com.distrigo.app.data.auth.AccountPhotoStore>

    // Lazy and read on IO too: whether this phone holds a license, for the fresh-install onboarding.
    @javax.inject.Inject
    lateinit var licenseManager: dagger.Lazy<com.distrigo.app.data.license.LicenseManager>

    // Lazy and built on IO: the license while the app is in front (docs/license_l4_checkin.md §5.4).
    @javax.inject.Inject
    lateinit var licenseInFront: dagger.Lazy<com.distrigo.app.data.license.LicenseInFront>

    // Lazy and used on IO: « Réessayer » on the license's banner and sheet asks for a check-in now.
    @javax.inject.Inject
    lateinit var licenseCheckInScheduler: dagger.Lazy<com.distrigo.app.data.license.LicenseCheckInScheduler>

    /** The business's money format, read off the main thread. */
    private val moneyFormats: Flow<MoneyFormat> by lazy {
        flow { emitAll(businessSettings.get().observeMoneyFormat()) }.flowOn(Dispatchers.IO)
    }

    /**
     * The app's language (AppLanguage: before Android 13 the one chosen here, from 13 the system's per-app language)
     * with digits 0–9 whatever it is (WesternDigits): the default locale for what formats with it (the date picker's
     * days, String.format), and this activity's own locales for its resources, its direction and what reads them (the
     * date picker's header). fontScale 0 leaves the phone's text size alone, which an override configuration would
     * otherwise reset on older Android versions.
     */
    /** The app language this activity was built in (AppLanguage), to tell a language change from any other. */
    private var builtIn: com.distrigo.app.core.locale.AppLanguage? = null

    /**
     * The manifest keeps a language change from rebuilding this activity by itself (configChanges="locale|
     * layoutDirection"): Android then removes the window before the new one has drawn, a black flash the length of
     * the first frame, because an app-only change gets no screen snapshot to cover it. Rebuilt here instead.
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (com.distrigo.app.core.locale.AppLanguage.current(this) != builtIn) recreate()
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        builtIn = com.distrigo.app.core.locale.AppLanguage.current(newBase)
        val locales = com.distrigo.app.core.locale.AppLanguage.localesFor(newBase, newBase.resources.configuration)
        java.util.Locale.setDefault(com.distrigo.app.core.format.WesternDigits.latin(locales[0]))
        applyOverrideConfiguration(android.content.res.Configuration().apply {
            fontScale = 0f
            setLocales(android.os.LocaleList(*Array(locales.size()) { com.distrigo.app.core.format.WesternDigits.latin(locales[it]) }))
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Declared, not inherited. From API 35 the system enforces edge-to-edge whatever the
        // manifest says — `windowSoftInputMode="adjustResize"` included, which is why the window is
        // never resized for the keyboard and the app must consume the IME inset itself (see the
        // root's imePadding below). Saying so here makes API 34 and below behave the same way,
        // rather than resizing there and not here — which would make that one padding double up.
        // The system-bar icon appearance is set by DistriGoTheme, which runs after this.
        enableEdgeToEdge()
        com.distrigo.app.data.geo.GeoRepository.init(this)
        if (RestoreStartup.inProgress) {
            // A restore is being installed on its own thread: wait for it with a screen rather than a frozen frame.
            setContent { DistriGoTheme { RestoringScreen() } }
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { RestoreStartup.await() }
                showApp(holdFirstFrame = false)
            }
        } else {
            // A cold start only: a recreated activity (language, rotation) already knows where it is.
            showApp(holdFirstFrame = savedInstanceState == null)
        }
    }

    /** Whether the launch knows its first screen (EntryPolicy): until then the first frame is held. Main thread. */
    private var entryDecided = false

    /**
     * Keeps the launch screen — the system splash from Android 12, the window's white before — until EntryPolicy has
     * said whether the onboarding opens. Drawn at once, the Dashboard showed for a moment on a fresh install before
     * the onboarding covered it. Never more than [ENTRY_HOLD_MS], so a slow or failed answer cannot keep the app hidden.
     */
    private fun holdFirstFrameUntilEntryDecided() {
        val content = findViewById<android.view.View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!entryDecided) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        lifecycleScope.launch {
            kotlinx.coroutines.delay(ENTRY_HOLD_MS)
            entryDecided = true
        }
    }

    /** Builds the app's UI, and starts what runs beside it. Only once the database may be opened. */
    private fun showApp(holdFirstFrame: Boolean) {
        if (holdFirstFrame) holdFirstFrameUntilEntryDecided() else entryDecided = true
        setContent {
            // Every amount on every screen follows the business's "Format des montants" (see
            // LocalMoneyFormatter). Saveable, so a rotation or a recreated activity keeps the format
            // it had instead of showing the default until the row is read again; only a cold start
            // waits for that read, which comes before any screen's own data.
            var moneyFormat by rememberSaveable { mutableStateOf(MoneyFormat.DEFAULT) }
            LaunchedEffect(Unit) { moneyFormats.collect { moneyFormat = it } }
            var accountInitials by rememberSaveable { mutableStateOf<String?>(null) }
            var accountByCode by rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) { authRepository.get() }.state.collect { account ->
                    val session = (account as? com.distrigo.app.data.auth.AccountState.SignedIn)?.session
                    accountInitials = session?.initials
                    accountByCode = session?.isAnonymous == true
                    // Whoever has had an account here knows DistriGo: no tour for them again (EntryPolicy)
                    if (session != null) withContext(Dispatchers.IO) { com.distrigo.app.ui.onboarding.OnboardingIntro.markSeen(this@MainActivity) }
                }
            }
            // The account's profile picture, as Compte sets it: read once per account signed in, then followed
            var accountPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
            LaunchedEffect(Unit) {
                val auth = withContext(Dispatchers.IO) { authRepository.get() }
                val photos = withContext(Dispatchers.IO) { accountPhotos.get() }
                auth.state
                    .map { (it as? com.distrigo.app.data.auth.AccountState.SignedIn)?.session?.userId }
                    .distinctUntilChanged()
                    .collectLatest { userId ->
                        if (userId == null) {
                            accountPhotoPath = null
                            return@collectLatest
                        }
                        withContext(Dispatchers.IO) { photos.load(userId) }
                        photos.saved.collect { saved -> accountPhotoPath = saved?.takeIf { it.userId == userId }?.file?.path }
                    }
            }
            // The onboarding (docs/activation_codes.md), where it opens; required on a fresh install, where
            // Back leaves the app rather than the onboarding.
            val onboardingViewModel: com.distrigo.app.ui.onboarding.OnboardingViewModel = hiltViewModel()
            var onboarding by rememberSaveable { mutableStateOf<com.distrigo.app.ui.onboarding.OnboardingStart?>(null) }
            var onboardingRequired by rememberSaveable { mutableStateOf(false) }
            // « Voir les abonnements » in the onboarding: once it has closed, « Abonnement » opens
            var subscriptionAsked by rememberSaveable { mutableStateOf(false) }
            val openOnboarding: (com.distrigo.app.ui.onboarding.OnboardingStart) -> Unit = { start ->
                onboardingViewModel.reset()
                onboarding = start
            }
            // A sign-in made in Compte's own form that needs a step only the onboarding shows — a company, the
            // seat moved here, a code — or that succeeded: the onboarding opens on it, as it is, without a reset
            val onboardingStatus by onboardingViewModel.status.collectAsStateWithLifecycle()
            LaunchedEffect(onboardingStatus.followUp) {
                if (onboardingStatus.followUp && onboarding == null) onboarding = com.distrigo.app.ui.onboarding.OnboardingStart.SIGN_IN
            }
            // Only a phone with no account, no license and nothing recorded opens on the onboarding: the welcome tour
            // the first time, Connexion after (EntryPolicy). A phone that has its data (an update, a restore, a
            // sign-out) opens on it, and Compte invites it to sign in.
            LaunchedEffect(Unit) {
                try {
                    val entry = withContext(Dispatchers.IO) {
                        com.distrigo.app.ui.onboarding.EntryPolicy.atLaunch(
                            account      = authRepository.get().state.first { it != com.distrigo.app.data.auth.AccountState.Loading },
                            holdsLicense = { licenseManager.get().evaluate().holdsLicense },
                            hasData      = { database.get().appMetaDao().hasBusinessData() },
                            introSeen    = { com.distrigo.app.ui.onboarding.OnboardingIntro.seen(this@MainActivity) },
                        )
                    }
                    if (entry is com.distrigo.app.ui.onboarding.Entry.Onboarding && onboarding == null) {
                        onboardingRequired = entry.required
                        openOnboarding(entry.start)
                    }
                } finally {
                    // The first frame drawn is then the onboarding or the app, never one and then the other
                    entryDecided = true
                }
            }
            DistriGoTheme { ProvideMoneyFormat(moneyFormat) { androidx.compose.runtime.CompositionLocalProvider(
                com.distrigo.app.ui.designsystem.LocalAccountInitials provides accountInitials,
                com.distrigo.app.ui.designsystem.LocalAccountByCode provides accountByCode,
                com.distrigo.app.ui.designsystem.LocalAccountPhoto provides remember(accountPhotoPath) { accountPhotoPath?.let { java.io.File(it) } }
            ) {
                // imePadding here is what lifts every form in the app: the root shrinks by the
                // keyboard's height, so each scroll container inside shrinks with it, and Compose's
                // own bring-into-view can finally scroll the focused field up. Padding a screen
                // without shrinking its scroller would move nothing.
                BoxWithConstraints(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                    var hideBottomBar by remember { mutableStateOf(false) }
                    val navController = rememberTrackedNavController()
                    LaunchedEffect(subscriptionAsked) {
                        if (subscriptionAsked) {
                            subscriptionAsked = false
                            navController.navigate(Screen.Abonnement.route) { launchSingleTop = true }
                        }
                    }
                    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
                    val isTabRoute = currentRoute in com.distrigo.app.ui.navigation.TAB_ROUTES

                    // The data belongs to another business than the account's (docs/license_l4_checkin.md §7): said once
                    // per start, and answered in Compte, which says it too. Not over the onboarding.
                    var licenseState by remember { mutableStateOf<com.distrigo.app.data.license.LicenseState>(com.distrigo.app.data.license.LicenseState.Unchecked) }
                    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { licenseManager.get() }.state.collect { licenseState = it } }

                    // The license on the screens (docs/license_l5_enforcement.md §2): the banner under the bars, and the
                    // « Consultation seule » sheet a blocked write opens, hosted once below.
                    val licenseUi = remember(navController) {
                        com.distrigo.app.ui.designsystem.LicenseUi(
                            act = { action -> actOnLicense(action, navController) },
                            onDismissed = { key ->
                                lifecycleScope.launch(Dispatchers.IO) {
                                    getSharedPreferences(LICENSE_UI_PREFS, MODE_PRIVATE).edit().putString(KEY_BANNER_DISMISSED, key).apply()
                                }
                            },
                        )
                    }
                    LaunchedEffect(licenseUi) {
                        licenseUi.dismissedKey = withContext(Dispatchers.IO) {
                            getSharedPreferences(LICENSE_UI_PREFS, MODE_PRIVATE).getString(KEY_BANNER_DISMISSED, null)
                        }
                    }
                    LaunchedEffect(licenseState) {
                        // Debug builds can draw another state's screens (LicensePreview); the write gate stays the license's
                        val preview = withContext(Dispatchers.IO) { com.distrigo.app.data.debug.LicensePreview.read(filesDir, licenseState) }
                        licenseUi.policy = com.distrigo.app.data.license.LicensePolicy.of(preview ?: licenseState)
                    }
                    LaunchedEffect(licenseUi) { com.distrigo.app.ui.designsystem.LicenseRefusals.events.collect { licenseUi.explain() } }
                    var otherBusinessTold by rememberSaveable { mutableStateOf(false) }
                    if (licenseState is com.distrigo.app.data.license.LicenseState.OtherBusiness && !otherBusinessTold &&
                        onboarding == null && currentRoute != Screen.Compte.route
                    ) {
                        com.distrigo.app.ui.designsystem.BrandDialog(
                            title   = stringResource(R.string.shell_other_business_title),
                            text    = stringResource(R.string.shell_other_business_body),
                            confirm = stringResource(R.string.shell_open_account) to {
                                otherBusinessTold = true
                                navController.navigate(Screen.Compte.route) { launchSingleTop = true }
                            },
                            dismiss = stringResource(R.string.shell_later) to { otherBusinessTold = true },
                        )
                    }

                    val density = LocalDensity.current
                    val maxDrawerWidthPx = remember(maxWidth, density) {
                        with(density) { maxWidth.toPx() } * PlusDrawerMaxWidthFraction
                    }
                    val flingVelocityPx = remember(density) {
                        with(density) { PlusDrawerFlingVelocity.toPx() }
                    }
                    val drawerOffset = remember { Animatable(0f) }
                    val scope = rememberCoroutineScope()

                    // Drag events are queued here and drained by a single coroutine below, so every
                    // snapTo/animateTo call on drawerOffset happens strictly in order. Firing a
                    // separate scope.launch { snapTo(drawerOffset.value + delta) } per pointer-move
                    // event (the previous approach) let multiple coroutines race to read-modify-write
                    // the same value concurrently, silently dropping most of the dragged distance.
                    val drawerDragEvents = remember { Channel<PlusDrawerDragEvent>(Channel.UNLIMITED) }
                    LaunchedEffect(drawerDragEvents) {
                        for (event in drawerDragEvents) {
                            when (event) {
                                is PlusDrawerDragEvent.Move -> {
                                    val target = (drawerOffset.value + event.deltaPx).coerceIn(0f, maxDrawerWidthPx)
                                    drawerOffset.snapTo(target)
                                }
                                is PlusDrawerDragEvent.End -> {
                                    val shouldOpen = when {
                                        event.velocityPxPerSec > flingVelocityPx  -> true
                                        event.velocityPxPerSec < -flingVelocityPx -> false
                                        else -> drawerOffset.value >= maxDrawerWidthPx * PlusDrawerOpenThresholdFraction
                                    }
                                    drawerOffset.animateTo(
                                        if (shouldOpen) maxDrawerWidthPx else 0f,
                                        tween(PlusDrawerAnimationDurationMs)
                                    )
                                }
                            }
                        }
                    }

                    // pointerInput below runs in a coroutine keyed on Unit (never restarted), so it
                    // must read route state through rememberUpdatedState rather than closing over
                    // isTabRoute directly, or it would keep seeing stale values.
                    val latestIsTabRoute = rememberUpdatedState(isTabRoute)
                    // Arabic: the drawer opens from the right edge, as the menu button sits there (start/end mirrored)
                    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                    val latestIsRtl = rememberUpdatedState(isRtl)

                    fun openDrawer() {
                        scope.launch { drawerOffset.animateTo(maxDrawerWidthPx, tween(PlusDrawerAnimationDurationMs)) }
                    }
                    fun closeDrawer() {
                        scope.launch { drawerOffset.animateTo(0f, tween(PlusDrawerAnimationDurationMs)) }
                    }

                    // ── Leaving the app: Back on the home tab asks first. Every other tab already
                    // returns to the home tab (navigateToTab pops to it), so this is the only Back that
                    // would otherwise close the app. An open Plus drawer closes on Back instead. ──
                    val drawerOpen = drawerOffset.value > 0f
                    var confirmExit by remember { mutableStateOf(false) }
                    androidx.activity.compose.BackHandler(enabled = drawerOpen) { closeDrawer() }
                    androidx.activity.compose.BackHandler(
                        enabled = !drawerOpen && currentRoute == Screen.TabDashboard.route
                    ) { confirmExit = true }
                    if (confirmExit) {
                        AlertDialog(
                            onDismissRequest = { confirmExit = false },
                            text = { Text(stringResource(R.string.shell_exit_question), fontSize = DsTextSize.bodyLarge, color = DsColors.TextPrimary) },
                            confirmButton = {
                                TextButton(onClick = { confirmExit = false; finish() }) {
                                    Text(stringResource(R.string.common_yes), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmExit = false }) {
                                    Text(stringResource(R.string.common_no), color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
                                }
                            },
                            containerColor = DsColors.Surface
                        )
                    }

                    // ── Bottom-tab switch: see switchToTab (TabSwitch.kt) ──
                    fun navigateToTab(route: String) = navController.switchToTab(route)

                    // Gesture detector is attached to this ancestor Box (not a separate
                    // full-screen sibling on top) so Scaffold's bottom bar and the drawer's
                    // own menu clicks still receive taps normally — this must be an ancestor
                    // of everything it should let taps pass through to, exactly like the
                    // previously-verified plusEdgeSwipeGestures pattern.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .plusDrawerDragGestures(
                                isEligibleToOpen = { latestIsTabRoute.value },
                                isRtl            = { latestIsRtl.value },
                                currentOffsetPx  = { drawerOffset.value },
                                onDrag           = { deltaPx -> drawerDragEvents.trySend(PlusDrawerDragEvent.Move(deltaPx)) },
                                onDragEnd        = { velocityPxPerSec -> drawerDragEvents.trySend(PlusDrawerDragEvent.End(velocityPxPerSec)) }
                            )
                    ) {
                    Scaffold(
                        modifier       = Modifier.navigationBarsPadding(),
                        // Nothing painted: the window's own background is this white already
                        // (themes.xml), and every screen paints its own on top. Painting it here too
                        // filled every pixel of every frame a second time. The text colour stays
                        // the one this white gave.
                        containerColor = Color.Transparent,
                        contentColor   = contentColorFor(DsColors.Surface)
                    ) { paddingValues ->
                    Box(modifier = Modifier.padding(paddingValues)) {
                    // Drill-down: any screen, in any section, opens a record through the root — the
                    // only NavHost that knows every section (see DrillDown).
                    val drill: DrillDown = remember(navController) { RootDrillDown(navController) }
                    CompositionLocalProvider(
                        LocalDrillDown provides drill,
                        com.distrigo.app.ui.designsystem.LocalLicense provides licenseUi
                    ) {
                        NavHost(
                            navController      = navController,
                            startDestination   = Screen.TabDashboard.route,
                            enterTransition    = navEnterTransition,
                            exitTransition     = navExitTransition,
                            popEnterTransition = navPopEnterTransition,
                            popExitTransition  = navPopExitTransition
                        ) {
                            // ── Bottom-tab destinations ──
                            // The menu opens the same Plus drawer the edge swipe does — until now that
                            // swipe was the only way in, with nothing on screen advertising it.
                            // Notifications and profile are visual only for now: the callbacks land
                            // here so the wiring is one edit away once those screens exist.
                            composable(Screen.TabDashboard.route) {
                                com.distrigo.app.ui.navigation.DashboardNavHost(
                                    onFullScreenChange   = { hideBottomBar = it },
                                    onOpenReport         = { report -> navController.navigate(Screen.PlusRapport.createRoute(report)) },
                                    onOpenMenu           = { openDrawer() },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            // Dépôt vente and Tournées open on their lists, with no hub before them
                            composable(Screen.TabDepotVente.route) {
                                com.distrigo.app.ui.navigation.VentesNavHost(
                                    onFullScreenChange   = { hideBottomBar = it },
                                    onOpenMenu           = { openDrawer() },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            composable(Screen.TabTournees.route) {
                                com.distrigo.app.ui.navigation.TourneesNavHost(
                                    onFullScreenChange     = { hideBottomBar = it },
                                    onNavigateToChargement = { navController.navigate(Screen.PlusStockCamion.route) },
                                    onOpenMenu           = { openDrawer() },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            composable(Screen.TabProduits.route) {
                                com.distrigo.app.ui.navigation.ProduitsNavHost(
                                    onFullScreenChange   = { hideBottomBar = it },
                                    onOpenMenu           = { openDrawer() },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            composable(Screen.TabAchats.route) {
                                com.distrigo.app.ui.navigation.AchatsNavHost(
                                    onFullScreenChange   = { hideBottomBar = it },
                                    onOpenMenu           = { openDrawer() },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            // ── Plus menu items: real destinations, reached from the drawer overlay below ──
                            composable(Screen.PlusClients.route) {
                                com.distrigo.app.ui.navigation.ClientsNavHost(
                                    onFullScreenChange  = { hideBottomBar = it },
                                    onBack              = { navController.popBackStack() }
                                )
                            }

                            composable(Screen.PlusFournisseurs.route) {
                                com.distrigo.app.ui.navigation.SuppliersNavHost(
                                    onFullScreenChange = { hideBottomBar = it },
                                    onNavigateToOrder  = { orderId -> drill(DrillTarget.Bon(orderId)) },
                                    onBack             = { navController.popBackStack() }
                                )
                            }

                            composable(Screen.PlusCharges.route) {
                                com.distrigo.app.ui.navigation.ChargesNavHost(
                                    onFullScreenChange = { hideBottomBar = it },
                                    onBack             = { navController.popBackStack() }
                                )
                            }

                            composable(Screen.PlusPertes.route) {
                                com.distrigo.app.ui.navigation.PertesNavHost(
                                    onFullScreenChange = { hideBottomBar = it },
                                    onBack             = { navController.popBackStack() }
                                )
                            }

                            composable(Screen.PlusPertesNew.route) {
                                com.distrigo.app.ui.navigation.PertesNavHost(
                                    openNew = true,
                                    onBack  = { navController.popBackStack() }
                                )
                            }

                            composable(Screen.PlusInventaire.route) {
                                com.distrigo.app.ui.navigation.InventoryNavHost(
                                    onBack              = { navController.popBackStack() },
                                    onFullScreenChange  = { hideBottomBar = it }
                                )
                            }

                            composable(Screen.PlusStockCamion.route) {
                                StockCamionScreen(
                                    onBack               = { navController.popBackStack() },
                                    onFullScreenChange   = { hideBottomBar = it },
                                    onNotificationsClick = { /* TODO: notifications */ },
                                    onProfileClick       = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            composable(Screen.PlusRapports.route) {
                                com.distrigo.app.ui.navigation.RapportsNavHost(
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable(
                                Screen.PlusRapport.route,
                                arguments = listOf(navArgument("report") { type = NavType.StringType })
                            ) { entry ->
                                com.distrigo.app.ui.navigation.RapportsNavHost(
                                    onBack = { navController.popBackStack() },
                                    open   = com.distrigo.app.ui.navigation.ReportEntry.valueOf(entry.arguments!!.getString("report")!!)
                                )
                            }

                            // The account and this phone's subscription, from the avatar (docs/license_architecture.md §7).
                            composable(Screen.Compte.route) {
                                com.distrigo.app.ui.navigation.AccountNavHost(
                                    onBack           = { navController.popBackStack() },
                                    onOpenOnboarding = openOnboarding
                                )
                            }

                            // « Abonnement » straight from the license's banner or sheet (§8.2); Compte opens it too
                            composable(Screen.Abonnement.route) {
                                com.distrigo.app.ui.navigation.AccountNavHost(
                                    onBack           = { navController.popBackStack() },
                                    onOpenOnboarding = openOnboarding,
                                    start            = Screen.AccountAbonnement.route
                                )
                            }

                            composable(Screen.PlusParametres.route) {
                                com.distrigo.app.ui.navigation.SettingsNavHost(
                                    onBack    = { navController.popBackStack() },
                                    onAccount = { navController.navigate(Screen.Compte.route) { launchSingleTop = true } }
                                )
                            }

                            // ── Drill-down: a record opened from anywhere, its section started on it. Back
                            // from it returns to the screen that opened it. Not tab routes, so the bottom
                            // bar stays hidden, and the hosted section is not asked about it. ──
                            val drillId = listOf(navArgument(DRILL_ID) { type = NavType.IntType })
                            composable(Screen.DrillClient.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.ClientsNavHost(
                                    openClientId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack       = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillSupplier.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.SuppliersNavHost(
                                    openSupplierId    = entry.arguments!!.getInt(DRILL_ID),
                                    onNavigateToOrder = { orderId -> drill(DrillTarget.Bon(orderId)) },
                                    onBack            = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillPerte.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.PertesNavHost(
                                    openPerteId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack      = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillInventaire.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.InventoryNavHost(
                                    openSessionId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack        = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillRetoursClient.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.ClientsNavHost(
                                    openRetoursOfClientId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack                = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillRetoursFournisseur.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.SuppliersNavHost(
                                    openRetoursOfSupplierId = entry.arguments!!.getInt(DRILL_ID),
                                    onNavigateToOrder       = { orderId -> drill(DrillTarget.Bon(orderId)) },
                                    onBack                  = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillProduit.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.ProduitsNavHost(
                                    openProductId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack        = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillTournee.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.TourneesNavHost(
                                    openTourneeId          = entry.arguments!!.getInt(DRILL_ID),
                                    onNavigateToChargement = { navController.navigate(Screen.PlusStockCamion.route) },
                                    onBack                 = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillSecteur.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.SettingsNavHost(
                                    openSecteurId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack        = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillQuartier.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.SettingsNavHost(
                                    openQuartierId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack         = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillVente.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.VentesNavHost(
                                    openVenteId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack      = { navController.popBackStack() }
                                )
                            }
                            composable(Screen.DrillBon.route, arguments = drillId) { entry ->
                                com.distrigo.app.ui.navigation.AchatsNavHost(
                                    openOrderId = entry.arguments!!.getInt(DRILL_ID),
                                    onBack      = { navController.popBackStack() }
                                )
                            }
                        }
                        com.distrigo.app.ui.designsystem.LicenseBlockSheet(licenseUi)
                    }
                    }
                }

                // ── Edge-to-edge bottom nav: full-width, flush with the screen bottom, overlaying NavHost
                // content directly (Scaffold no longer reserves height for it) so scrolled screen
                // content scrolls up to meet it. ──
                // The root is padded by the keyboard, so the bar would otherwise ride on top of it
                // and take ~48dp from the little room a form has left.
                @OptIn(ExperimentalLayoutApi::class)
                val imeVisible = WindowInsets.isImeVisible
                // Also on Stock Camion: opened from Plus or a tournée, it is a place of its own, no tab's page
                val showsBottomBar = isTabRoute || currentRoute == Screen.PlusStockCamion.route
                if (showsBottomBar && !hideBottomBar && !imeVisible) {
                    ShiftingBottomNavBar(
                        currentRoute = currentRoute,
                        onNavigate   = { route -> navigateToTab(route) },
                        modifier     = Modifier.align(Alignment.BottomCenter)
                    )
                }

                // ── Plus drawer overlay: hugs the start edge (the right one in Arabic), max 80% width, 1:1 drag-tracked ──
                val openFraction = if (maxDrawerWidthPx > 0f) {
                    (drawerOffset.value / maxDrawerWidthPx).coerceIn(0f, 1f)
                } else 0f

                if (openFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = openFraction * PlusDrawerScrimMaxAlpha))
                            .pointerInput(Unit) {
                                detectTapGestures { closeDrawer() }
                            }
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(PlusDrawerMaxWidthFraction)
                        .align(Alignment.CenterStart)
                        .navigationBarsPadding()
                        // translationX is in screen pixels, not mirrored: closed, the sheet sits wholly past the
                        // start edge — the left one, or the right one in Arabic
                        .graphicsLayer { translationX = if (isRtl) maxDrawerWidthPx - drawerOffset.value else drawerOffset.value - maxDrawerWidthPx }
                ) {
                    ModalDrawerSheet(modifier = Modifier.fillMaxSize()) {
                        MoreScreen(onNavigate = { route ->
                            closeDrawer()
                            when (route) {
                                "clients"      -> navController.navigate(Screen.PlusClients.createRoute())
                                "fournisseurs" -> navController.navigate(Screen.PlusFournisseurs.route)
                                "charges"      -> navController.navigate(Screen.PlusCharges.route)
                                "pertes"       -> navController.navigate(Screen.PlusPertes.route)
                                "inventaire"   -> navController.navigate(Screen.PlusInventaire.route)
                                "stock_camion" -> navController.navigate(Screen.PlusStockCamion.route)
                                "rapports"     -> navController.navigate(Screen.PlusRapports.route)
                                "parametres"   -> navController.navigate(Screen.PlusParametres.route)
                            }
                        })
                    }
                }

                    } // closes Scaffold-wrapping gesture Box
            }

            // The onboarding: a sibling of the root rather than inside it, so it escapes the status-bar padding
            // and the welcome photo runs edge to edge.
            onboarding?.let { start ->
                com.distrigo.app.ui.onboarding.Onboarding(
                    viewModel  = onboardingViewModel,
                    start      = start,
                    // Closed or done, it starts afresh next time: a past success must not open it again
                    onFinished = {
                        onboarding = null
                        onboardingRequired = false
                        onboardingViewModel.reset()
                    },
                    onClose    = {
                        if (onboardingRequired) {
                            finish()
                        } else {
                            onboarding = null
                            onboardingViewModel.reset()
                        }
                    },
                    onIntroSeen = { lifecycleScope.launch(Dispatchers.IO) { com.distrigo.app.ui.onboarding.OnboardingIntro.markSeen(this@MainActivity) } },
                    onSubscribe = {
                        onboarding = null
                        onboardingRequired = false
                        onboardingViewModel.reset()
                        subscriptionAsked = true
                    }
                )
            }
        } } }
    }

        // Gesture-nav devices reserve roughly this same band on the start screen edge for the
        // system's own back gesture, which otherwise swallows our edge-swipe touches before
        // Compose ever sees them. Excluding it hands that band back to the app.
        reservePlusDrawerEdgeFromSystemGestures()

        // Moves any base64 image payloads left in the database out to files. After setContent and
        // on Dispatchers.IO, so it costs the first frame nothing; it does its own no-op check, and
        // a run that never finishes is resumed next launch — see ImageBackfill.
        lifecycleScope.launch {
            val db = withContext(Dispatchers.IO) { database.get() }
            com.distrigo.app.data.image.ImageBackfill.runIfNeeded(this@MainActivity, db)
        }

        // Parses the wilaya/commune file off the main thread. It used to be parsed before
        // setContent; GeoRepository.init above now only records the context.
        lifecycleScope.launch(Dispatchers.IO) {
            com.distrigo.app.data.geo.GeoRepository.preload()
        }

        // While the app is in front: the license read again (at once, every 15 minutes, on a date change) and a
        // check-in when one is due. Stopped when the app leaves the front, started again when it comes back.
        lifecycleScope.launch {
            val inFront = withContext(Dispatchers.IO) { licenseInFront.get() }
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { inFront.whileInFront() }
        }
    }

    /** What the license's banner and sheet buttons do (docs/license_l5_enforcement.md §8.1). */
    private fun actOnLicense(action: com.distrigo.app.data.license.LicensePolicy.Action, navController: androidx.navigation.NavController) {
        when (action) {
            com.distrigo.app.data.license.LicensePolicy.Action.SUBSCRIPTION ->
                navController.navigate(Screen.Abonnement.route) { launchSingleTop = true }
            com.distrigo.app.data.license.LicensePolicy.Action.ACCOUNT ->
                navController.navigate(Screen.Compte.route) { launchSingleTop = true }
            com.distrigo.app.data.license.LicensePolicy.Action.RETRY -> {
                lifecycleScope.launch(Dispatchers.IO) { licenseCheckInScheduler.get().checkInNow() }
                android.widget.Toast.makeText(this, getString(R.string.shell_checking_subscription), android.widget.Toast.LENGTH_SHORT).show()
            }
            com.distrigo.app.data.license.LicensePolicy.Action.DATE_SETTINGS ->
                runCatching { startActivity(android.content.Intent(android.provider.Settings.ACTION_DATE_SETTINGS)) }
        }
    }

    private fun reservePlusDrawerEdgeFromSystemGestures() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val decorView = window.decorView
        val exclusionWidthPx = with(Density(resources.displayMetrics.density)) {
            PlusDrawerEdgeZone.toPx()
        }.toInt()

        // The band at the start edge, where the drawer is swiped open: the right one in Arabic
        fun updateExclusionRects() {
            val height = decorView.height
            val width = decorView.width
            if (height <= 0) return
            val rtl = decorView.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
            decorView.systemGestureExclusionRects = listOf(
                if (rtl) Rect(width - exclusionWidthPx, 0, width, height) else Rect(0, 0, exclusionWidthPx, height)
            )
        }

        decorView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateExclusionRects() }
        decorView.post { updateExclusionRects() }
    }

    private companion object {
        /** The longest the launch screen waits for EntryPolicy before the app draws anyway. */
        const val ENTRY_HOLD_MS = 3_000L
    }
}

// Mirrors NavTransitions.kt's private NavTransitionMs (300); duplicated here rather than exposed
// from that file, since this pass is scoped to leave NavTransitions.kt untouched.
/** The license banner closed for the day (decision 5 of docs/license_l5_enforcement.md): `{day}|{text}`. */
private const val LICENSE_UI_PREFS = "license_ui"
private const val KEY_BANNER_DISMISSED = "banner_dismissed"

// The middle of the bar, Tournées' button
private val TourneesNavSlot = 72.dp

@Composable
private fun ShiftingBottomNavBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // The bar sits behind the system navigation bar, so the gesture handle is drawn over it and
    // has to contrast with the container. Which appearance that needs follows from the container
    // itself, so re-theming the bar carries the handle with it; the theme's own light default is
    // handed back when the bar leaves.
    val view = LocalView.current
    if (!view.isInEditMode) {
        DisposableEffect(view) {
            val controller = WindowCompat.getInsetsController((view.context as Activity).window, view)
            controller.isAppearanceLightNavigationBars = DsColors.NavBarNeedsDarkSystemIcons
            onDispose { controller.isAppearanceLightNavigationBars = true }
        }
    }

    // The bar is edge-to-edge and flush with the screen bottom, so it paints behind the system
    // navigation bar; its inset is added on top of the clearance here and re-applied as padding
    // on the item Row below, keeping the icons above the gesture handle.
    val systemNavInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(DsSpacing.bottomNavClearance + systemNavInset)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(DsGradients.BottomFade)
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                modifier        = Modifier.fillMaxWidth(),
                shape           = RectangleShape,
                color           = DsColors.NavBarContainer,
                shadowElevation = DsElevation.none
            ) {
              Column(modifier = Modifier.fillMaxWidth()) {
                // A container that shares the content's own surface cannot lean on a shadow to
                // separate itself from what scrolls up to meet it, so it takes a hairline instead.
                HorizontalDivider(thickness = 1.dp, color = DsColors.NavBarBorder)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = DsSpacing.sm)
                        .padding(bottom = systemNavInset),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                  // Two tabs a side of Tournées' button
                  Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    BottomNavItem(
                        selected = currentRoute == Screen.TabDashboard.route,
                        icon     = Icons.Default.Home,
                        label    = stringResource(R.string.nav_dashboard),
                        onClick  = { onNavigate(Screen.TabDashboard.route) }
                    )
                    BottomNavItem(
                        selected = currentRoute == Screen.TabDepotVente.route,
                        icon     = Icons.Default.Storefront,
                        label    = stringResource(R.string.nav_depot_vente),
                        onClick  = { onNavigate(Screen.TabDepotVente.route) }
                    )
                  }
                  Box(Modifier.width(TourneesNavSlot), contentAlignment = Alignment.Center) {
                      TourneesNavButton(
                          selected = currentRoute == Screen.TabTournees.route,
                          label    = stringResource(R.string.nav_tournees),
                          onClick  = { onNavigate(Screen.TabTournees.route) }
                      )
                  }
                  Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    BottomNavItem(
                        selected = currentRoute == Screen.TabProduits.route,
                        icon     = Icons.Default.ShoppingCart,
                        label    = stringResource(R.string.nav_produits),
                        onClick  = { onNavigate(Screen.TabProduits.route) }
                    )
                    BottomNavItem(
                        selected = currentRoute == Screen.TabAchats.route,
                        icon     = Icons.Default.Receipt,
                        label    = stringResource(R.string.nav_achats),
                        onClick  = { onNavigate(Screen.TabAchats.route) }
                    )
                  }
                }
              }
            }
        }
    }
}

/** Tournées, the day's work: a round button in the brand blue in the bar's middle, on the tabs' line. */
@Composable
private fun TourneesNavButton(selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .shadow(if (selected) 4.dp else 2.dp, CircleShape)
            .clip(CircleShape)
            .background(if (selected) DsColors.PrimaryDark else DsColors.Primary)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.LocalShipping, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

/** A tab of the bar: its icon over its name, the open one in the bar's blue. */
@Composable
private fun RowScope.BottomNavItem(
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val contentColor = if (selected) DsColors.NavBarSelected else DsColors.NavBarUnselected
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(DsShapes.medium)
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            ) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        // Shrinks rather than be cut, a fifth of the bar wide less a small gap each side, so two long neighbours
        // (« بيع المستودع », « لوحة القيادة » at a large font scale) never run into one another or the screen's edge
        com.distrigo.app.ui.common.FitText(
            label,
            modifier   = Modifier.padding(horizontal = 3.dp),
            color      = contentColor,
            fontSize   = DsTextSize.caption,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            minScale   = 0.7f
        )
    }
}

// ── Plus drawer: hugs the start edge (right in Arabic), capped at 80% screen width, dragged 1:1 with the finger,
// scrim synced to open-fraction, snaps open/closed on release by position or fling velocity. ──
private val PlusDrawerEdgeZone              : Dp = 28.dp  // how close to the start edge a touch must start when closed (spec: ~24–32dp)
private val PlusDrawerVerticalBailThreshold : Dp = 32.dp  // vertical travel beyond which we assume a scroll and back off
private val PlusDrawerMinDragDistance       : Dp = 16.dp  // below this, treat it as a tap and let the scrim's own tap-to-close handle it instead
private val PlusDrawerFlingVelocity         : Dp = 800.dp // per second — fast enough swipe forces open/closed regardless of position
private const val PlusDrawerMaxWidthFraction      = 0.8f  // 80% of screen width, max
private const val PlusDrawerOpenThresholdFraction = 0.5f  // 50% of the drawer's own extent == 40% of screen width
private const val PlusDrawerScrimMaxAlpha         = 0.5f  // scrim alpha at fully open (0f..1f)
private const val PlusDrawerAnimationDurationMs   = 300

private sealed class PlusDrawerDragEvent {
    data class Move(val deltaPx: Float) : PlusDrawerDragEvent()
    data class End(val velocityPxPerSec: Float) : PlusDrawerDragEvent()
}

private fun Modifier.plusDrawerDragGestures(
    isEligibleToOpen : () -> Boolean,
    isRtl            : () -> Boolean,
    currentOffsetPx  : () -> Float,
    onDrag           : (deltaPx: Float) -> Unit,
    onDragEnd        : (velocityPxPerSec: Float) -> Unit
): Modifier = this.pointerInput(Unit) {
    val edgeZonePx     = PlusDrawerEdgeZone.toPx()
    val verticalBailPx = PlusDrawerVerticalBailThreshold.toPx()
    val minDragPx      = PlusDrawerMinDragDistance.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val offsetAtStart = currentOffsetPx()
        // Measured from the start edge, and positive toward the end, whichever side the start is: in Arabic the
        // drawer opens from the right, so x and every horizontal move are mirrored
        val rtl = isRtl()
        val downX = if (rtl) size.width - down.position.x else down.position.x

        // Closed: only an edge-starting touch may begin opening it. Already open/partial: any
        // touch on the visible drawer sheet itself (x < current offset) is left alone so its own
        // clickable menu rows still work; only touches on the exposed scrim continue the drag.
        val eligible = if (offsetAtStart <= 0f) {
            isEligibleToOpen() && downX <= edgeZonePx
        } else {
            downX >= offsetAtStart
        }
        if (!eligible) return@awaitEachGesture

        val velocityTracker = VelocityTracker()
        velocityTracker.addPosition(down.uptimeMillis, down.position)

        val alreadyOpen = offsetAtStart > 0f

        var totalDx = 0f
        var totalDy = 0f
        var committed = false

        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break

            val delta = change.positionChange()
            val dx = if (rtl) -delta.x else delta.x
            totalDx += dx
            totalDy += delta.y
            velocityTracker.addPosition(change.uptimeMillis, change.position)

            if (!committed) {
                if (alreadyOpen) {
                    // A small amount of real movement (either axis) re-engages the drag — but it
                    // must be proven first, or a plain tap on the scrim (near-zero movement, yet
                    // still forwarded via onDrag) sends tiny snapTo nudges that interrupt/override
                    // the scrim's own closeDrawer() call right after it starts, leaving the drawer
                    // stuck open.
                    if (abs(totalDx) > minDragPx || abs(totalDy) > minDragPx) {
                        committed = true
                        change.consume()
                        onDrag(totalDx)
                    }
                } else {
                    // Closed: require clearly-horizontal movement so vertical scrolls on tab
                    // content aren't hijacked while opening from the edge.
                    if (abs(totalDy) > verticalBailPx && abs(totalDy) > abs(totalDx)) break // vertical wins — let it scroll
                    if (abs(totalDx) > verticalBailPx) {
                        committed = true
                        change.consume()
                        // Catch up with everything accumulated during the "proving it's
                        // horizontal" phase — forwarding only this event's own delta here would
                        // silently discard that whole distance.
                        onDrag(totalDx)
                    }
                }
            } else {
                change.consume()
                onDrag(dx)
            }

            if (!change.pressed) break
        }

        // A pure tap on the scrim (negligible movement) is left entirely to the scrim's own
        // detectTapGestures/closeDrawer() — without this check, "already open" gestures are
        // committed from their very first pixel, so a tap's near-zero movement would still send
        // an End event whose position-based decision trivially reaffirms "stay open," racing
        // against and sometimes overriding the scrim's explicit close.
        if (committed && abs(totalDx) > minDragPx) {
            val vx = velocityTracker.calculateVelocity().x
            onDragEnd(if (rtl) -vx else vx)
        }
    }
}
