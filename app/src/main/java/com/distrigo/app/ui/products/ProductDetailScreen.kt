package com.distrigo.app.ui.products

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.common.layoutEnd
import com.distrigo.app.core.format.percentText
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.data.model.ProductUnit
import com.distrigo.app.ui.common.formatQty
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.PriceMovement
import com.distrigo.app.data.model.PriceMovementKind
import com.distrigo.app.data.model.Product
import com.distrigo.app.data.model.ProductImage
import com.distrigo.app.data.model.StockMovement
import com.distrigo.app.data.time.BusinessDates
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.rememberPhotosPicker
import com.distrigo.app.ui.common.bidiIsolate
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import com.distrigo.app.ui.common.mirrorInRtl
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.ui.common.unitWordText
import com.distrigo.app.R

/** The margin's colour: neither the purchase price's green nor the selling price's blue. */
private val MarginColor = DsColors.AccentViolet

/** Price-history rows shown before « Voir tout ». */
private const val HISTORY_PREVIEW = 3

@Composable
fun ProductDetailScreen(
    product          : Product,
    onBack           : () -> Unit,
    onDelete         : () -> Unit,
    onEdit           : () -> Unit,
    onViewMovements  : () -> Unit,
    onOpenMovement   : (Int) -> Unit,
    onPriceHistory   : () -> Unit,
    viewModel: ProductViewModel = hiltViewModel()
) {
    // Already live: the route observes this one product (ProductViewModel.observeProduct).
    val currentProduct = product

    LaunchedEffect(product.id) {
        viewModel.loadPriceMovements(product.id)
    }
    val priceMovements by viewModel.priceMovements.collectAsStateWithLifecycle()

    // Reloaded when the stock moves, so a sale made elsewhere shows here when the user comes back.
    LaunchedEffect(product.id, currentProduct.stock, currentProduct.camion_stock) {
        viewModel.loadRecentMovements(product.id)
    }
    val recentMovements by viewModel.recentMovements.collectAsStateWithLifecycle()

    // ── Gallery ──
    // The photos are observed from their own table rather than read off the product, so adding,
    // deleting or re-covering one lands on screen the moment the transaction commits.
    val images by viewModel.productImages.collectAsStateWithLifecycle()
    LaunchedEffect(product.id) { viewModel.observeGalleryFor(product.id) }

    var manageMode    by remember { mutableStateOf(false) }
    var viewerIndex   by remember { mutableStateOf<Int?>(null) }
    var pendingDelete by remember { mutableStateOf<ProductImage?>(null) }
    var galleryError  by remember { mutableStateOf<String?>(null) }
    var addingPhotos  by remember { mutableStateOf(false) }

    // Saved like any pager state: Back from the movements or the form returns to the tab that was open.
    val pagerState    = rememberPagerState(pageCount = { 2 })
    val tabScope      = rememberCoroutineScope()
    var showStockInfo by remember { mutableStateOf(false) }

    // Camera or gallery, the same choice the form offers — see PhotoPicker — but the gallery takes
    // several at once, as many as the gallery still has room for.
    val photoPicker = rememberPhotosPicker(
        limit    = (com.distrigo.app.data.local.entity.MAX_IMAGES_PER_PRODUCT - images.size).coerceAtLeast(1),
        onPicked = { refs, unreadable ->
            viewModel.addProductImages(product.id, refs, unreadable) { message -> galleryError = message }
        },
        onError  = { message -> galleryError = message },
        onBusy   = { busy -> addingPhotos = busy }
    )

    var showDeleteDialog by remember { mutableStateOf(false) }
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current

    // Back unwinds one layer at a time: the viewer, then manage mode, then the screen. Without
    // this, leaving manage mode needed a deliberate tap and Back would drop the whole screen.
    BackHandler(enabled = viewerIndex == null && manageMode) { manageMode = false }
    BackHandler(enabled = viewerIndex == null && !manageMode) { onBack() }
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.products_detail_delete_title)) },
            text  = {
                // Naming the product is the point of the confirmation, and it is what the second
                // dialog behind this one used to contribute before it was removed as redundant.
                // Isolated because most names in this catalogue are Arabic and this is a sentence.
                val name = bidiIsolate(currentProduct.name)
                if (currentProduct.supplier_name != null) {
                    Text(stringResource(R.string.products_detail_delete_body_supplier, name, bidiIsolate(currentProduct.supplier_name)))
                } else {
                    Text(stringResource(R.string.products_detail_delete_body, name))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    onDelete()
                }) {
                    Text(stringResource(R.string.common_action_delete), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    if (showStockInfo) {
        AlertDialog(
            onDismissRequest = { showStockInfo = false },
            confirmButton = {
                TextButton(onClick = { showStockInfo = false }) { Text(stringResource(R.string.common_action_got_it)) }
            },
            title = { Text(stringResource(R.string.products_stock_info), fontWeight = FontWeight.Bold) },
            text  = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StockInfoExplainRow(stringResource(R.string.products_stock_total), stringResource(R.string.products_stock_total_desc))
                    StockInfoExplainRow(stringResource(R.string.products_place_depot), stringResource(R.string.products_stock_depot_desc))
                    StockInfoExplainRow(stringResource(R.string.products_place_truck), stringResource(R.string.products_stock_truck_desc))
                    StockInfoExplainRow(stringResource(R.string.products_min_threshold), stringResource(R.string.products_min_threshold_desc))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
            .verticalScroll(rememberScrollState())
    ) {
        // ── Header ──
        // Delete and edit used to sit on a second row under the title; on the bar they ride
        // beside it, the way the client and supplier details already did.
        DsTopAppBar(
            title   = stringResource(R.string.products_detail_title),
            leading = DsTopBarLeading.Back(onBack)
        ) {
            IconButton(
                onClick  = license.guarded { showDeleteDialog = true },
                modifier = Modifier
                    .clip(DsShapes.medium)
                    .background(DsColors.DangerLight)
            ) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_action_delete), tint = DsColors.Danger)
            }
            Spacer(Modifier.width(DsSpacing.sm))
            IconButton(
                onClick  = onEdit,
                modifier = Modifier
                    .clip(DsShapes.medium)
                    .background(DsColors.PrimaryLight)
            ) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_action_edit), tint = DsColors.Primary)
            }
            // The tinted square is the button's full 48dp, so it needs the difference to the
            // bar's standard end margin — matching the client and supplier details.
            Spacer(Modifier.width(DsSpacing.md))
        }

        // ── Galerie photos ──
        ProductGallery(
            images        = images,
            manageMode    = manageMode,
            adding        = addingPhotos,
            onOpenViewer  = { index -> viewerIndex = index },
            onAddPhoto    = license.guarded { photoPicker.choose() },
            onDeletePhoto = { image -> license.runOrExplain { pendingDelete = image } },
            onSetCover    = { image -> license.runOrExplain { viewModel.setPrimaryProductImage(image.id) { m -> galleryError = m } } },
            modifier      = Modifier.padding(horizontal = 16.dp)
        )

        // The mode toggle sits with the gallery rather than in the app bar: a third action up
        // there would squeeze the title, and the control belongs next to what it changes.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = DsSpacing.sm),
            horizontalArrangement = Arrangement.End,
            verticalAlignment     = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(DsShapes.pill)
                    .background(if (manageMode) DsColors.Primary else DsColors.PrimaryLight)
                    .clickable { manageMode = !manageMode }
                    .padding(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (manageMode) Icons.Default.Check else Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint     = if (manageMode) DsColors.Surface else DsColors.Primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(DsSpacing.xs))
                Text(
                    stringResource(if (manageMode) R.string.products_photos_done else R.string.products_photos_manage),
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = if (manageMode) DsColors.Surface else DsColors.Primary
                )
            }
        }

        // ── Onglets ──
        // Both tabs live in this one scrolling column, under the gallery, and swipe sideways like
        // the client and supplier details' tabs. The pager takes its current page's height, so the
        // shorter tab leaves no blank space; pages sit at the top while two share the screen.
        DetailTabs(
            titles   = listOf(stringResource(R.string.products_tab_info), stringResource(R.string.products_tab_stock)),
            selected = pagerState.currentPage,
            position = pagerState.currentPage + pagerState.currentPageOffsetFraction,
            onSelect = { tabScope.launch { pagerState.animateScrollToPage(it) } },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        HorizontalPager(
            state             = pagerState,
            verticalAlignment = Alignment.Top,
            modifier          = Modifier.fillMaxWidth()
        ) { page ->
            Column(
                modifier            = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (page) {
                    0 -> {
                        ProductInfoCard(currentProduct)
                        PriceHistoryCard(priceMovements, onSeeAll = onPriceHistory)
                    }
                    else -> {
                        CurrentStockCard(
                            product    = currentProduct,
                            onInfo     = { showStockInfo = true },
                            onEditMin  = onEdit
                        )
                        RecentMovementsCard(
                            movements  = recentMovements,
                            unit       = currentProduct.unit_type,
                            onSeeAll   = onViewMovements,
                            onOpen     = onOpenMovement
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }

    // Emitted after the scrolling Column: siblings are stacked by the host in emission order, so
    // anything meant to sit over the screen has to come last.

    viewerIndex?.let { index ->
        ProductImageViewer(
            images       = images,
            initialIndex = index,
            onClose      = { viewerIndex = null }
        )
    }

    pendingDelete?.let { image ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.products_photo_delete_title)) },
            text  = {
                // The thumbnail is the point of the confirmation: a gallery of near-identical
                // product shots gives the user nothing else to check the choice against.
                Column {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(DsShapes.medium)
                            .background(DsColors.SurfaceMuted),
                        contentAlignment = Alignment.Center
                    ) {
                        EntityImage(
                            ref                = image.ref,
                            contentDescription = null,
                            contentScale       = ContentScale.Crop,
                            modifier           = Modifier.fillMaxSize().clip(DsShapes.medium)
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = DsColors.TextTertiary)
                        }
                    }
                    Spacer(Modifier.height(DsSpacing.md))
                    Text(
                        if (image.isCover && images.size > 1)
                            stringResource(R.string.products_photo_delete_cover)
                        else
                            stringResource(R.string.products_photo_delete_body)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProductImage(image.id) { m -> galleryError = m }
                    // The viewer cannot stay open over a gallery that may now be empty.
                    if (images.size <= 1) viewerIndex = null
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.common_action_delete), color = DsColors.Danger, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_action_cancel)) }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    galleryError?.let { message ->
        AlertDialog(
            onDismissRequest = { galleryError = null },
            title   = { Text(stringResource(R.string.products_photo_not_added)) },
            text    = { Text(message) },
            confirmButton = {
                TextButton(onClick = { galleryError = null }) { Text(stringResource(R.string.common_action_ok)) }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

}

// ── Onglets ──

/** Two equal tabs over an underline that follows the pager's [position], mid-swipe included. */
@Composable
private fun DetailTabs(
    titles   : List<String>,
    selected : Int,
    position : Float,
    onSelect : (Int) -> Unit,
    modifier : Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val tabWidth = maxWidth / titles.size
        Row(Modifier.fillMaxWidth()) {
            titles.forEachIndexed { index, title ->
                Text(
                    text       = title,
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = if (index == selected) DsColors.PrimaryDark else DsColors.TextSecondary,
                    textAlign  = TextAlign.Center,
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis,
                    modifier   = Modifier
                        .weight(1f)
                        .clickable { onSelect(index) }
                        .padding(vertical = DsSpacing.md)
                )
            }
        }
        HorizontalDivider(
            modifier  = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
            color     = DsColors.Border,
            thickness = 1.dp
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = tabWidth * position)
                .width(tabWidth)
                .height(2.5.dp)
                .clip(DsShapes.pill)
                .background(DsColors.Primary)
        )
    }
}

