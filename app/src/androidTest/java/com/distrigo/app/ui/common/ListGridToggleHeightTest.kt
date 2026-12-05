package com.distrigo.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.R
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.products.ProductListControls
import com.distrigo.app.ui.theme.DistriGoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The list / grid switch is as tall as the « Filtres » chip beside it, wherever it appears (owner, 2026-12-05): the
 * pickers' count row, Achats' with « Nouveau produit », and Produits' / Stock Camion's controls row.
 */
@RunWith(AndroidJUnit4::class)
class ListGridToggleHeightTest {

    @get:Rule
    val compose = createComposeRule()

    private val text = InstrumentationRegistry.getInstrumentation().targetContext

    private fun show(row: @Composable () -> Unit) {
        compose.setContent { DistriGoTheme { Box(Modifier.width(360.dp)) { row() } } }
    }

    /** A half of the switch fills it but for its 2 dp frame; « Filtres » is the clickable chip that says so. */
    private fun assertSwitchIsFiltresHeight() {
        val half = compose.onNodeWithContentDescription(text.getString(R.string.products_cd_view_list)).getBoundsInRoot()
        val filtres = compose.onNode(hasText(text.getString(R.string.common_label_filters)) and hasClickAction()).getBoundsInRoot()
        assertEquals((filtres.bottom - filtres.top).value, (half.bottom - half.top + 4.dp).value, 0.5f)
        assertEquals("centred on it", (filtres.top + filtres.bottom).value / 2, (half.top + half.bottom).value / 2, 0.5f)
    }

    @Test
    fun inAPickersCountRow() {
        show { ProductCountAndFilters(count = 128, filtersActive = false, onOpenFilters = {}, isGrid = true, onGridChange = {}) }
        assertSwitchIsFiltresHeight()
    }

    @Test
    fun inAchatsRowBesideNouveauProduit() {
        show {
            ProductCountAndFilters(count = 128, filtersActive = true, onOpenFilters = {}, isGrid = false, onGridChange = {}) {
                Spacer(Modifier.width(DsSpacing.sm))
                Step2Chip(icon = Icons.Default.Add, label = text.getString(R.string.products_form_new_title), container = DsColors.PrimaryDark, content = Color.White, onClick = {})
            }
        }
        assertSwitchIsFiltresHeight()
    }

    @Test
    fun inProduitsAndStockCamionsRow() {
        show { ProductListControls(count = 128, isGrid = false, onGridChange = {}, sortActive = false, onSort = {}, filtersActive = false, onFilters = {}) }
        assertSwitchIsFiltresHeight()
    }
}
