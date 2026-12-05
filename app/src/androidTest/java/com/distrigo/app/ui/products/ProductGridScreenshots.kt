package com.distrigo.app.ui.products

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.R
import com.distrigo.app.data.display.ProductView
import com.distrigo.app.data.image.ImageStore
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.settings.ProductViewSetting
import com.distrigo.app.ui.settings.SettingsSection
import com.distrigo.app.ui.theme.DistriGoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/**
 * G1 of the product grid (docs/product_grid_plan.md), drawn in French and in Arabic (right to left) at the M34's width
 * (360 dp) and saved for a human to look at: `Android/data/com.distrigo.app/files/product-grid-shots/<lang>-<scene>.png`.
 *
 * Produits' controls row and cards as they were; the grid card with a picker's inputs (what G2 and G3 will pass it);
 * « Vue par défaut des produits » and its dialog. Made-up products, their photos drawn here; nothing of the app's data is
 * read or changed.
 */
@RunWith(AndroidJUnit4::class)
class ProductGridScreenshots {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val target: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(target.getExternalFilesDir(null), "product-grid-shots").apply { deleteRecursively(); mkdirs() }

    private fun localized(tag: String): Context {
        val config = Configuration(target.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return target.createConfigurationContext(config)
    }

    /**
     * A dialog is a window of its own, drawn in its activity's language: the test's French or Arabic, given to the screen
     * above, does not reach it. Its activity is put in [tag] too, as « Langue » puts the whole app.
     */
    @Suppress("DEPRECATION")
    private fun dialogsIn(tag: String) = compose.runOnUiThread {
        val res = compose.activity.resources
        res.updateConfiguration(Configuration(res.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }, res.displayMetrics)
    }

    /** A packshot stand-in: a coloured pack with its name on it, kept as the app keeps any photo. */
    private fun photo(label: String, color: Int): String? {
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(android.graphics.Color.WHITE)
            drawRoundRect(60f, 40f, 240f, 360f, 24f, 24f, Paint().apply { this.color = color })
            drawText(label, 150f, 210f, Paint().apply {
                this.color = android.graphics.Color.WHITE; textSize = 40f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
            })
        }
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        return ImageStore.put(target, jpeg)
    }

    private fun product(
        id: Int, name: String, category: String, sale: Double, cost: Double, stock: Double, camion: Double,
        min: Double = 0.0, photo: String? = null,
    ) = Product(
        id = id, name = name, barcode = null, selling_price = sale, purchase_price = cost,
        stock = stock, min_stock = min, unit_type = "carton", packages = 0, pack_size = 12,
        has_expiry = 0, expiry_date = null, image_uri = photo,
        category_name = category, category_id = null, supplier_name = "Laiterie Soummam", supplier_id = null,
        camion_stock = camion,
    )

    private val milk by lazy { product(1, "Lait Candia 1L", "Laitiers", 130.0, 110.0, 40.0, 6.0, photo = photo("LAIT", 0xFF1E88E5.toInt())) }
    private val oil by lazy { product(2, "Huile Elio 5L", "Épicerie", 900.0, 750.0, 12.0, 0.0, photo = photo("ELIO", 0xFFF9A825.toInt())) }
    private val juice by lazy { product(3, "Jus Rouiba Orange 1L", "Boissons", 160.0, 120.0, 3.0, 3.0, min = 10.0, photo = photo("JUS", 0xFFEF6C00.toInt())) }
    private val water by lazy { product(4, "Eau Ifri 1,5L", "Boissons", 45.0, 30.0, 200.0, 24.0) }