// ── Cartes ──

/** A white card with a tinted icon, a title and an optional action at its right. */
@Composable
private fun DetailCard(
    icon    : ImageVector,
    title   : String,
    action  : (@Composable RowScope.() -> Unit)? = null,
    content : @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.large)
            .padding(DsSpacing.md)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier         = Modifier.size(36.dp).clip(DsShapes.medium).background(DsColors.PrimaryLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(DsSpacing.sm))
            Text(title, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold, color = DsColors.PrimaryDark, modifier = Modifier.weight(1f))
            action?.invoke(this)
        }
        content()
    }
}

/** A text action for a card's header: « Voir tout », « Réduire ». */
@Composable
private fun CardLink(label: String, onClick: () -> Unit, chevron: Boolean = false) {
    Row(
        modifier          = Modifier.clip(DsShapes.pill).clickable(onClick = onClick).padding(horizontal = DsSpacing.sm, vertical = DsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.Primary)
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(16.dp))
    }
}

/** One labelled line of the information card, with a divider above all but the first. */
@Composable
private fun InfoLine(icon: ImageVector, label: String, first: Boolean = false, value: @Composable () -> Unit) {
    if (!first) HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
    Row(
        modifier          = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(DsSpacing.sm))
        Text(label, fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.weight(1f))
        value()
    }
}

