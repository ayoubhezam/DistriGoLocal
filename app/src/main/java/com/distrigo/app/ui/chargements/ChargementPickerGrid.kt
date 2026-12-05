package com.distrigo.app.ui.chargements

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.products.ProductGridCard

/**
 * The chargement step's « + Ajouter » / « ✓ Ajouté », the same on its list rows and on its grid cards
 * (docs/product_grid_plan.md): Ajouter puts the product in the selection, Ajouté takes it back out.
 */
@Composable
internal fun ChargementPickButton(inCart: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    if (!inCart) {
        Button(
            onClick        = onAdd,
            shape          = DsShapes.small,
            colors         = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = Color.White),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.common_action_add), fontSize = DsTextSize.caption)
        }
    } else {
        Box(
            modifier = Modifier
                .clip(DsShapes.pill)
                .background(DsColors.SuccessLight)
                .clickable(onClick = onRemove)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.Success, modifier = Modifier.size(13.dp))
                Text(stringResource(R.string.common_cd_added), fontSize = DsTextSize.caption, color = DsColors.Success, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * A product on the chargement step's grid (docs/product_grid_plan.md): the list row's figures — the dépôt's stock and the
 * camion's, no price — and its Ajouter / Ajouté. A tap on the card adds the product as Ajouter does (G-D5); once it is in
 * the selection a tap does nothing, and only Ajouté takes it back out.
 */
@Composable
internal fun ChargementGridCard(product: Product, inCart: Boolean, onAdd: () -> Unit, onRemove: () -> Unit) {
    ProductGridCard(
        product   = product,
        onClick   = onAdd,
        lowStock  = false,
        price     = null,
        stockInfo = {
            Text(stringResource(R.string.ventes_stock_depot, formatQty(product.stock - product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
            Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        },
        selected  = inCart,
        enabled   = !inCart,
        action    = { ChargementPickButton(inCart = inCart, onAdd = onAdd, onRemove = onRemove) },
    )
}
