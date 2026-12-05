package com.distrigo.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing

// The form pickers' grid (docs/product_grid_plan.md): Produits' two columns of ProductGridCard, over a picker's own paged
// products, and the + / ✓ button its list rows and its cards share.

/**
 * A picker's [products] as Produits' grid: two columns, its gaps. [card] draws one product — the picker's own card, a
 * ProductGridCard with its figures and its + / ✓. Grey cards stand in while the first page is on its way, as grey rows
 * do in the list, so that loading never looks like an empty catalogue.
 */
@Composable
internal fun ProductPickerGrid(
    products       : LazyPagingItems<Product>,
    state          : LazyGridState,
    contentPadding : PaddingValues,
    modifier       : Modifier = Modifier,
    key            : (Product) -> Any = { it.id },
    /** Across the grid when the list is loaded and empty — Achats' « no product matches », as its list says it. */
    whenEmpty      : (@Composable () -> Unit)? = null,
    card           : @Composable (Product) -> Unit,
) {
    // Remembered: itemKey makes a new function each call, and a new key function rebuilds the items on screen.
    val itemKey = remember(products) { products.itemKey(key) }
    LazyVerticalGrid(
        state                 = state,
        columns               = GridCells.Fixed(2),
        modifier              = modifier,
        contentPadding        = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm),
        verticalArrangement   = Arrangement.spacedBy(DsSpacing.sm),
    ) {
        if (products.itemCount == 0 && products.loadState.refresh is LoadState.Loading) {
            items(4) { ProductGridCardSkeleton() }
        }
        items(count = products.itemCount, key = itemKey) { index ->
            val product = products[index] ?: return@items
            card(product)
        }
        if (whenEmpty != null && products.itemCount == 0 && products.loadState.refresh is LoadState.NotLoading) {
            item(key = "when-empty", span = { GridItemSpan(maxLineSpan) }) { whenEmpty() }
        }
    }
}

/**
 * A picker's list / grid switch, in its search box beside the scanner (docs/product_grid_plan.md §5, the owner's choice B,
 * 2026-12-05): the count row keeps its room for the count. As tall as the pickers' « Filtres » chip.
 */
@Composable
internal fun PickerViewSwitch(isGrid: Boolean, onGridChange: (Boolean) -> Unit) {
    Box(Modifier.height(Step2ChipHeight)) { ListGridToggle(isGrid = isGrid, onGridChange = onGridChange) }
}

/**
 * A picker's switch to [toGrid], keeping the place: the product at the top of the list is at the top of the grid, and
 * back. Each view keeps its own scroll state, so the one about to show is moved before it is drawn.
 */
internal fun keepPlace(toGrid: Boolean, list: LazyListState, grid: LazyGridState) {
    if (toGrid) grid.requestScrollToItem(list.firstVisibleItemIndex)
    else list.requestScrollToItem(grid.firstVisibleItemIndex)
}

/** A grid card's shape in grey: the photo's panel, the name, the price, a stock line. */
@Composable
private fun ProductGridCardSkeleton() {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.Surface)
            .border(1.dp, DsColors.Border, DsShapes.large)
    ) {
        Box(Modifier.fillMaxWidth().height(140.dp).padding(DsSpacing.md).clip(DsShapes.medium).background(DsColors.SurfaceSunken))
        Column(Modifier.padding(10.dp)) {
            Box(Modifier.fillMaxWidth(0.8f).height(12.dp).clip(DsShapes.pill).background(DsColors.SurfaceSunken))
            Spacer(Modifier.height(DsSpacing.sm))
            Box(Modifier.fillMaxWidth(0.5f).height(14.dp).clip(DsShapes.pill).background(DsColors.SurfaceSunken))
            Spacer(Modifier.height(DsSpacing.sm))
            Box(Modifier.fillMaxWidth(0.6f).height(10.dp).clip(DsShapes.pill).background(DsColors.SurfaceSunken))
        }
    }
}

/**
 * A picker's + / ✓, the same on its list rows and on its grid cards: + puts the product in the selection, ✓ takes it back
 * out. [enabled] false is a product stock rules out: a grey +.
 */
@Composable
internal fun PickerCartButton(inCart: Boolean, onAdd: () -> Unit, onRemove: () -> Unit, enabled: Boolean = true) {
    if (!inCart) {
        IconButton(
            onClick  = onAdd,
            enabled  = enabled,
            modifier = Modifier.size(40.dp).clip(DsShapes.medium)
                .background(if (enabled) DsColors.PrimaryDark else DsColors.SurfaceSunken)
        ) {
            Icon(
                Icons.Default.AddShoppingCart,
                contentDescription = stringResource(if (enabled) R.string.common_cd_add_to_cart else R.string.common_stock_out),
                tint     = if (enabled) Color.White else DsColors.TextTertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    } else {
        IconButton(
            onClick  = onRemove,
            modifier = Modifier.size(40.dp).clip(DsShapes.medium).background(DsColors.SuccessLight)
        ) {
            Icon(Icons.Default.Check, contentDescription = stringResource(R.string.common_cd_added), tint = DsColors.Success, modifier = Modifier.size(20.dp))
        }
    }
}