@Composable
private fun InfoValue(text: String?) {
    Text(
        text ?: "—",
        fontSize   = DsTextSize.body,
        fontWeight = FontWeight.SemiBold,
        color      = if (text == null) DsColors.TextTertiary else DsColors.TextPrimary,
        textAlign  = layoutEnd(),
        modifier   = Modifier.widthIn(max = 200.dp)
    )
}

@Composable
private fun ProductInfoCard(product: Product) {
    val money = LocalMoneyFormatter.current
    // The margin on the purchase price — (vente − achat) ÷ achat — as the Direction du Commerce counts
    // it; no percentage without a purchase price to measure it against.
    val marginAmount  = product.selling_price - product.purchase_price
    val marginPercent = if (product.purchase_price > 0) marginAmount / product.purchase_price * 100 else null

    DetailCard(icon = Icons.Default.Inventory2, title = stringResource(R.string.products_info_card)) {
        Spacer(Modifier.height(DsSpacing.xs))
        InfoLine(Icons.Default.LocalShipping, stringResource(R.string.common_label_supplier), first = true) { InfoValue(product.supplier_name) }
        InfoLine(Icons.Default.Inventory2, stringResource(R.string.products_label_product)) { InfoValue(product.name) }
        InfoLine(Icons.Default.LocalOffer, stringResource(R.string.common_label_category)) { InfoValue(product.category_name) }
        InfoLine(Icons.Default.GridView, stringResource(R.string.products_label_subcategory)) { InfoValue(product.sous_categorie_name) }
        InfoLine(Icons.Default.WorkspacePremium, stringResource(R.string.common_label_brand)) { InfoValue(product.marque_name) }
        // The main code only (the owner, 2026-10-29): the others still scan and search, they are not listed here.
        InfoLine(Icons.Default.QrCode, stringResource(R.string.products_label_barcode)) { InfoValue(product.barcodes.firstOrNull()) }

        Spacer(Modifier.height(DsSpacing.sm))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DsShapes.medium)
                .background(DsColors.PrimaryLight.copy(alpha = 0.6f))
                .padding(horizontal = DsSpacing.md, vertical = DsSpacing.xs)
        ) {
            PriceLine(Icons.Default.ShoppingCart, stringResource(R.string.common_label_purchase_price), money.da(product.purchase_price), DsColors.Success)
            PriceLine(Icons.Default.LocalOffer, stringResource(R.string.common_label_sale_price), money.da(product.selling_price), DsColors.Primary)
            PriceLine(
                Icons.Default.Percent, stringResource(R.string.products_label_margin),
                money.da(marginAmount) + (marginPercent?.let { " (${percentText(String.format(java.util.Locale.FRANCE, "%.1f", it))})" } ?: ""),
                if (marginAmount < 0) DsColors.Danger else MarginColor
            )
        }
    }
}

