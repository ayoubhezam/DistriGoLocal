package com.distrigo.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.distrigo.app.core.format.MoneyFormatter
import com.distrigo.app.data.model.Category
import com.distrigo.app.data.model.Marque
import com.distrigo.app.data.model.ProductUnit
import com.distrigo.app.data.model.SousCategorie
import com.distrigo.app.data.model.Supplier
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.purchases.ProductListFilters
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.border
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource

// Step 02's filtering controls, shared by Achats, Dépôt Vente and Tournée Vente so the three read as
// one tool: the count / Filtres row, and a removable chip per criterion applied.

/** Height shared by the chips of Step 02's count / Filtres (/ Nouveau produit) row. */
internal val Step2ChipHeight = 32.dp

/**
 * One chip of Step 02's count / Filtres / Nouveau produit row.
 *
 * All three are drawn by this one function so they cannot drift apart: one height, one corner, one
 * padding, one icon size, one type size. What tells them apart is colour alone — the count is
 * information, Filtres is a control, Nouveau produit is the action.
 */
@Composable
internal fun Step2Chip(
    icon      : ImageVector,
    label     : String,
    container : Color,
    content   : Color,
    modifier  : Modifier = Modifier,
    dot       : Boolean = false,
    onClick   : (() -> Unit)? = null
) {
    Box(modifier = modifier) {
    Row(
        modifier = Modifier
            .height(Step2ChipHeight)
            .clip(DsShapes.medium)
            .background(container)
            // A white chip is a control (« Filtres »): the hairline frames it, as every control. The count
            // and the action keep their own fills.
            .let { if (container == DsColors.Surface) it.border(1.dp, DsColors.Border, DsShapes.medium) else it }
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = DsSpacing.sm),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        Text(
            label,
            fontSize   = DsTextSize.caption,
            fontWeight = FontWeight.SemiBold,
            color      = content,
            maxLines   = 1,
            overflow   = TextOverflow.Ellipsis
        )
    }
    // The same 6dp dot the Produits "Filtres" button shows while a filter is on. Overlaid in the
    // corner rather than placed in the row, so switching it on does not widen the chip.
    if (dot) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 5.dp, end = 5.dp)
                .size(6.dp)
                .clip(DsShapes.pill)
                .background(DsColors.Primary)
        )
    }
    }
}

/**
 * The count and the "Filtres" button, as Achats has always laid them out. The count takes whatever
 * width the buttons leave and is the one that ellipsizes; [trailing] is room for a further action
 * (Achats' "Nouveau produit").
 */
@Composable
internal fun ProductCountAndFilters(
    count         : Int?,
    filtersActive : Boolean,
    /** Null where the list has no filters (Chargements): no « Filtres » chip. */
    onOpenFilters : (() -> Unit)?,
    modifier      : Modifier = Modifier,
    /** What the count is of — "produit(s)", or the inventory's "à inventorier". */
    countLabel    : String? = null,
    /** The list / grid switch, before « Filtres », for a picker that has both views (docs/product_grid_plan.md); null, none. */
    isGrid        : Boolean? = null,
    onGridChange  : (Boolean) -> Unit = {},
    trailing      : @Composable () -> Unit = {},
) {
    Row(
        // As tall as its chips, which the list / grid switch then fills
        modifier          = modifier.fillMaxWidth().padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Step2Chip(
                icon      = Icons.Default.Inventory2,
                label     = countLabel?.let { "${count?.toString() ?: "…"} $it" }
                    ?: count?.let { pluralStringResource(R.plurals.common_products_count, it, it) } ?: stringResource(R.string.common_products_count_short, "…"),
                container = DsColors.SurfaceSunken,
                content   = DsColors.TextSecondary
            )
        }
        Spacer(Modifier.width(DsSpacing.sm))
        if (isGrid != null) {
            ListGridToggle(isGrid = isGrid, onGridChange = onGridChange)
        }
        if (isGrid != null && onOpenFilters != null) Spacer(Modifier.width(DsSpacing.sm))
        if (onOpenFilters != null) Step2Chip(
            icon      = Icons.Default.FilterList,
            label     = stringResource(R.string.common_label_filters),
            // Blue with a dot once it narrows anything, as the Produits button is. Not "Filtres · 2":
            // a count in the label widens the chip the moment a filter is set and squeezes the
            // product count beside it into an ellipsis — the one figure a user filters in order to
            // read. The chips below already say exactly what is applied.
            container = DsColors.Surface,
            content   = if (filtersActive) DsColors.Primary else DsColors.TextSecondary,
            dot       = filtersActive,
            onClick   = onOpenFilters
        )
        trailing()
    }
}

