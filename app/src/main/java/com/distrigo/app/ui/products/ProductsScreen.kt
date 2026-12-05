package com.distrigo.app.ui.products

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.common.layoutEnd
import com.distrigo.app.core.format.westernNumber
import com.distrigo.app.ui.designsystem.DsFab
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.data.model.ProductUnit
import com.distrigo.app.ui.common.formatQty
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.distrigo.app.ui.common.ScrollTopClearance
import com.distrigo.app.ui.common.ScrollToTopBox
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import com.distrigo.app.ui.common.ListGridToggle
import com.distrigo.app.ui.common.ListSortChip
import com.distrigo.app.ui.common.SortOptionsSheet
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import com.distrigo.app.data.model.Category
import com.distrigo.app.ui.scanner.BarcodeScannerScreen
import androidx.compose.foundation.shape.RoundedCornerShape
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsTopBarRootActions
import com.distrigo.app.ui.designsystem.DsTopBarSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.Product
import com.distrigo.app.data.model.ProductImage
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import java.util.Locale
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.designsystem.DsTopBarOverflowMenu
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.ui.common.fieldTouchBounds

enum class SortOption(@androidx.annotation.StringRes val label: Int) {
    NAME_ASC   (R.string.products_sort_name_asc),
    NAME_DESC  (R.string.products_sort_name_desc),
    STOCK_ASC  (R.string.products_sort_stock_asc),
    STOCK_DESC (R.string.products_sort_stock_desc),
    PRICE_ASC  (R.string.products_sort_price_asc),
    PRICE_DESC (R.string.products_sort_price_desc)
}

