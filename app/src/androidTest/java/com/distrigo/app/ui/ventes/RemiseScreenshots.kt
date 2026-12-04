package com.distrigo.app.ui.ventes

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.model.Amount
import com.distrigo.app.data.model.Client
import com.distrigo.app.data.model.Product
import com.distrigo.app.data.model.Remise
import com.distrigo.app.ui.theme.DistriGoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Locale

/**
 * The Dépôt Vente validation step with a remise (docs/remise_plan.md, R2), drawn in French and in Arabic (right to left)
 * and saved for a human to look at: `Android/data/com.distrigo.app/files/remise-shots/<lang>-<state>.png`. Made-up lines
 * and client: nothing of the app's data is touched.
 */
@RunWith(AndroidJUnit4::class)
class RemiseScreenshots {

    @get:Rule
    val compose = createComposeRule()

    private val target: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(target.getExternalFilesDir(null), "remise-shots").apply { deleteRecursively(); mkdirs() }

    private fun localized(tag: String): Context {
        val config = Configuration(target.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return target.createConfigurationContext(config)
    }

    private fun product(id: Int, name: String, price: Double) = Product(
        id = id, name = name, barcode = null, selling_price = price, purchase_price = price * 0.8,
        stock = 100.0, min_stock = 0.0, unit_type = "carton", packages = 0, pack_size = 12,
        has_expiry = 0, expiry_date = null, image_uri = null,
        category_name = null, category_id = null, supplier_name = null, supplier_id = null
    )

    private val client = Client(
        id = 1, name = "Épicerie El Amel", phone = null, wilaya_id = null, commune_id = null, wilaya_name = null,
        commune_name = null, secteur_id = null, secteur_name = null, address = null, note = null, balance = 1_200.0,
        customer_type = "retail", image_uri = null, latitude = null, longitude = null
    )

    // 10 × 110 + 2 × 750 = 2 600
    private val cart = listOf(
        VenteCartItem(product(1, "Lait Candia 1L", 110.0), quantity = 10.0, unitPrice = 110.0),
        VenteCartItem(product(2, "Huile Elio 5L", 750.0), quantity = 2.0, unitPrice = 750.0),
    )
    private val gross = Amount.documentTotal(cart.map { Amount.lineTotal(it.quantity, it.unitPrice) })

    /** The field as typed, % or DA, the business maximum, and the amount paid. */
    private data class Scene(val input: String, val isPct: Boolean, val max: Double? = null, val paid: String = "")

    private val scenes = listOf(
        "1-no-remise" to Scene("", isPct = false),
        "2-ten-percent" to Scene("10", isPct = true, paid = "1000"),
        "3-amount-da" to Scene("150", isPct = false),
        "4-over-total" to Scene("3000", isPct = false),
        "5-over-maximum" to Scene("15", isPct = true, max = 10.0),
    )

    @Test
    fun theTotalsInFrenchAndArabic() {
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
                    current?.let { scene ->
                        Step3Validation(
                            title               = androidx.compose.ui.res.stringResource(com.distrigo.app.R.string.dashboard_sale_depot),
                            selectedClient      = client,
                            cartItems           = cart,
                            remise              = Remise.entry(gross, scene.input, scene.isPct, scene.max),
                            remiseMaxPct        = scene.max,
                            onRemiseInputChange = {},
                            onRemiseIsPctChange = {},
                            montantPaye         = scene.paid,
                            onMontantPayeChange = {},
                            note                = "",
                            onNoteChange        = {},
                            isSaving            = false,
                            saveError           = "",
                            onBack              = {},
                            onConfirm           = {},
                        )
                    }
                }
            }
        }
        for (lang in listOf("fr", "ar")) {
            for ((name, scene) in scenes) {
                compose.runOnIdle {
                    language = lang
                    current = scene
                }
                compose.waitForIdle()
                Thread.sleep(300)
                val shot: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                File(out, "$lang-$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        assertEquals(2 * scenes.size, out.listFiles()!!.size)
    }
}