/** One removable chip per active criterion, each carrying the filters without it. */
internal fun productFilterChips(
    res            : android.content.res.Resources,
    filters        : ProductListFilters,
    categories     : List<Category>,
    sousCategories : List<SousCategorie>,
    marques        : List<Marque>,
    suppliers      : List<Supplier>,
    priceLabel     : String,
    money          : MoneyFormatter,
): List<Pair<String, ProductListFilters>> = buildList {
    filters.categoryId?.let { id ->
        add(res.getString(R.string.common_chip_category, categories.find { it.id == id }?.name ?: "—") to filters.copy(categoryId = null, sousCategorieId = null))
    }
    filters.sousCategorieId?.let { id ->
        add(res.getString(R.string.common_chip_subcategory, sousCategories.find { it.id == id }?.name ?: "—") to filters.copy(sousCategorieId = null))
    }
    filters.marqueId?.let { id ->
        add(res.getString(R.string.common_chip_brand, marques.find { it.id == id }?.name ?: "—") to filters.copy(marqueId = null))
    }
    filters.supplierId?.let { id ->
        add(res.getString(R.string.common_chip_supplier, suppliers.find { it.id == id }?.name ?: "—") to filters.copy(supplierId = null))
    }
    filters.unitType?.let { unit ->
        add(res.getString(ProductUnit.labelRes(unit)) to filters.copy(unitType = null))
    }
    filters.stockLevel?.let { level ->
        val label = when (level) {
            "in_stock"  -> res.getString(R.string.common_stock_in)
            "low_stock" -> res.getString(R.string.common_stock_low)
            else        -> res.getString(R.string.common_stock_out)
        }
        add(label to filters.copy(stockLevel = null))
    }
    val priceMin = filters.priceMin.toDoubleOrNull()
    val priceMax = filters.priceMax.toDoubleOrNull()
    if (priceMin != null || priceMax != null) {
        val range = when {
            priceMin != null && priceMax != null -> "${money.amount(priceMin)}–${money.da(priceMax)}"
            priceMin != null                     -> "≥ ${money.da(priceMin)}"
            else                                 -> "≤ ${money.da(priceMax!!)}"
        }
add(res.getString(R.string.common_chip_value, priceLabel, range) to filters.copy(priceMin = "", priceMax = ""))
    }
if (filters.expiringSoon) add(res.getString(R.string.common_chip_expiring_soon) to filters.copy(expiringSoon = false))
}

/** What is narrowing the list, each removable on its own — the whole chip is the target, not a 14dp cross. */
@Composable
internal fun ActiveProductFilterChips(
    chips    : List<Pair<String, ProductListFilters>>,
    onChange : (ProductListFilters) -> Unit,
) {
    if (chips.isEmpty()) return
    // A chip added before the first one shown would otherwise leave the row anchored on the old
    // first chip, cutting the new one off at the left edge: every change starts the row over.
    val rowState = rememberLazyListState()
    LaunchedEffect(chips.map { it.first }) { rowState.scrollToItem(0) }
    LazyRow(
        state                 = rowState,
        contentPadding        = PaddingValues(horizontal = DsSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
        modifier              = Modifier.padding(bottom = DsSpacing.sm)
    ) {
        items(chips, key = { it.first }) { (label, withoutIt) ->
            Row(
                modifier = Modifier
                    .height(Step2ChipHeight)
                    .clip(DsShapes.pill)
                    .background(DsColors.PrimaryLight)
                    .clickable { onChange(withoutIt) }
                    .padding(horizontal = DsSpacing.md),
                verticalAlignment     = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DsSpacing.xs)
            ) {
                Text(label, fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = DsColors.Primary, maxLines = 1)
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_action_remove), tint = DsColors.Primary, modifier = Modifier.size(14.dp))
            }
        }
        item(key = "clear-all") {
            Box(
                modifier = Modifier
                    .height(Step2ChipHeight)
                    .clip(DsShapes.pill)
                    .clickable { onChange(ProductListFilters()) }
                    .padding(horizontal = DsSpacing.md),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.common_action_clear_all), fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = DsColors.Primary)
            }
        }
    }
}

/**
 * The list / grid switch: Produits' and Stock Camion's, and the form pickers' (docs/product_grid_plan.md). The view shown
 * is the half filled dark blue.
 *
 * As tall as the « Filtres » chip beside it (owner, 2026-12-05): it fills its row's height, and its row is as tall as its
 * tallest chip (`Modifier.height(IntrinsicSize.Min)` on the row), which the switch's own icons never exceed.
 */
@Composable
internal fun ListGridToggle(isGrid: Boolean, onGridChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxHeight()
            .clip(DsShapes.medium)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.medium)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ListGridHalf(Icons.AutoMirrored.Filled.ViewList, stringResource(R.string.products_cd_view_list), shown = !isGrid) { onGridChange(false) }
        ListGridHalf(Icons.Default.GridView, stringResource(R.string.products_cd_view_grid), shown = isGrid) { onGridChange(true) }
    }
}

@Composable
private fun ListGridHalf(icon: ImageVector, label: String, shown: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .clip(DsShapes.small)
            .background(if (shown) DsColors.PrimaryDark else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        // The chips' icon size, so the switch reads as one of them
        Icon(icon, contentDescription = label, tint = if (shown) Color.White else DsColors.TextSecondary, modifier = Modifier.size(16.dp))
    }
}