private data class ActiveFilterEntry(val label: String, val onClear: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductsScreen(
    viewModel      : ProductViewModel = hiltViewModel(),
    onOpenMenu           : (() -> Unit)? = null,
    onNotificationsClick : () -> Unit = {},
    onProfileClick       : () -> Unit = {},

    modifier       : Modifier = Modifier,
    // Raised while the photo viewer is open, so the host hides the bottom nav and the viewer gets
    // the whole screen. This is the same signal every full-screen destination in the app already
    // uses; the viewer is not a destination, so it has to say so itself.
    onFullScreenChange   : (Boolean) -> Unit = {},
    onAddProduct   : () -> Unit = {},
    onEditProduct  : (Int) -> Unit = {},
    onProductClick : (Int) -> Unit = {},
    /** "⋮ → Importer depuis Excel": products from a workbook's « Produits » sheet. */
    onImport       : () -> Unit = {}
) {
    // Paged: a screenful at a time, from a query that applies the search, the sheet and the sort.
    val pagedProducts = viewModel.pagedProducts.collectAsLazyPagingItems()
    val productCount  by viewModel.productCount.collectAsStateWithLifecycle()
    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current
    val categories    by viewModel.categories.collectAsStateWithLifecycle()
    val sousCategories by viewModel.sousCategories.collectAsStateWithLifecycle()
    val marques        by viewModel.marques.collectAsStateWithLifecycle()
    val suppliers       by viewModel.suppliers.collectAsStateWithLifecycle()
    var longPressProduct by remember { mutableStateOf<Product?>(null) }

    // Tapping a row's photo opens the viewer on that product's gallery rather than the product.
    // The gallery lives in its own table, so it has to be fetched for whichever product was
    // tapped; until it arrives the cover the row was already showing stands in for it.
    var viewerProduct by remember { mutableStateOf<Product?>(null) }
    val galleryImages by viewModel.productImages.collectAsStateWithLifecycle()
    LaunchedEffect(viewerProduct?.id) {
        viewerProduct?.let { viewModel.observeGalleryFor(it.id) }
    }

    val viewerOpen = viewerProduct != null
    LaunchedEffect(viewerOpen) { onFullScreenChange(viewerOpen) }
    // Leaving the screen with the flag still raised would strand the bottom nav hidden, since
    // nothing else here would ever lower it.
    DisposableEffect(Unit) { onDispose { onFullScreenChange(false) } }

    var showDeleteDialog by remember { mutableStateOf<Product?>(null) }
    var showScanner      by remember { mutableStateOf(false) }
    var showSortSheet    by remember { mutableStateOf(false) }

    // ── Filter sheet, local UI state only — the filters themselves live in the ViewModel ──
    var showFilterSheet       by remember { mutableStateOf(false) }
    val filterSheetState       = rememberModalBottomSheetState()

    var isInitialFilterCategoryEffect by remember { mutableStateOf(true) }
    LaunchedEffect(viewModel.filterCategoryId) {
        if (isInitialFilterCategoryEffect) {
            isInitialFilterCategoryEffect = false
        } else {
            viewModel.filterSousCategorieId = null
        }
    }

    if (showScanner) {
        BarcodeScannerScreen(
            onBarcodeScanned = { code -> viewModel.searchQuery = code; showScanner = false },
            onClose          = { showScanner = false }
        )
        return
    }

    val activeFilters = buildList {
        viewModel.filterCategoryId?.let { id ->
            categories.find { it.id == id }?.let {
                add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.common_label_category), it.name)) { viewModel.filterCategoryId = null })
            }
        }
        viewModel.filterSousCategorieId?.let { id ->
            sousCategories.find { it.id == id }?.let {
                add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.products_label_subcategory), it.name)) { viewModel.filterSousCategorieId = null })
            }
        }
        viewModel.filterMarqueId?.let { id ->
            marques.find { it.id == id }?.let {
                add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.common_label_brand), it.name)) { viewModel.filterMarqueId = null })
            }
        }
        viewModel.filterSupplierId?.let { id ->
            suppliers.find { it.id == id }?.let {
                add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.common_label_supplier), it.name)) { viewModel.filterSupplierId = null })
            }
        }
        viewModel.filterUnitType?.let { unit ->
            add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.products_filter_unit), stringResource(ProductUnit.labelRes(unit)))) { viewModel.filterUnitType = null })
        }
        viewModel.filterStockLevel?.let { level ->
            val label = when (level) {
                "in_stock"     -> stringResource(R.string.common_stock_in)
                "low_stock"    -> stringResource(R.string.common_stock_low)
                "out_of_stock" -> stringResource(R.string.common_stock_out)
                else           -> level
            }
            add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.products_filter_stock), label)) { viewModel.filterStockLevel = null })
        }
        if (viewModel.filterPriceMin.isNotBlank()) add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.products_filter_price_min), viewModel.filterPriceMin)) { viewModel.filterPriceMin = "" })
        if (viewModel.filterPriceMax.isNotBlank()) add(ActiveFilterEntry(stringResource(R.string.products_filter_chip, stringResource(R.string.products_filter_price_max), viewModel.filterPriceMax)) { viewModel.filterPriceMax = "" })
        if (viewModel.filterExpiringSoon) add(ActiveFilterEntry(stringResource(R.string.products_filter_expiring)) { viewModel.filterExpiringSoon = false })
    }
    val hasActiveFilters = activeFilters.isNotEmpty()

    showDeleteDialog?.let { product ->
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text(stringResource(R.string.products_delete_title)) },
            text  = { Text(stringResource(R.string.products_delete_body, product.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProduct(product.id)
                    showDeleteDialog = null
                }) { Text(stringResource(R.string.common_action_delete), color = DsColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = null }) { Text(stringResource(R.string.common_action_cancel)) }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    longPressProduct?.let { product ->
        AlertDialog(
            onDismissRequest = { longPressProduct = null },
            title = { Text(product.name, fontWeight = FontWeight.Bold) },
            confirmButton = {},
            dismissButton = {},
            shape = DsShapes.large,
            containerColor = DsColors.Surface,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DsShapes.medium)
                            .background(DsColors.PrimaryLight)
                            .clickable {
                                longPressProduct = null
                                license.runOrExplain { onEditProduct(product.id) }
                            }
                            .padding(14.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.common_action_edit), fontSize = DsTextSize.body, color = DsColors.Primary, fontWeight = FontWeight.Medium)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(DsShapes.medium)
                            .background(DsColors.DangerLight)
                            .clickable {
                                longPressProduct = null
                                license.runOrExplain { showDeleteDialog = product }
                            }
                            .padding(14.dp),
                        verticalAlignment     = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.common_action_delete), fontSize = DsTextSize.body, color = DsColors.Danger, fontWeight = FontWeight.Medium)
                    }
                }
            },
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    if (showSortSheet) {
        ProductSortSheet(
            selected  = viewModel.sortOption,
            onSelect  = { viewModel.sortOption = it },
            onDismiss = { showSortSheet = false }
        )
    }

    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState       = filterSheetState,
            containerColor   = DsColors.Surface
        ) {
            var filterCategoryExpanded      by remember { mutableStateOf(false) }
            var filterSousCategorieExpanded by remember { mutableStateOf(false) }
            var filterMarqueExpanded        by remember { mutableStateOf(false) }
            var filterSupplierExpanded      by remember { mutableStateOf(false) }
            var filterStockLevelExpanded    by remember { mutableStateOf(false) }

            Column(
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.common_label_filters_advanced), fontWeight = FontWeight.Bold, fontSize = DsTextSize.bodyLarge, color = DsColors.PrimaryDark)
                    IconButton(onClick = { showFilterSheet = false }) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_action_close), tint = DsColors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(DsSpacing.sm))

                Text(stringResource(R.string.common_label_category), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                ExposedDropdownMenuBox(
                    expanded         = filterCategoryExpanded,
                    onExpandedChange = { filterCategoryExpanded = it }
                ) {
                    OutlinedTextField(
                        value         = categories.find { it.id == viewModel.filterCategoryId }?.name ?: stringResource(R.string.products_all_categories),
                        onValueChange = {},
                        readOnly      = true,
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterCategoryExpanded) },
                        modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                        shape         = DsShapes.medium,
                        colors        = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                    ExposedDropdownMenu(expanded = filterCategoryExpanded, onDismissRequest = { filterCategoryExpanded = false }) {
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.products_all_categories), color = DsColors.TextSecondary) },
                            onClick = { viewModel.filterCategoryId = null; filterCategoryExpanded = false }
                        )
                        categories.forEach { category ->
                            DropdownMenuItem(
                                text    = { Text(category.name) },
                                onClick = { viewModel.filterCategoryId = category.id; filterCategoryExpanded = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                val sousCategorieEnabled = viewModel.filterCategoryId != null
                Text(
                    stringResource(R.string.products_label_subcategory),
                    fontSize = DsTextSize.bodySmall,
                    color    = if (sousCategorieEnabled) DsColors.TextSecondary else DsColors.TextSecondary.copy(alpha = 0.5f),
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                ExposedDropdownMenuBox(
                    expanded         = sousCategorieEnabled && filterSousCategorieExpanded,
                    onExpandedChange = { if (sousCategorieEnabled) filterSousCategorieExpanded = it }
                ) {
                    OutlinedTextField(
                        value         = sousCategories.find { it.id == viewModel.filterSousCategorieId }?.name ?: stringResource(R.string.products_all_subcategories),
                        onValueChange = {},
                        readOnly      = true,
                        enabled       = sousCategorieEnabled,
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterSousCategorieExpanded) },
                        modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                        shape         = DsShapes.medium,
                        colors        = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary,
                            disabledBorderColor  = DsColors.Border.copy(alpha = 0.5f),
                            disabledTextColor    = DsColors.TextSecondary.copy(alpha = 0.5f)
                        )
                    )
                    ExposedDropdownMenu(expanded = filterSousCategorieExpanded, onDismissRequest = { filterSousCategorieExpanded = false }) {
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.products_all_subcategories), color = DsColors.TextSecondary) },
                            onClick = { viewModel.filterSousCategorieId = null; filterSousCategorieExpanded = false }
                        )
                        sousCategories.filter { it.category_id == viewModel.filterCategoryId }.forEach { sousCategorie ->
                            DropdownMenuItem(
                                text    = { Text(sousCategorie.name) },
                                onClick = { viewModel.filterSousCategorieId = sousCategorie.id; filterSousCategorieExpanded = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.common_label_brand), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                ExposedDropdownMenuBox(
                    expanded         = filterMarqueExpanded,
                    onExpandedChange = { filterMarqueExpanded = it }
                ) {
                    OutlinedTextField(
                        value         = marques.find { it.id == viewModel.filterMarqueId }?.name ?: stringResource(R.string.products_all_brands),
                        onValueChange = {},
                        readOnly      = true,
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterMarqueExpanded) },
                        modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                        shape         = DsShapes.medium,
                        colors        = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                    ExposedDropdownMenu(expanded = filterMarqueExpanded, onDismissRequest = { filterMarqueExpanded = false }) {
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.products_all_brands), color = DsColors.TextSecondary) },
                            onClick = { viewModel.filterMarqueId = null; filterMarqueExpanded = false }
                        )
                        marques.forEach { marque ->
                            DropdownMenuItem(
                                text    = { Text(marque.name) },
                                onClick = { viewModel.filterMarqueId = marque.id; filterMarqueExpanded = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.common_label_supplier), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                ExposedDropdownMenuBox(
                    expanded         = filterSupplierExpanded,
                    onExpandedChange = { filterSupplierExpanded = it }
                ) {
                    OutlinedTextField(
                        value         = suppliers.find { it.id == viewModel.filterSupplierId }?.name ?: stringResource(R.string.common_all_suppliers),
                        onValueChange = {},
                        readOnly      = true,
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterSupplierExpanded) },
                        modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                        shape         = DsShapes.medium,
                        colors        = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                    ExposedDropdownMenu(expanded = filterSupplierExpanded, onDismissRequest = { filterSupplierExpanded = false }) {
                        DropdownMenuItem(
                            text    = { Text(stringResource(R.string.common_all_suppliers), color = DsColors.TextSecondary) },
                            onClick = { viewModel.filterSupplierId = null; filterSupplierExpanded = false }
                        )
                        suppliers.forEach { supplier ->
                            DropdownMenuItem(
                                text    = { Text(supplier.name) },
                                onClick = { viewModel.filterSupplierId = supplier.id; filterSupplierExpanded = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.products_form_storage_unit), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf<Pair<String?, String>>(null to stringResource(R.string.common_filter_all_f)) + ProductUnit.ALL.map { it to stringResource(ProductUnit.labelRes(it)) }).forEach { (value, label) ->
                        val active = viewModel.filterUnitType == value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(DsShapes.medium)
                                .background(if (active) DsColors.PrimaryDark else DsColors.Surface)
                                .border(1.dp, if (active) DsColors.PrimaryDark else DsColors.Border, DsShapes.medium)
                                .clickable { viewModel.filterUnitType = value }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize   = DsTextSize.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color      = if (active) Color.White else DsColors.TextPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.products_filter_stock_level), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                ExposedDropdownMenuBox(
                    expanded         = filterStockLevelExpanded,
                    onExpandedChange = { filterStockLevelExpanded = it }
                ) {
                    OutlinedTextField(
                        value = when (viewModel.filterStockLevel) {
                            "in_stock"     -> stringResource(R.string.common_stock_in)
                            "low_stock"    -> stringResource(R.string.common_stock_low)
                            "out_of_stock" -> stringResource(R.string.common_stock_out)
                            else           -> stringResource(R.string.common_filter_all)
                        },
                        onValueChange = {},
                        readOnly      = true,
                        trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = filterStockLevelExpanded) },
                        modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                        shape         = DsShapes.medium,
                        colors        = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                    ExposedDropdownMenu(expanded = filterStockLevelExpanded, onDismissRequest = { filterStockLevelExpanded = false }) {
                        listOf<Pair<String?, String>>(
                            null to stringResource(R.string.common_filter_all),
                            "in_stock" to stringResource(R.string.common_stock_in),
                            "low_stock" to stringResource(R.string.common_stock_low),
                            "out_of_stock" to stringResource(R.string.common_stock_out)
                        ).forEach { (value, label) ->
                            DropdownMenuItem(
                                text    = { Text(label) },
                                onClick = { viewModel.filterStockLevel = value; filterStockLevelExpanded = false }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Text(stringResource(R.string.products_filter_price_range), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value           = viewModel.filterPriceMin,
                        onValueChange   = { viewModel.filterPriceMin = westernNumber(it) },
                        placeholder     = { Text(stringResource(R.string.products_filter_min)) },
                        singleLine      = true,
                        modifier        = Modifier.weight(1f).fieldTouchBounds(),
                        shape           = DsShapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors          = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                    OutlinedTextField(
                        value           = viewModel.filterPriceMax,
                        onValueChange   = { viewModel.filterPriceMax = westernNumber(it) },
                        placeholder     = { Text(stringResource(R.string.products_filter_max)) },
                        singleLine      = true,
                        modifier        = Modifier.weight(1f).fieldTouchBounds(),
                        shape           = DsShapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors          = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )
                }
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Column {
                        Text(stringResource(R.string.products_filter_expiring), fontWeight = FontWeight.SemiBold, fontSize = DsTextSize.body, color = DsColors.TextPrimary)
                        Text(stringResource(R.string.products_filter_expiring_hint), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    }
                    Switch(
                        checked         = viewModel.filterExpiringSoon,
                        onCheckedChange = { viewModel.filterExpiringSoon = it },
                        colors          = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DsColors.Primary)
                    )
                }
                Spacer(Modifier.height(DsSpacing.lg))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick  = { viewModel.clearAllFilters(); showFilterSheet = false },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape    = DsShapes.medium,
                        colors   = ButtonDefaults.outlinedButtonColors(contentColor = DsColors.TextPrimary),
                        border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                    ) {
                        Text(stringResource(R.string.common_action_reset), fontSize = DsTextSize.body, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick  = { showFilterSheet = false },
                        modifier = Modifier.weight(1.4f).height(48.dp),
                        contentPadding = PaddingValues(horizontal = DsSpacing.md),
                        shape    = DsShapes.medium,
                        colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                    ) {
                        Text(stringResource(R.string.common_action_apply_count, productCount ?: 0), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DsColors.SurfaceMuted)
        ) {
            // The tab roots are the only screens with no back arrow, so the menu takes the
            // leading slot and the global controls take the trailing one.
            DsTopAppBar(
                title   = stringResource(R.string.nav_produits),
                licenseBanner = true,
                leading = onOpenMenu?.let { DsTopBarLeading.Menu(it) } ?: DsTopBarLeading.None,
                size    = DsTopBarSize.Large
            ) {
                DsTopBarRootActions(
                    onNotificationsClick = onNotificationsClick,
                    onProfileClick       = onProfileClick
                )
                DsTopBarOverflowMenu(stringResource(R.string.products_import_excel) to onImport)
            }

            ProductSearchField(
                viewModel = viewModel,
                onScan    = { showScanner = true },
                modifier  = Modifier.padding(horizontal = DsSpacing.lg)
            )

            Spacer(Modifier.height(8.dp))

            ProductListControls(
                count         = productCount,
                isGrid        = viewModel.isGridView,
                onGridChange  = { viewModel.isGridView = it },
                sortActive    = viewModel.sortOption != SortOption.NAME_ASC,
                onSort        = { showSortSheet = true },
                filtersActive = hasActiveFilters,
                onFilters     = { showFilterSheet = true }
            )

            if (hasActiveFilters) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    items(activeFilters) { entry ->
                        Row(
                            modifier = Modifier
                                .clip(DsShapes.pill)
                                .background(DsColors.PrimaryLight)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(entry.label, fontSize = DsTextSize.bodySmall, color = DsColors.Primary)
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Default.Close,
                                contentDescription = stringResource(R.string.common_action_remove),
                                tint = DsColors.Primary,
                                modifier = Modifier.size(14.dp).clickable { entry.onClear() }
                            )
                        }
                    }
                    item {
                        Box(
                            modifier = Modifier
                                .clip(DsShapes.pill)
                                .clickable { viewModel.clearAllFilters() }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(stringResource(R.string.common_action_clear_all), fontSize = DsTextSize.bodySmall, color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val refresh = pagedProducts.loadState.refresh
            if (pagedProducts.itemCount == 0 && refresh is LoadState.Loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DsColors.Primary)
                }
            } else if (pagedProducts.itemCount == 0 && refresh is LoadState.Error) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(text = refresh.error.message ?: stringResource(R.string.common_load_error), color = DsColors.Danger)
                }
            } else if (pagedProducts.itemCount == 0) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    // The hint only when there is really nothing yet, not when a search or filter found nothing
                    com.distrigo.app.ui.common.EmptyState(
                        illustration = R.drawable.empty_produits,
                        title        = stringResource(R.string.common_no_product_found),
                        hint         = stringResource(R.string.empty_hint_produits).takeIf { viewModel.searchQuery.isBlank() && !hasActiveFilters },
                    )
                }
            } else {
                // Remembered: itemKey makes a new function each call, and a new key function rebuilds the
                // list's items, sending every row on screen through composition again.
                val productKey = remember(pagedProducts) { pagedProducts.itemKey { it.id } }
                if (!viewModel.isGridView) {
                    val listState = rememberLazyListState()
                    ScrollToTopBox(listState, Modifier.fillMaxSize(), ScrollTopClearance.BottomBar) {
                    LazyColumn(
                        state          = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DsSpacing.fabBottomClearance + 56.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(count = pagedProducts.itemCount, key = productKey) { index ->
                            val product = pagedProducts[index] ?: return@items
                            ProductCard(product = product,
                                onClick = { onProductClick(product.id) },
                                onImageClick = {
                                    // A product with no photo has no gallery to show, so its
                                    // placeholder behaves like the rest of the card.
                                    if (product.image_uri.isNullOrBlank()) onProductClick(product.id)
                                    else viewerProduct = product
                                },
                                onLongClick = { longPressProduct = product }
                            )
                        }
                    }
                    }
                } else {
                    val gridState = rememberLazyGridState()
                    ScrollToTopBox(gridState, Modifier.fillMaxSize(), ScrollTopClearance.BottomBar) {
                    LazyVerticalGrid(
                        state               = gridState,
                        columns             = GridCells.Fixed(2),
                        contentPadding      = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DsSpacing.fabBottomClearance + 56.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(count = pagedProducts.itemCount, key = productKey) { index ->
                            val product = pagedProducts[index] ?: return@items
                            ProductGridCard(product = product,
                                onClick = { onProductClick(product.id) },
                                onImageClick = {
                                    if (product.image_uri.isNullOrBlank()) onProductClick(product.id)
                                    else viewerProduct = product
                                },
                                onLongClick = { longPressProduct = product })
                        }
                    }
                    }
                }
            }
        }

        DsFab(
            contentDescription = stringResource(R.string.products_cd_add),
            onClick            = { onAddProduct() },
            modifier           = Modifier.align(Alignment.BottomEnd).padding(end = DsSpacing.lg, bottom = DsSpacing.fabBottomClearance)
        )

        // Last sibling in the Box: siblings stack in emission order, so the viewer has to be
        // emitted after the list and the FAB to draw over them.
        viewerProduct?.let { product ->
            val gallery = galleryImages
                .filter { it.productId == product.id }
                .ifEmpty {
                    // The gallery is one Room emission away. Standing the cover in for it means
                    // the viewer opens on the picture that was tapped instead of on a blank
                    // frame, and the real gallery replaces it as soon as it lands.
                    listOfNotNull(
                        product.image_uri
                            ?.takeIf { it.isNotBlank() }
                            ?.let { ProductImage(id = 0, productId = product.id, ref = it, position = 0) }
                    )
                }
            if (gallery.isNotEmpty()) {
                ProductImageViewer(
                    images       = gallery,
                    initialIndex = 0,
                    onClose      = { viewerProduct = null }
                )
            }
        }
    }
}