    /** The dépôt sale's list row's two lines; red « Rupture » when strict stock leaves the dépôt none. */
    @Composable
    private fun DepotLines(product: Product, out: Boolean = false) {
        val depot = formatQty(product.stock - product.camion_stock)
        Text(
            stringResource(if (out) R.string.ventes_stock_depot_out else R.string.ventes_stock_depot, depot),
            fontSize = DsTextSize.caption, color = if (out) DsColors.Danger else DsColors.TextSecondary
        )
        Text(stringResource(R.string.ventes_stock_truck, formatQty(product.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
    }

    /** The sale and Achats rows' add / ✓ button, as drawn in the list. */
    @Composable
    private fun CartButton(inCart: Boolean, enabled: Boolean = true) {
        if (!inCart) {
            IconButton(
                onClick = {}, enabled = enabled,
                modifier = Modifier.size(40.dp).clip(DsShapes.medium).background(if (enabled) DsColors.PrimaryDark else DsColors.SurfaceSunken)
            ) {
                Icon(Icons.Default.AddShoppingCart, contentDescription = null, tint = if (enabled) Color.White else DsColors.TextTertiary, modifier = Modifier.size(20.dp))
            }
        } else {
            IconButton(onClick = {}, modifier = Modifier.size(40.dp).clip(DsShapes.medium).background(DsColors.SuccessLight)) {
                Icon(Icons.Default.Check, contentDescription = null, tint = DsColors.Success, modifier = Modifier.size(20.dp))
            }
        }
    }

    private enum class Scene { PRODUITS, PICKERS, SETTING_LIST, SETTING_DIALOG, SETTING_GRID }

    @Composable
    private fun Draw(scene: Scene) {
        Box(Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
            Column(Modifier.width(360.dp).padding(top = 24.dp)) {
                when (scene) {
                    Scene.PRODUITS -> {
                        ProductListControls(count = 128, isGrid = false, onGridChange = {}, sortActive = false, onSort = {}, filtersActive = false, onFilters = {})
                        Spacer(Modifier.height(12.dp))
                        ProductListControls(count = 128, isGrid = true, onGridChange = {}, sortActive = false, onSort = {}, filtersActive = true, onFilters = {})
                        Spacer(Modifier.height(12.dp))
                        // Produits' card, no picker input: as it always was
                        Grid(listOf(milk, oil, juice, water)) { ProductGridCard(product = it, onClick = {}) }
                    }
                    Scene.PICKERS -> Grid((1..6).toList()) { slot ->
                        when (slot) {
                            // Dépôt sale: to add
                            1 -> ProductGridCard(product = milk, onClick = {}, lowStock = false, stockInfo = { DepotLines(milk) }, action = { CartButton(inCart = false) })
                            // Dépôt sale: in the selection
                            2 -> ProductGridCard(product = water, onClick = {}, lowStock = false, stockInfo = { DepotLines(water) }, selected = true, enabled = false, action = { CartButton(inCart = true) })
                            // Dépôt sale, negative stock off: the dépôt has none
                            3 -> ProductGridCard(product = juice, onClick = {}, lowStock = false, stockInfo = { DepotLines(juice, out = true) }, enabled = false, action = { CartButton(inCart = false, enabled = false) })
                            // Tournée sale: what the camion carries
                            4 -> ProductGridCard(product = milk, onClick = {}, lowStock = false, stockInfo = {
                                Text(stringResource(R.string.ventes_stock_truck, formatQty(milk.camion_stock)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            }, action = { CartButton(inCart = false) })
                            // Achats: the purchase price, below the minimum
                            5 -> ProductGridCard(product = juice, onClick = {}, price = juice.purchase_price, stockInfo = {
                                Text(
                                    stringResource(R.string.purchases_stock_line, quantityText(juice.stock, juice.unit_type).asString()),
                                    fontSize = DsTextSize.caption, color = DsColors.Danger
                                )
                            }, action = { CartButton(inCart = false) })
                            // Chargements: no price, the list's « Ajouter »
                            else -> ProductGridCard(product = oil, onClick = {}, lowStock = false, price = null, stockInfo = { DepotLines(oil) }, action = {
                                Button(
                                    onClick = {}, shape = DsShapes.small,
                                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.common_action_add), fontSize = DsTextSize.caption)
                                }
                            })
                        }
                    }
                    else -> Column(Modifier.padding(horizontal = 16.dp)) {
                        SettingsSection(stringResource(R.string.settings_section_preferences)) {
                            ProductViewSetting(current = if (scene == Scene.SETTING_GRID) ProductView.GRID else ProductView.LIST, onChoose = {})
                        }
                    }
                }
            }
        }
    }

    /** Produits' grid: two columns, its gaps and padding. */
    @Composable
    private fun <T> Grid(items: List<T>, card: @Composable (T) -> Unit) {
        LazyVerticalGrid(
            columns               = GridCells.Fixed(2),
            contentPadding        = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement   = Arrangement.spacedBy(8.dp)
        ) {
            items(items) { card(it) }
        }
    }

    @Test
    fun theGridAndItsSettingInFrenchAndArabic() {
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
        val deviceLanguage = target.resources.configuration.locales[0].toLanguageTag()
        for (lang in listOf("fr", "ar")) {
            dialogsIn(lang)
            for (scene in Scene.entries) {
                compose.runOnIdle {
                    language = lang
                    current = scene
                }
                compose.waitForIdle()
                if (scene == Scene.SETTING_DIALOG) {
                    compose.onNodeWithText(localized(lang).getString(R.string.settings_product_view)).performClick()
                    compose.waitForIdle()
                }
                Thread.sleep(600)
                val shot: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                File(out, "$lang-${scene.ordinal + 1}-${scene.name.lowercase()}.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        dialogsIn(deviceLanguage)
        assertEquals(2 * Scene.entries.size, out.listFiles()!!.size)
    }
}
