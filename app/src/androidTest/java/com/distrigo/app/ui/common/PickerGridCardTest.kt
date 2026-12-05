package com.distrigo.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.chargements.ChargementGridCard
import com.distrigo.app.ui.products.ProductGridCard
import com.distrigo.app.ui.purchases.PurchaseGridCard
import com.distrigo.app.ui.theme.DistriGoTheme
import com.distrigo.app.ui.tournees.TourneeSaleGridCard
import com.distrigo.app.ui.ventes.DepotSaleGridCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The grid cards' taps (docs/product_grid_plan.md): in a picker — a sale, a bon, a chargement — a tap on a card adds its
 * product as its + does; once it is in the selection, or strict stock leaves the dépôt none, a tap does nothing and only
 * the ✓ takes it out (G-D5).
 * In Produits a long press on a card opens its menu, as on its row.
 */
@RunWith(AndroidJUnit4::class)
class PickerGridCardTest {

    @get:Rule
    val compose = createComposeRule()

    private val text = InstrumentationRegistry.getInstrumentation().targetContext

    private val milk = Product(
        id = 1, name = "Lait Candia 1L", barcode = null, selling_price = 130.0, purchase_price = 110.0,
        stock = 40.0, min_stock = 0.0, unit_type = "carton", packages = 0, pack_size = 12,
        has_expiry = 0, expiry_date = null, image_uri = null,
        category_name = "Laitiers", category_id = null, supplier_name = null, supplier_id = null, camion_stock = 6.0,
    )

    private var adds = 0
    private var removes = 0

    private fun show(card: @Composable () -> Unit) {
        compose.setContent { DistriGoTheme { Box(Modifier.width(180.dp)) { card() } } }
    }

    private fun tapCard() = compose.onNodeWithText(milk.name).performClick()

    @Test
    fun aTapOnACardAddsItsProduct() {
        show { DepotSaleGridCard(milk, inCart = false, depotEmpty = false, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        compose.onNodeWithContentDescription(text.getString(R.string.common_cd_add_to_cart)).performClick()
        assertEquals(2 to 0, adds to removes)
    }

    @Test
    fun inTheSaleATapDoesNothingAndTheTickTakesItOut() {
        show { DepotSaleGridCard(milk, inCart = true, depotEmpty = false, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        assertEquals(0 to 0, adds to removes)
        compose.onNodeWithContentDescription(text.getString(R.string.common_cd_added)).performClick()
        assertEquals(0 to 1, adds to removes)
    }

    @Test
    fun aProductTheDepotHasNoneOfCannotBeAdded() {
        show { DepotSaleGridCard(milk, inCart = false, depotEmpty = true, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        compose.onNodeWithContentDescription(text.getString(R.string.common_stock_out)).assertIsNotEnabled()
        assertEquals(0 to 0, adds to removes)
    }

    @Test
    fun aVanSaleCardAddsOnATapAndOnlyTheTickTakesItOut() {
        show { TourneeSaleGridCard(milk, inCart = false, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        assertEquals(1 to 0, adds to removes)
    }

    @Test
    fun inTheSaleAVanSaleCardIgnoresATap() {
        show { TourneeSaleGridCard(milk, inCart = true, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        compose.onNodeWithContentDescription(text.getString(R.string.common_cd_added)).performClick()
        assertEquals(0 to 1, adds to removes)
    }

    @Test
    fun aBonsCardAddsOnATapAndOnlyTheTickTakesItOut() {
        var inCart by mutableStateOf(false)
        show { PurchaseGridCard(milk, inCart = inCart, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        assertEquals(1 to 0, adds to removes)
        inCart = true
        tapCard()
        compose.onNodeWithContentDescription(text.getString(R.string.common_cd_added)).performClick()
        assertEquals(1 to 1, adds to removes)
    }

    @Test
    fun aChargementsCardAddsOnATapAndOnlyAjouteTakesItOut() {
        var inCart by mutableStateOf(false)
        show { ChargementGridCard(milk, inCart = inCart, onAdd = { adds++ }, onRemove = { removes++ }) }
        tapCard()
        compose.onNodeWithText(text.getString(R.string.common_action_add)).performClick()
        assertEquals(2 to 0, adds to removes)
        inCart = true
        tapCard()
        compose.onNodeWithText(text.getString(R.string.common_cd_added)).performClick()
        assertEquals(2 to 1, adds to removes)
    }

    /** Produits' grid: a tap opens the product, a long press its menu — as its row does (owner, 2026-12-05). */
    @Test
    fun inProduitsALongPressOpensTheMenu() {
        var opened = 0
        var menus = 0
        show { ProductGridCard(product = milk, onClick = { opened++ }, onLongClick = { menus++ }) }
        compose.onNodeWithText(milk.name).performTouchInput { longClick() }
        assertEquals(0 to 1, opened to menus)
        tapCard()
        assertEquals(1 to 1, opened to menus)
    }
}
