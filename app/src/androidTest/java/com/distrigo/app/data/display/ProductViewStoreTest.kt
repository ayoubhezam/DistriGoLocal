package com.distrigo.app.data.display

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * « Vue par défaut des produits » kept on the phone (docs/product_grid_plan.md, G-D2): what is chosen is what the next
 * start reads. The phone's own choice is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class ProductViewStoreTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("product_view", Context.MODE_PRIVATE)
    private var before: String? = null

    @Before
    fun keep() {
        before = prefs.getString("default_view", null)
        prefs.edit().clear().commit()
    }

    @After
    fun restore() {
        prefs.edit().clear().apply { before?.let { putString("default_view", it) } }.commit()
    }

    @Test
    fun aPhoneThatNeverChoseOpensInTheList() {
        assertEquals(ProductView.LIST, ProductViewStore(context).view.value)
    }

    @Test
    fun theChoiceIsShownAtOnceAndReadAgainAtTheNextStart() {
        val store = ProductViewStore(context)
        store.set(ProductView.GRID)
        assertEquals(ProductView.GRID, store.view.value)
        // A new store, as the next start of the app builds one, reads it back
        assertEquals(ProductView.GRID, ProductViewStore(context).view.value)

        store.set(ProductView.LIST)
        assertEquals(ProductView.LIST, ProductViewStore(context).view.value)
    }
}
