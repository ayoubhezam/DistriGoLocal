package com.distrigo.app.ui.tournees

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
 * A product on a van sale's step 02 grid (docs/product_grid_plan.md): the list row's figures — the sale price and what
 * the camion carries — and its + / ✓. A tap on the card adds the product, as its + does (G-D5); once it is in the sale a
 * tap does nothing, and only the ✓ takes it back out.
 */
@Composable
internal fun TourneeSaleGridCard(product: Product, inCart: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    ProductGridCard(
        product   = product,
        onClick   = onAdd,
        lowStock  = false,
        stockInfo = {
            Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        },
        selected  = inCart,
        enabled   = !inCart,
        action    = { PickerCartButton(inCart = inCart, onAdd = onAdd, onRemove = onRemove) },
    )
}
