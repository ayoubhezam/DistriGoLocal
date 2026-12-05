package com.distrigo.app.ui.purchases

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.common.PickerCartButton
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.products.ProductGridCard

/**
 * A product on a bon's step 02 grid (docs/product_grid_plan.md): the list row's figures — the purchase price, the stock,
 * red with Produits' « ! » below its minimum — and its + / ✓. A tap on the card adds the product as its + does (G-D5),
 * at the supplier's last price; once it is on the bon a tap does nothing, and only the ✓ takes it back out.
 */
@Composable
internal fun PurchaseGridCard(product: Product, inCart: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    val low = product.stock < product.min_stock
    ProductGridCard(
        product   = product,
        onClick   = onAdd,
        lowStock  = low,
        price     = product.purchase_price,
        stockInfo = {
            Text(
                stringResource(R.string.purchases_stock_line, quantityText(product.stock, product.unit_type).asString()),
                fontSize = DsTextSize.caption,
                color    = if (low) DsColors.Danger else DsColors.TextSecondary
            )
        },
        selected  = inCart,
        enabled   = !inCart,
        action    = { PickerCartButton(inCart = inCart, onAdd = onAdd, onRemove = onRemove) },
    )
}