/**
 * Produits' search box, and the scanner beside it. The one place that reads what is typed: the list
 * follows the search through the ViewModel once typing pauses, so a key redraws this box and not the
 * whole screen (UI fluidity audit, Step 7).
 */
@Composable
private fun ProductSearchField(viewModel: ProductViewModel, onScan: () -> Unit, modifier: Modifier) {
    DsCompactSearchField(
        value         = viewModel.searchQuery,
        onValueChange = { viewModel.searchQuery = it },
        placeholder   = stringResource(R.string.common_search_product),
        modifier      = modifier
    ) {
        DsCompactSearchAction(
            icon               = Icons.Default.QrCodeScanner,
            contentDescription = stringResource(R.string.common_cd_scan_barcode),
            tint               = DsColors.PrimaryDark,
            onClick            = onScan
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProductCard(
    product: Product,
    onClick: () -> Unit,
    onImageClick: () -> Unit = onClick,
    onLongClick : () -> Unit = {},
    stock       : Double  = product.stock,
    lowStock    : Boolean = product.stock < product.min_stock,
    /** Said before the quantity on the right — "max" when it is what may be returned, not a stock. */
    stockPrefix : String? = null,
    /** A small grey line under the price, when there is one — e.g. what an inventory count does not see. */
    footnote    : String? = null,
) {
    val isLow = lowStock

    Card(
        modifier  = Modifier.fillMaxWidth().combinedClickable(
            onClick     = { onClick() },
            onLongClick = { onLongClick() }
        ),
        shape     = DsShapes.large,
        colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border    = androidx.compose.foundation.BorderStroke(1.dp, if (isLow) DsColors.DangerLight else DsColors.Border)
    ) {
        // The start padding is 8.dp rather than 14.dp because the photo's touch target below is
        // 48.dp around a 36.dp image, which puts 6.dp of slack on each side of it. Taking that
        // 6.dp back here, and another 6.dp off the spacer after it, leaves the image and the text
        // on exactly the pixels they were on when the target was 36.dp.
        Row(
            modifier = Modifier.padding(start = 8.dp, top = 14.dp, end = 14.dp, bottom = if (footnote != null) 2.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 48.dp of touch around 36.dp of picture. The visible square is the inner Box; this
            // outer one is invisible and exists only so the target clears the 48.dp minimum —
            // a 36.dp target is small enough to miss, and missing it opens the product instead,
            // which is the wrong screen and costs a trip back.
            Box(
                modifier         = Modifier
                    .size(48.dp)
                    // Nested inside the card's own click: a child sees the event first, so a tap
                    // here opens the photo and a tap anywhere else on the row opens the product.
                    // combinedClickable rather than clickable, so the long press that opens the
                    // row's menu still works when it lands on the thumbnail.
                    .combinedClickable(
                        onClick     = { onImageClick() },
                        onLongClick = { onLongClick() }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier         = Modifier
                        .size(36.dp)
                        .clip(DsShapes.small)
                        .background(DsColors.PrimaryLight),
                    contentAlignment = Alignment.Center
                ) {
                    EntityImage(
                        ref                = product.image_uri,
                        contentDescription = null,
                        modifier           = Modifier.fillMaxSize()
                    ) {
                        Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
            Spacer(Modifier.width(6.dp))

            Column(modifier = Modifier.weight(1f)) {
                // ── السطر 1 : الاسم لوحده ──
                Text(
                    product.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize   = DsTextSize.bodySmall,
                    color      = DsColors.TextPrimary,
                    maxLines   = 1,
                    overflow   = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(3.dp))

                // ── السطر 2 : Catégorie · Fournisseur ──
                Text(
                    "${product.category_name ?: "—"} · ${product.supplier_name ?: "—"}",
                    fontSize = DsTextSize.caption,
                    color    = DsColors.TextSecondary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(4.dp))

                // ── السطر 3 : Prix ──
                Text(
                    LocalMoneyFormatter.current.da(product.selling_price),
                    fontWeight = FontWeight.Bold,
                    fontSize   = DsTextSize.body,
                    color      = DsColors.PrimaryDark
                )
            }

            Spacer(Modifier.width(8.dp))

            // ── Stock : عمود منفصل على اليمين ──
            Text(
                listOfNotNull(stockPrefix, quantityText(stock, product.unit_type).asString()).joinToString(" "),
                fontSize   = DsTextSize.caption,
                fontWeight = if (isLow) FontWeight.SemiBold else FontWeight.Medium,
                color      = if (isLow) DsColors.Danger else DsColors.TextSecondary,
                textAlign  = layoutEnd(),
                maxLines   = 1,
                softWrap   = false
            )

            Spacer(Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForwardIos, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(16.dp))
        }

        // Under the whole row, where the stock column does not cut it short; lined up with the name (8 + 48 + 6).
        if (footnote != null) {
            Text(
                footnote,
                fontSize = DsTextSize.caption,
                color    = DsColors.TextTertiary,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 62.dp, end = 14.dp, bottom = 12.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProductGridCard(
    product: Product,
    onClick: () -> Unit,
    onImageClick: () -> Unit = onClick,
    /** Produits' and Stock Camion's menu, as a long press on their rows opens it; none in a picker. */
    onLongClick : (() -> Unit)? = null,
    stock       : Double  = product.stock,
    lowStock    : Boolean = product.stock < product.min_stock,
    // ── A form picker's (docs/product_grid_plan.md); left out, the card is Produits' and Stock Camion's as it always was ──
    /** The price shown: the sale price, Achats' purchase price, or none (Chargements). */
    price       : Double? = product.selling_price,
    /**
     * The stock lines the picker's list row shows (« Dépôt : 12 », « Camion : 3 »…), in place of [stock]. The category
     * then moves under the name, where it cannot crowd them.
     */
    stockInfo   : (@Composable ColumnScope.() -> Unit)? = null,
    /** In the document's selection: the list row's blue border. */
    selected    : Boolean = false,
    /** Whether a tap does anything: a card already in the selection, or that stock rules out, does not (G-D5). */
    enabled     : Boolean = true,
    /** The list row's add / ✓ button, on the photo's bottom corner. */
    action      : (@Composable () -> Unit)? = null,
) {
    val isLow = lowStock

    Card(
        // A long press was not passed on here, so Produits' grid opened no menu (fixed 2026-12-05, owner)
        modifier  = Modifier.fillMaxWidth().combinedClickable(enabled = enabled, onLongClick = onLongClick, onClick = onClick),
        shape     = DsShapes.large,
        colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border    = androidx.compose.foundation.BorderStroke(
            1.dp,
            when {
                selected -> DsColors.Primary
                isLow    -> DsColors.DangerLight
                else     -> DsColors.Border
            }
        )
    ) {
        Column {
            // ── Image ──
            // White like the card, so the margins Fit leaves beside a tall or wide photo disappear into it and
            // the product reads large; Fit, so packaging is never cut where its name is.
            Box(
                modifier         = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(DsColors.Surface)
                    // Only this panel opens the photo. The name, the price and every other part
                    // of the card fall through to the card's own click and open the product. A long
                    // press here opens the menu too, as on the row's thumbnail.
                    .combinedClickable(enabled = enabled, onLongClick = onLongClick, onClick = onImageClick),
                contentAlignment = Alignment.Center
            ) {
                EntityImage(
                    ref                = product.image_uri,
                    contentDescription = null,
                    modifier           = Modifier.fillMaxSize().padding(4.dp),
                    contentScale       = androidx.compose.ui.layout.ContentScale.Fit
                ) {
                    Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = DsColors.Primary.copy(alpha = 0.5f), modifier = Modifier.size(32.dp))
                }
                // Stock badge
                if (isLow) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .clip(DsShapes.small)
                            .background(DsColors.Danger)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("!", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                if (action != null) {
                    Box(modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)) { action() }
                }
            }

            // ── Info ──
            Column(modifier = Modifier.padding(10.dp)) {
                Text(product.name, fontWeight = FontWeight.SemiBold, fontSize = DsTextSize.bodySmall, color = DsColors.TextPrimary, maxLines = 2)
                if (stockInfo != null) {
                    Text(
                        text     = product.category_name ?: "—",
                        fontSize = 10.sp,
                        color    = DsColors.TextSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
                if (price != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(LocalMoneyFormatter.current.da(price), fontWeight = FontWeight.Bold, fontSize = DsTextSize.body, color = DsColors.PrimaryDark)
                }
                Spacer(Modifier.height(4.dp))
                if (stockInfo != null) {
                    stockInfo()
                } else Row(
                    modifier              = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    Text(
                        text       = quantityText(stock, product.unit_type).asString(),
                        fontSize   = DsTextSize.caption,
                        fontWeight = if (isLow) FontWeight.SemiBold else FontWeight.Normal,
                        color      = if (isLow) DsColors.Danger else DsColors.TextSecondary
                    )
                    Text(
                        text     = product.category_name ?: "—",
                        fontSize = 10.sp,
                        color    = DsColors.TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * The count, the list/grid toggle, "Trier" and "Filtres" — Produits' controls row, shared with
 * Stock Camion so the two lists are driven the same way. Sort and filters turn blue while they
 * change anything; the filters also carry a dot.
 */
@Composable
internal fun ProductListControls(
    count         : Int?,
    isGrid        : Boolean,
    onGridChange  : (Boolean) -> Unit,
    sortActive    : Boolean,
    onSort        : () -> Unit,
    filtersActive : Boolean,
    onFilters     : () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = DsSpacing.lg),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(count?.let { pluralStringResource(R.plurals.common_products_count, it, it) } ?: stringResource(R.string.common_products_count_short, "…"), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        // As tall as its chips, which the list / grid switch then fills: the switch is « Filtres »' height (owner, 2026-12-05)
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
            ListGridToggle(isGrid = isGrid, onGridChange = onGridChange)

            ListSortChip(active = sortActive, onClick = onSort)

            Box {
                Box(
                    modifier = Modifier
                        .clip(DsShapes.medium)
                        .background(DsColors.Surface)
                        .border(1.dp, DsColors.Border, DsShapes.medium)
                        .clickable { onFilters() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.FilterList,
                            contentDescription = stringResource(R.string.common_label_filters),
                            tint = if (filtersActive) DsColors.Primary else DsColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.common_label_filters),
                            fontSize = DsTextSize.caption,
                            color = if (filtersActive) DsColors.Primary else DsColors.TextSecondary
                        )
                    }
                }
                if (filtersActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(DsColors.Primary)
                    )
                }
            }
        }
    }
}

/** "Trier par" for products — see SortOptionsSheet. */
@Composable
internal fun ProductSortSheet(
    selected  : SortOption,
    onSelect  : (SortOption) -> Unit,
    onDismiss : () -> Unit,
) = SortOptionsSheet(SortOption.entries, selected, { stringResource(it.label) }, onSelect, onDismiss)
