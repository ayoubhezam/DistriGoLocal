package com.distrigo.app.ui.common

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.display.ProductView
import com.distrigo.app.data.display.ProductViewStore
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.local.paging.PriceColumn
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.ui.purchases.toListQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A sale's step 02 opens in « Vue par défaut des produits », and its switch holds for the rest of that sale — through Ma
 * sélection and back — while the next sale opens in the default again (docs/product_grid_plan.md, G-D4). The phone's own
 * choice is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class ProductPickerViewTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("product_view", Context.MODE_PRIVATE)
    private var before: String? = null

    private lateinit var db: AppDatabase
    private lateinit var store: ProductViewStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun open() {
        before = prefs.getString("default_view", null)
        prefs.edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        store = ProductViewStore(context)
    }

    @After
    fun close() {
        scope.cancel()
        db.close()
        prefs.edit().clear().apply { before?.let { putString("default_view", it) } }.commit()
    }

    /** As VenteViewModel holds one, for the section a dépôt sale opens from. */
    private fun picker() = ProductPicker(scope, ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db), store) { filters, search ->
        filters.toListQuery(search, priceColumn = PriceColumn.SELLING)
    }

    @Test
    fun eachSaleOpensInTheDefaultAndKeepsItsSwitchToItsEnd() {
        val picker = picker()

        picker.startSale("sale-1")
        assertEquals("a phone that never chose: the list", false, picker.grid)
        picker.grid = true
        picker.startSale("sale-1")
        assertEquals("back from Ma sélection: the same sale, its grid", true, picker.grid)

        picker.startSale("sale-2")
        assertEquals("the next sale: the default", false, picker.grid)

        store.set(ProductView.GRID)
        picker.startSale("sale-3")
        assertEquals("Grille chosen: the grid", true, picker.grid)
        picker.grid = false
        picker.startSale("sale-3")
        assertEquals("its switch holds through the sale", false, picker.grid)
        picker.startSale("sale-4")
        assertEquals(true, picker.grid)
    }
}
