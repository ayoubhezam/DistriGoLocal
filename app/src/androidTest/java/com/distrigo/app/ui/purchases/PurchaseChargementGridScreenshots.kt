package com.distrigo.app.ui.purchases

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.R
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.chargements.ChargementGridCard
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.ListGridToggle
import com.distrigo.app.ui.common.Step2ChipHeight
import com.distrigo.app.ui.common.Packshots
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.common.Step2Chip
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsStepBadge
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.products.ProductListControls
import com.distrigo.app.ui.theme.DistriGoTheme
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * G3 of the product grid (docs/product_grid_plan.md): a bon's step 02 and a chargement's product step in grid view, and
 * the list / grid switch beside « Filtres » in every row it is in, drawn in French and in Arabic (right to left) at the
 * M34's width (360 dp) and saved for a human to look at: `Android/data/com.distrigo.app/files/achat-chargement-grid-shots/`.
 *
 * The screens' own pieces laid out as the forms lay them out; made-up products and supplier. Nothing of the app's data
 * is read or changed.
 */
@RunWith(AndroidJUnit4::class)
class PurchaseChargementGridScreenshots {

    @get:Rule
    val compose = createComposeRule()

    private val target: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(target.getExternalFilesDir(null), "achat-chargement-grid-shots").apply { deleteRecursively(); mkdirs() }

    private fun localized(tag: String): Context {
        val config = Configuration(target.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return target.createConfigurationContext(config)
    }

    private fun product(id: Int, name: String, category: String, cost: Double, stock: Double, min: Double, camion: Double, photo: String?) = Product(
        id = id, name = name, barcode = null, selling_price = cost * 1.2, purchase_price = cost,
        stock = stock, min_stock = min, unit_type = "carton", packages = 0, pack_size = 12,
        has_expiry = 0, expiry_date = null, image_uri = photo,
        category_name = category, category_id = null, supplier_name = null, supplier_id = null, camion_stock = camion,
    )

    private val products by lazy {
        listOf(
            product(1, "Lait Candia 1L", "Laitiers", 110.0, 40.0, 10.0, 6.0, Packshots.put(target, "LAIT", 0xFF1E88E5.toInt())),
            // Below its minimum: red, with Produits' « ! »
            product(2, "Jus Rouiba Orange 1L", "Boissons", 120.0, 3.0, 10.0, 0.0, Packshots.put(target, "JUS", 0xFFEF6C00.toInt())),
            product(3, "Eau Ifri 1,5L", "Boissons", 30.0, 200.0, 20.0, 24.0, null),
            product(4, "Huile Elio 5L", "Épicerie", 750.0, 12.0, 5.0, 2.0, Packshots.put(target, "ELIO", 0xFFF9A825.toInt())),
            product(5, "Café Facto 250g", "Épicerie", 260.0, 60.0, 10.0, 10.0, Packshots.put(target, "CAFÉ", 0xFF6D4C41.toInt())),
            product(6, "Yaourt Danone", "Laitiers", 28.0, 90.0, 10.0, 0.0, Packshots.put(target, "YAOURT", 0xFF43A047.toInt())),
        )
    }

    /** In the selection already: the water and the coffee. */
    private val inCart = setOf(3, 5)

    /**
     * The last is a mock-up, not the app: the switch beside the scanner instead of in the count row — the plan's fallback
     * (docs/product_grid_plan.md §5), drawn for the owner to compare where the French count row is short of room.
     */
    private enum class Scene { ACHATS_GRID, CHARGEMENT_GRID, SWITCH_HEIGHTS, MOCKUP_SWITCH_IN_SEARCH }

    @Composable
    private fun SearchField(top: Boolean, withSwitch: Boolean = false) {
        DsCompactSearchField(
            value         = "",
            onValueChange = {},
            placeholder   = stringResource(R.string.common_search_product),
            modifier      = Modifier.padding(horizontal = DsSpacing.lg).let { if (top) it.padding(top = DsSpacing.md) else it }
        ) {
            if (withSwitch) Box(Modifier.height(Step2ChipHeight)) { ListGridToggle(isGrid = true, onGridChange = {}) }
            DsCompactSearchAction(Icons.Default.QrCodeScanner, stringResource(R.string.common_cd_scan_barcode), DsColors.PrimaryDark, onClick = {})
        }
    }

    @Composable
    private fun NouveauProduit() {
        Spacer(Modifier.width(DsSpacing.sm))
        Step2Chip(icon = Icons.Default.Add, label = stringResource(R.string.products_form_new_title), container = DsColors.PrimaryDark, content = Color.White, onClick = {})
    }

    @Composable
    private fun Grid(card: @Composable (Product) -> Unit) {
        val paged = remember { flowOf(PagingData.from(products)) }.collectAsLazyPagingItems()
        ProductPickerGrid(
            products       = paged,
            state          = rememberLazyGridState(),
            contentPadding = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = DsSpacing.lg),
        ) { card(it) }
    }