@Composable
private fun PriceLine(icon: ImageVector, label: String, value: String, color: Color) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).clip(DsShapes.pill).background(color), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = DsColors.Surface, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(DsSpacing.sm))
        Text(label, fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.weight(1f))
        Text(value, fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun PriceHistoryCard(movements: List<PriceMovement>, onSeeAll: () -> Unit) {
    DetailCard(
        icon   = Icons.Default.History,
        title  = stringResource(R.string.products_price_history),
        action = if (movements.isNotEmpty()) {
            { CardLink(stringResource(R.string.common_action_see_all), onClick = onSeeAll, chevron = true) }
        } else null
    ) {
        if (movements.isEmpty()) {
            EmptyCardText(stringResource(R.string.products_no_history))
            return@DetailCard
        }
        Spacer(Modifier.height(DsSpacing.xs))
        // The latest few of both kinds; the whole history, with its chart and filters, is a screen
        // of its own behind « Voir tout ».
        movements.take(HISTORY_PREVIEW).forEach { PriceHistoryRow(it) }
    }
}

@Composable
private fun PriceHistoryRow(movement: PriceMovement) {
    val money = LocalMoneyFormatter.current
    val achat = movement.kind == PriceMovementKind.ACHAT
    val delta = movement.delta
    // What the change means for the business: buying cheaper is good, selling dearer is good.
    val good = delta != null && (if (achat) delta < 0 else delta > 0)
    val (tint, background, icon, label) = when {
        delta == null      -> Trend(DsColors.TextSecondary, DsColors.SurfaceSunken, Icons.Default.Remove,
                                    stringResource(if (achat) R.string.products_first_purchase else R.string.products_first_sale))
        abs(delta) < 0.005 -> Trend(DsColors.TextSecondary, DsColors.SurfaceSunken, Icons.Default.Remove, stringResource(R.string.products_price_stable))
        else -> Trend(
            if (good) DsColors.Success else DsColors.Danger,
            if (good) DsColors.SuccessLight else DsColors.DangerLight,
            if (delta > 0) Icons.Default.NorthEast else Icons.Default.SouthEast,
            (if (delta > 0) "+" else "−") + money.da(abs(delta))
        )
    }
    HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(DsShapes.pill).background(background), contentAlignment = Alignment.Center) {
            // ↗/↘ read along time, which runs right to left in Arabic (D4)
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp).mirrorInRtl())
        }
        Spacer(Modifier.width(DsSpacing.sm))
        Column(Modifier.weight(1f)) {
            Text(movement.party, fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row {
                Text(
                    stringResource(movement.kind.label),
                    fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold,
                    color = if (achat) DsColors.Success else DsColors.Primary
                )
                Text(" · ${displayDay(movement.date)}", fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
            }
            // A purchase on a bon with a remise: the price is what a unit really cost; the supplier's own price beside it
            movement.supplierPrice?.let { price ->
                Text(
                    stringResource(R.string.products_price_before_remise, money.da(price)),
                    fontSize = DsTextSize.caption, color = DsColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money.da(movement.unitPrice), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.PrimaryDark)
            Text(
                label,
                fontSize   = DsTextSize.caption,
                fontWeight = FontWeight.SemiBold,
                color      = tint,
                modifier   = Modifier
                    .padding(top = 2.dp)
                    .clip(DsShapes.pill)
                    .background(background)
                    .padding(horizontal = 7.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun CurrentStockCard(product: Product, onInfo: () -> Unit, onEditMin: () -> Unit) {
    val camion = product.camion_stock.coerceAtLeast(0.0)
    val depot  = product.stock - camion
    val isLow  = product.stock < product.min_stock

    DetailCard(
        icon   = Icons.Default.Inventory2,
        title  = stringResource(R.string.products_stock_current),
        action = {
            IconButton(onClick = onInfo, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.products_stock_info), tint = DsColors.Primary, modifier = Modifier.size(20.dp))
            }
            if (isLow) {
                Text(
                    stringResource(R.string.common_stock_low),
                    fontSize   = DsTextSize.caption,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.Danger,
                    modifier   = Modifier
                        .clip(DsShapes.pill)
                        .background(DsColors.DangerLight)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    ) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = DsSpacing.sm, start = 4.dp)) {
            Text(
                formatQty(product.stock),
                fontSize   = 30.sp,
                fontWeight = FontWeight.Bold,
                color      = if (isLow) DsColors.Danger else DsColors.TextPrimary
            )
            Spacer(Modifier.width(6.dp))
            Text(unitWordText(product.stock, product.unit_type).asString(), fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
        }

        Spacer(Modifier.height(DsSpacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StockShareBox(
                modifier   = Modifier.weight(1f),
                icon       = Icons.Default.LocalShipping,
                label      = stringResource(R.string.products_stock_truck),
                qty        = camion,
                unit       = product.unit_type,
                color      = DsColors.Primary,
                background = DsColors.PrimaryLight
            )
            Text("+", fontSize = DsTextSize.bodyLarge, color = DsColors.Primary, modifier = Modifier.padding(horizontal = 4.dp))
            StockShareBox(
                modifier   = Modifier.weight(1f),
                icon       = Icons.Default.Warehouse,
                label      = stringResource(R.string.products_stock_depot),
                qty        = depot,
                unit       = product.unit_type,
                color      = DsColors.Success,
                background = DsColors.SuccessLight
            )
        }
        Row(modifier = Modifier.padding(top = DsSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, contentDescription = null, tint = DsColors.TextTertiary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.products_stock_sum_hint), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        }

        // ── Seuil et péremption ──
        Spacer(Modifier.height(DsSpacing.sm))
        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
        Row(
            modifier          = Modifier.fillMaxWidth().clickable(onClick = onEditMin).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Shield, contentDescription = null, tint = MarginColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(DsSpacing.sm))
            Text(stringResource(R.string.products_min_threshold), fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.weight(1f))
            Text(
                quantityText(product.min_stock, product.unit_type).asString(),
                fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.products_cd_edit_threshold), tint = DsColors.TextSecondary, modifier = Modifier.size(18.dp))
        }
        if (product.has_expiry == 1) ExpiryLine(product.expiry_date)
    }
}

@Composable
private fun StockShareBox(
    modifier   : Modifier,
    icon       : ImageVector,
    label      : String,
    qty        : Double,
    unit       : String,
    color      : Color,
    background : Color
) {
    Column(
        modifier = modifier
            .clip(DsShapes.large)
            .background(background)
            .border(1.dp, color.copy(alpha = 0.2f), DsShapes.large)
            .padding(DsSpacing.md),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Text(label, fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(formatQty(qty), fontSize = DsTextSize.title, fontWeight = FontWeight.Bold, color = color)
            Spacer(Modifier.width(4.dp))
            Text(unitWordText(qty, unit).asString(), fontSize = DsTextSize.caption, color = color, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

@Composable
private fun ExpiryLine(expiryDate: String?) {
    val day = expiryDate?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val today = LocalDate.now()
    val expired = day != null && day.isBefore(today)
    val soon    = day != null && !expired && day.isBefore(today.plusDays(30))
    val color   = when { expired -> DsColors.Danger; soon -> DsColors.Warning; else -> DsColors.TextPrimary }

    HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.CalendarToday, contentDescription = null, tint = if (expired || soon) color else DsColors.Primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(DsSpacing.sm))
        Text(stringResource(R.string.common_label_expiry_date), fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.weight(1f))
        if (expired || soon) {
            Text(
                stringResource(if (expired) R.string.products_expired else R.string.products_expiring_soon),
                fontSize   = DsTextSize.caption,
                fontWeight = FontWeight.SemiBold,
                color      = color,
                modifier   = Modifier
                    .clip(DsShapes.pill)
                    .background(if (expired) DsColors.DangerLight else DsColors.WarningLight)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.width(DsSpacing.sm))
        }
        Text(day?.let { displayDay(it.toString()) } ?: stringResource(R.string.products_expiry_not_set), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
private fun RecentMovementsCard(
    movements : List<StockMovement>,
    unit      : String,
    onSeeAll  : () -> Unit,
    onOpen    : (Int) -> Unit
) {
    DetailCard(
        icon   = Icons.Default.SwapVert,
        title  = stringResource(R.string.products_recent_movements),
        action = { CardLink(stringResource(R.string.common_action_see_all), onClick = onSeeAll, chevron = true) }
    ) {
        if (movements.isEmpty()) {
            EmptyCardText(stringResource(R.string.products_no_movement))
            return@DetailCard
        }
        Spacer(Modifier.height(DsSpacing.xs))
        movements.forEach { movement ->
            val entree = movement.direction == "entree"
            val color  = if (entree) DsColors.Success else DsColors.Danger
            HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
            Row(
                modifier          = Modifier.fillMaxWidth().clickable { onOpen(movement.id) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(28.dp).clip(DsShapes.pill).background(color), contentAlignment = Alignment.Center) {
                    Icon(if (entree) Icons.Default.Add else Icons.Default.Remove, contentDescription = null, tint = DsColors.Surface, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(DsSpacing.sm))
                Column(Modifier.weight(1f)) {
                    Text(com.distrigo.app.ui.mouvements.movementTypeLabel(movement.type), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
                    Text(
                        listOfNotNull(movement.source_label.takeIf { it.isNotBlank() }?.let { com.distrigo.app.ui.mouvements.movementSourceLabel(movement.type, it) }, stringResource(if (movement.emplacement == "camion") R.string.products_place_truck else R.string.products_place_depot)).joinToString(" · "),
                        fontSize = DsTextSize.caption, color = DsColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    "${if (entree) "+" else "−"}${formatQty(movement.quantity)}",
                    fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = color,
                    modifier = Modifier.padding(horizontal = DsSpacing.sm)
                )
                Text(displayDay(movement.created_at), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = DsColors.TextTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun EmptyCardText(text: String) {
    Text(
        text,
        fontSize  = DsTextSize.body,
        color     = DsColors.TextSecondary,
        textAlign = TextAlign.Center,
        modifier  = Modifier.fillMaxWidth().padding(top = DsSpacing.md, bottom = DsSpacing.xs)
    )
}

// ── Composant : sa ligne d'explication dans le dialogue « Informations de stock » ──
@Composable
private fun StockInfoExplainRow(label: String, desc: String) {
    Column {
        Text(label, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
        Text(desc, fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
    }
}

// ── Helpers ──

/** How a price-history row shows its change from the purchase before. */
private data class Trend(val tint: Color, val background: Color, val icon: ImageVector, val label: String)

/** A stored instant or calendar date as the local day, `dd/MM/yyyy`. */
private fun displayDay(value: String?): String {
    val day = BusinessDates.localDay(value)
    return runCatching { LocalDate.parse(day).format(com.distrigo.app.core.format.AppDates.numeric("dd/MM/yyyy")) }.getOrDefault(day)
}

// ── Pluriel simple : 0 et 1 restent au singulier (règle du français) ──
