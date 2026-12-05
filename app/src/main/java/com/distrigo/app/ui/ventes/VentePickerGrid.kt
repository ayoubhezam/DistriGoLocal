package com.distrigo.app.ui.ventes

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.common.PickerCartButton
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.products.ProductGridCard

/**
 * A product on a dépôt sale's step 02 grid (docs/product_grid_plan.md): the list row's figures — the sale price, the
 * dépôt's stock and the camion's — and its + / ✓. A tap on the card adds the product, as its + does (G-D5); once it is in
 * the sale, or when strict stock leaves the dépôt [depotEmpty], a tap does nothing, and only the ✓ takes it back out.
 */
@Composable
internal fun DepotSaleGridCard(product: Product, inCart: Boolean, depotEmpty: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    // « Rupture » while it could still be added, as the row says it
    val out = depotEmpty && !inCart
    ProductGridCard(
        product   = product,
        onClick   = onAdd,
        lowStock  = false,
        stockInfo = {
            Text(
                stringResource(if (out) R.string.ventes_stock_depot_out else R.string.ventes_stock_depot, formatQty(product.stock - product.camion_stock)),
                fontSize = DsTextSize.caption,
                color    = if (out) DsColors.Danger else DsColors.TextSecondary
            )
            Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        },
        selected  = inCart,
        enabled   = !inCart && !depotEmpty,
        action    = { PickerCartButton(inCart = inCart, onAdd = onAdd, onRemove = onRemove, enabled = !depotEmpty) },
    )
}