    @Composable
    private fun Draw(scene: Scene) {
        Box(Modifier.fillMaxSize().background(DsColors.SurfaceMuted).padding(top = 24.dp)) {
            Column(Modifier.width(360.dp).fillMaxHeight()) {
                when (scene) {
                    // As PurchaseFormNavGraph's step 02: its header, the search, count · switch · Filtres · Nouveau produit
                    Scene.ACHATS_GRID -> {
                        DsTopAppBar(
                            title         = stringResource(R.string.purchases_new_title),
                            subtitle      = "Laiterie Soummam",
                            subtitleColor = DsColors.Primary,
                            leading       = DsTopBarLeading.Back({})
                        ) {
                            DsStepBadge(stringResource(R.string.common_step_products), 2, 3)
                            Spacer(Modifier.width(DsSpacing.xs))
                        }
                        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                        SearchField(top = true)
                        ProductCountAndFilters(count = products.size, filtersActive = false, onOpenFilters = {}, isGrid = true, onGridChange = {}) { NouveauProduit() }
                        Grid { p -> PurchaseGridCard(p, inCart = p.id in inCart, onAdd = {}, onRemove = {}) }
                    }
                    // The mock-up: Achats with the switch beside the scanner, the count row as before G3
                    Scene.MOCKUP_SWITCH_IN_SEARCH -> {
                        DsTopAppBar(
                            title         = stringResource(R.string.purchases_new_title),
                            subtitle      = "Laiterie Soummam",
                            subtitleColor = DsColors.Primary,
                            leading       = DsTopBarLeading.Back({})
                        ) {
                            DsStepBadge(stringResource(R.string.common_step_products), 2, 3)
                            Spacer(Modifier.width(DsSpacing.xs))
                        }
                        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
                        SearchField(top = true, withSwitch = true)
                        ProductCountAndFilters(count = products.size, filtersActive = false, onOpenFilters = {}) { NouveauProduit() }
                        Grid { p -> PurchaseGridCard(p, inCart = p.id in inCart, onAdd = {}, onRemove = {}) }
                    }
                    // As ChargementNavHost's product step: its top bar, the search, count · switch (no filters there)
                    Scene.CHARGEMENT_GRID -> {
                        DsTopAppBar(
                            title         = stringResource(R.string.chargements_title),
                            subtitle      = stringResource(R.string.chargements_select_products),
                            leading       = DsTopBarLeading.Back({})
                        )
                        SearchField(top = false)
                        ProductCountAndFilters(count = products.size, filtersActive = false, onOpenFilters = null, isGrid = true, onGridChange = {})
                        Grid { p -> ChargementGridCard(p, inCart = p.id in inCart, onAdd = {}, onRemove = {}) }
                    }
                    // The switch beside « Filtres » in each row it is in, list then grid
                    Scene.SWITCH_HEIGHTS -> {
                        ProductListControls(count = 128, isGrid = false, onGridChange = {}, sortActive = false, onSort = {}, filtersActive = false, onFilters = {})
                        Spacer(Modifier.height(DsSpacing.md))
                        ProductListControls(count = 128, isGrid = true, onGridChange = {}, sortActive = false, onSort = {}, filtersActive = true, onFilters = {})
                        Spacer(Modifier.height(DsSpacing.md))
                        ProductCountAndFilters(count = 128, filtersActive = false, onOpenFilters = {}, isGrid = false, onGridChange = {})
                        ProductCountAndFilters(count = 128, filtersActive = true, onOpenFilters = {}, isGrid = true, onGridChange = {})
                        ProductCountAndFilters(count = 128, filtersActive = false, onOpenFilters = {}, isGrid = false, onGridChange = {}) { NouveauProduit() }
                        ProductCountAndFilters(count = 128, filtersActive = false, onOpenFilters = null, isGrid = true, onGridChange = {})
                    }
                }
            }
        }
    }

    @Test
    fun achatsAndChargementsInFrenchAndArabic() {
        var current by mutableStateOf<Scene?>(null)
        var language by mutableStateOf("fr")
        compose.setContent {
            val text = localized(language)
            CompositionLocalProvider(
                LocalContext provides text,
                LocalConfiguration provides text.resources.configuration,
                LocalLayoutDirection provides if (language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                DistriGoTheme {
                    current?.let { scene -> key(language, scene) { Draw(scene) } }
                }
            }
        }
        for (lang in listOf("fr", "ar")) {
            for (scene in Scene.entries) {
                compose.runOnIdle {
                    language = lang
                    current = scene
                }
                compose.waitForIdle()
                Thread.sleep(800)
                val shot: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                File(out, "$lang-${scene.ordinal + 1}-${scene.name.lowercase()}.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertEquals(2 * Scene.entries.size, out.listFiles()!!.size)
    }
}
