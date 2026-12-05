package com.distrigo.app.data.display

import org.junit.Assert.assertEquals
import org.junit.Test

/** « Vue par défaut des produits » as kept on the phone (docs/product_grid_plan.md). */
class ProductViewTest {

    @Test
    fun `nothing chosen yet is the list, as the app always opened`() {
        assertEquals(ProductView.LIST, ProductView.fromKey(null))
    }

    @Test
    fun `each view reads back as itself`() {
        ProductView.entries.forEach { assertEquals(it, ProductView.fromKey(it.key)) }
    }

    @Test
    fun `a key this version does not know is the list`() {
        assertEquals(ProductView.LIST, ProductView.fromKey("mosaic"))
        assertEquals(ProductView.LIST, ProductView.fromKey(""))
    }

    @Test
    fun `a switch's state names its view`() {
        assertEquals(ProductView.GRID, ProductView.of(isGrid = true))
        assertEquals(ProductView.LIST, ProductView.of(isGrid = false))
        assertEquals(true, ProductView.GRID.isGrid)
        assertEquals(false, ProductView.LIST.isGrid)
    }
}
