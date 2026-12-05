package com.distrigo.app.ui.products

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.display.ProductView
import com.distrigo.app.data.display.ProductViewStore
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.repository.ProductRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Produits and Stock Camion open in « Vue par défaut des produits », and a new default applies to them at once, over a
 * switch tapped before it (docs/product_grid_plan.md, G-D3 and G-D4). The phone's own choice is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class ProductViewDefaultTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val prefs = context.getSharedPreferences("product_view", Context.MODE_PRIVATE)
    private var before: String? = null

    private lateinit var db: AppDatabase
    private lateinit var store: ProductViewStore
    private val owners = mutableListOf<ViewModelStore>()

    @Before
    fun open() {
        before = prefs.getString("default_view", null)
        prefs.edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        store = ProductViewStore(context)
    }

    @After
    fun close() {
        // Cancels each model's work before its database goes
        instrumentation.runOnMainSync { owners.forEach { it.clear() } }
        db.close()
        prefs.edit().clear().apply { before?.let { putString("default_view", it) } }.commit()
    }

    /** A ProductViewModel as Produits gets one, made on the main thread as the screen makes it. */
    private fun produits(): ProductViewModel {
        lateinit var model: ProductViewModel
        instrumentation.runOnMainSync {
            val owner = ViewModelStore().also { owners += it }
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ProductViewModel(ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db), store) as T
            }
            model = ViewModelProvider(owner, factory)[ProductViewModel::class.java]
        }
        return model
    }

    /** Produits' and Stock Camion's views, once the main thread has done what it was given. */
    private fun ProductViewModel.views(): Pair<Boolean, Boolean> {
        instrumentation.waitForIdleSync()
        var views = false to false
        instrumentation.runOnMainSync { views = isGridView to camionGridView }
        return views
    }

    @Test
    fun aPhoneThatNeverChoseOpensBothInTheList() {
        assertEquals(false to false, produits().views())
    }

    @Test
    fun withGrilleChosenBothOpenInTheGrid() {
        store.set(ProductView.GRID)
        assertEquals(true to true, produits().views())
    }

    @Test
    fun aTappedSwitchHoldsUntilTheSettingChangesWhichAppliesAtOnce() {
        val model = produits()
        instrumentation.runOnMainSync { model.isGridView = true }
        assertEquals(true to false, model.views())

        store.set(ProductView.GRID)
        assertEquals(true to true, model.views())

        store.set(ProductView.LIST)
        assertEquals(false to false, model.views())
    }
}
