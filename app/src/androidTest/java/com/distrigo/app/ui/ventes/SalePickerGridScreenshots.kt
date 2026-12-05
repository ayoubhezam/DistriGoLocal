package com.distrigo.app.ui.ventes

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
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
import com.distrigo.app.ui.common.DsCompactSearchAction
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.Packshots
import com.distrigo.app.ui.common.ProductCountAndFilters
import com.distrigo.app.ui.common.ProductPickerGrid
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsStepBadge
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.theme.DistriGoTheme
import com.distrigo.app.ui.tournees.TourneeSaleGridCard
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * G2 of the product grid (docs/product_grid_plan.md): step 02 of a dépôt sale and of a van sale in grid view, and the
 * count row's list / grid switch, drawn in French and in Arabic (right to left) at the M34's width (360 dp) and saved for
 * a human to look at: `Android/data/com.distrigo.app/files/sale-grid-shots/<lang>-<scene>.png`.
 *
 * The screen's own pieces — its top bar, search box, count row, the pickers' grid and their cards — laid out as the form
 * lays them out; made-up products and client. Nothing of the app's data is read or changed.
 */
@RunWith(AndroidJUnit4::class)
class SalePickerGridScreenshots {

    @get:Rule
    val compose = createComposeRule()

    private val target: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(target.getExternalFilesDir(null), "sale-grid-shots").apply { deleteRecursively(); mkdirs() }

    private fun localized(tag: String): Context {
        val config = Configuration(target.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return target.createConfigurationContext(config)
    }

    private fun product(id: Int, name: String, category: String, sale: Double, stock: Double, camion: Double, photo: String?) = Product(
        id = id, name = name, barcode = null, selling_price = sale, purchase_price = sale * 0.8,
        stock = stock, min_stock = 0.0, unit_type = "carton", packages = 0, pack_size = 12,
        has_expiry = 0, expiry_date = null, image_uri = photo,
        category_name = category, category_id = null, supplier_name = null, supplier_id = null, camion_stock = camion,
    )

    private val products by lazy {
        listOf(
            product(1, "Lait Candia 1L", "Laitiers", 130.0, 40.0, 6.0, Packshots.put(target, "LAIT", 0xFF1E88E5.toInt())),
            product(2, "Eau Ifri 1,5L", "Boissons", 45.0, 200.0, 24.0, null),
            // Strict stock, and all of it on the camion: the dépôt has none
            product(3, "Jus Rouiba Orange 1L", "Boissons", 160.0, 3.0, 3.0, Packshots.put(target, "JUS", 0xFFEF6C00.toInt())),
            product(4, "Huile Elio 5L", "Épicerie", 900.0, 12.0, 2.0, Packshots.put(target, "ELIO", 0xFFF9A825.toInt())),
            product(5, "Café Facto 250g", "Épicerie", 320.0, 60.0, 10.0, Packshots.put(target, "CAFÉ", 0xFF6D4C41.toInt())),
            product(6, "Yaourt Danone", "Laitiers", 35.0, 90.0, 0.0, Packshots.put(target, "YAOURT", 0xFF43A047.toInt())),
        )
    }

    /** In the sale already: the water and the coffee. */
    private val inCart = setOf(2, 5)

    private enum class Scene { DEPOT_GRID, TOURNEE_GRID, COUNT_ROW }

    /** Step 02 as the form lays it out: its top bar, the search, the count row, then the grid. */
    @Composable
    private fun Step02(title: String, grid: Boolean, items: List<Product>, card: @Composable (Product) -> Unit) {
        val paged = remember(items) { flowOf(PagingData.from(items)) }.collectAsLazyPagingItems()
        Column(Modifier.width(360.dp).fillMaxHeight().background(DsColors.SurfaceMuted)) {
            DsTopAppBar(
                title         = title,
                subtitle      = "Supérette El Baraka",
                subtitleColor = DsColors.Primary,
                leading       = DsTopBarLeading.Back({})
            ) {
                DsStepBadge(stringResource(R.string.common_step_products), 2, 3)
                Spacer(Modifier.width(DsSpacing.xs))
            }
            HorizontalDivider(color = DsColors.Border, thickness = 1.dp)
            DsCompactSearchField(
                value         = "",
                onValueChange = {},
                placeholder   = stringResource(R.string.common_search_product),
                modifier      = Modifier.padding(horizontal = DsSpacing.lg).padding(top = DsSpacing.md)
            ) {
                DsCompactSearchAction(Icons.Default.QrCodeScanner, stringResource(R.string.common_cd_scan_barcode), DsColors.PrimaryDark, onClick = {})
            }
            ProductCountAndFilters(count = items.size, filtersActive = false, onOpenFilters = {}, isGrid = grid, onGridChange = {})
            if (grid) {
                ProductPickerGrid(
                    products       = paged,
                    state          = rememberLazyGridState(),
                    contentPadding = PaddingValues(start = DsSpacing.lg, end = DsSpacing.lg, top = DsSpacing.xs, bottom = 80.dp),
                ) { card(it) }
            }
        }
    }

    @Composable
    private fun Draw(scene: Scene) {
        Box(Modifier.fillMaxSize().background(DsColors.SurfaceMuted).padding(top = 24.dp)) {
            when (scene) {
                Scene.DEPOT_GRID -> Step02(stringResource(R.string.dashboard_sale_depot), grid = true, items = products) { p ->
                    DepotSaleGridCard(p, inCart = p.id in inCart, depotEmpty = p.stock - p.camion_stock <= 0.0, onAdd = {}, onRemove = {})
                }
                Scene.TOURNEE_GRID -> Step02(stringResource(R.string.tournees_sale_title, 12), grid = true, items = products.filter { it.camion_stock > 0 }) { p ->
                    TourneeSaleGridCard(p, inCart = p.id in inCart, onAdd = {}, onRemove = {})
                }
                Scene.COUNT_ROW -> Column(Modifier.width(360.dp)) {
                    // The switch in the count row: list, then grid
                    ProductCountAndFilters(count = 128, filtersActive = false, onOpenFilters = {}, isGrid = false, onGridChange = {})
                    ProductCountAndFilters(count = 128, filtersActive = true, onOpenFilters = {}, isGrid = true, onGridChange = {})
                }
            }
        }
    }

    @Test
    fun theSalePickersInFrenchAndArabic() {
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
