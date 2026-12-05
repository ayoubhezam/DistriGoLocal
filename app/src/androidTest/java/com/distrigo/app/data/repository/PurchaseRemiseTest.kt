package com.distrigo.app.data.repository

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.local.entity.BusinessSettingsEntity
import com.distrigo.app.data.model.Remise
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The supplier's remise on a whole bon (docs/remise_plan.md, R5): the bon's total is what is to be paid, the lines keep the
 * supplier's prices, and each line's net cost — its share of the remise taken off — is what the price history, the product's
 * cost and the stock's value get (D5). « Remise maximale » is for sales only (owner, 2026-12-05).
 */
@RunWith(AndroidJUnit4::class)
class PurchaseRemiseTest {

    private lateinit var db: AppDatabase
    private lateinit var sql: SupportSQLiteDatabase
    private lateinit var repository: ProductRepository

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        sql = db.openHelper.writableDatabase
        repository = ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db)
    }

    @After
    fun close() = db.close()

    /** 10 × 110 + 2 × 750 = 2 600 at the supplier's prices, 10 % off: 2 340 to pay; a unit of each costs 99 and 675. */
    @Test
    fun theBonIsTheNetAndEachLineCostsItsShare() = runBlocking {
        val milk = product(stock = 0.0, cost = 0.0)
        val oil = product(stock = 0.0, cost = 0.0)
        val bon = bon(pct(10.0), milk to (10.0 to 110.0), oil to (2.0 to 750.0))

        assertEquals("2340.0|260.0|10.0", text("SELECT total || '|' || remise || '|' || remise_pct FROM purchase_orders WHERE id = $bon"))
        // The lines keep the supplier's prices
        assertEquals(listOf("110.0|1100.0", "750.0|1500.0"), texts("SELECT unit_cost || '|' || total_cost FROM purchase_order_items WHERE purchase_order_id = $bon ORDER BY id"))
        // The price history, and so the price the form suggests next, is the net cost (D5)
        assertEquals(listOf(99.0, 675.0), doubles("SELECT unit_cost FROM price_history WHERE purchase_order_id = $bon ORDER BY product_id"))
        // The supplier is owed the net
        assertEquals(2340.0, double("SELECT s.balance FROM suppliers s JOIN purchase_orders o ON o.supplier_id = s.id WHERE o.id = $bon"), 0.0)

        repository.receivePurchaseOrder(bon)
        // Received: the product's cost and the stock's value are the net
        assertEquals(99.0, cost(milk), 0.0)
        assertEquals(675.0, cost(oil), 0.0)
        assertEquals(
            listOf("99.0|990.0", "675.0|1350.0"),
            texts("SELECT unit_price || '|' || total_value FROM stock_movements WHERE source_type = 'purchase_order' AND source_id = $bon ORDER BY product_id")
        )
        // The quantities are the goods received, whatever the remise
        assertEquals(10.0, db.productDao().getProductById(milk)!!.stock, 0.0001)
    }

    /** Averaged with the stock held: 100 at 90, then 10 at 110 less 10 % → (9 000 + 990) ÷ 110 = 90,82; undone, 90 again. */
    @Test
    fun theAverageTakesTheNetCostAndUndoingPutsItBack() = runBlocking {
        val milk = product(stock = 100.0, cost = 90.0)
        val bon = bon(pct(10.0), milk to (10.0 to 110.0))
        repository.receivePurchaseOrder(bon)
        assertEquals(90.82, cost(milk), 0.0)
        repository.undoReceivePurchaseOrder(bon)
        assertEquals(90.0, cost(milk), 0.0)
    }

    /** 100 DA off three lines of 100: shares of 33,34, 33,33 and 33,33, so the stock is valued at exactly what is paid. */
    @Test
    fun theCentimesAddUpToWhatIsPaid() = runBlocking {
        val lines = (1..3).map { product(stock = 0.0, cost = 0.0) to (4.0 to 25.0) }
        val bon = bon(da(100.0), *lines.toTypedArray())
        repository.receivePurchaseOrder(bon)
        assertEquals(
            listOf(66.66, 66.67, 66.67),
            doubles("SELECT total_value FROM stock_movements WHERE source_type = 'purchase_order' AND source_id = $bon ORDER BY product_id")
        )
        assertEquals(200.0, double("SELECT SUM(total_value) FROM stock_movements WHERE source_id = $bon AND source_type = 'purchase_order'"), 0.000001)
        assertEquals(200.0, double("SELECT total FROM purchase_orders WHERE id = $bon"), 0.0)
        // 66,66 ÷ 4 = 16,665 and 66,67 ÷ 4 = 16,6675: 16,67 a unit, to the centime
        assertEquals(16.67, cost(lines[0].first), 0.0)
    }

    /** An edit: a % follows the new lines, an amount stays and is refused past them; the price history is replaced. */
    @Test
    fun anEditTakesTheRemiseAgain() = runBlocking {
        val milk = product(stock = 0.0, cost = 0.0)
        val bon = bon(pct(10.0), milk to (10.0 to 110.0))
        fun header() = text("SELECT total || '|' || remise || '|' || IFNULL(remise_pct, 'null') FROM purchase_orders WHERE id = $bon")
        fun history() = doubles("SELECT unit_cost FROM price_history WHERE purchase_order_id = $bon")
        suspend fun edit(quantity: Double, remise: Remise.Typed) =
            repository.updatePurchaseOrder(bon, mapOf("montant_paye" to 0.0, "items" to listOf(line(milk, quantity, 110.0))), remise = remise)

        edit(20.0, pct(10.0))
        assertEquals("1980.0|220.0|10.0", header())
        assertEquals(listOf(99.0), history())

        // 2 200 less 100: a unit costs 105
        edit(20.0, da(100.0))
        assertEquals("2100.0|100.0|null", header())
        assertEquals(listOf(105.0), history())

        // 200 DA off a bon of 110: refused, and the bon stays as it was
        refused { edit(1.0, da(200.0)) }
        assertEquals("2100.0|100.0|null", header())

        edit(20.0, Remise.Typed.NONE)
        assertEquals("2200.0|0.0|null", header())
        assertEquals(listOf(110.0), history())
    }

    /** « Remise maximale » is for sales: a supplier's 20 % is taken with 10 % at most; what makes no sense is still refused. */
    @Test
    fun theSalesMaximumDoesNotLimitASupplier() = runBlocking {
        db.businessSettingsDao().insertIfAbsent(BusinessSettingsEntity(business_name = null, business_phone = null, logo_ref = null))
        db.businessSettingsDao().updateRemiseMaxPct(10.0)
        val milk = product(stock = 0.0, cost = 0.0)

        val bon = bon(pct(20.0), milk to (10.0 to 100.0))
        assertEquals(800.0, double("SELECT total FROM purchase_orders WHERE id = $bon"), 0.0)

        refused { bon(pct(100.5), milk to (10.0 to 100.0)) }
        refused { bon(da(1_000.01), milk to (10.0 to 100.0)) }
        refused { bon(da(-1.0), milk to (10.0 to 100.0)) }
        assertEquals(1L, double("SELECT COUNT(*) FROM purchase_orders").toLong())
    }

    /** The product's « Historique des prix » shows what a unit really cost. */
    @Test
    fun thePriceHistoryShowsTheNetCost() = runBlocking {
        val milk = product(stock = 0.0, cost = 0.0)
        bon(pct(10.0), milk to (10.0 to 110.0))
        assertEquals(99.0, repository.getPriceMovements(milk).single().unitPrice, 0.0)
    }

    // ── helpers ──

    private var names = 0

    private fun pct(value: Double) = Remise.Typed(value, isPercent = true)
    private fun da(value: Double) = Remise.Typed(value, isPercent = false)

    private suspend fun product(stock: Double, cost: Double): Int =
        (repository.addProduct(mapOf("name" to "Lait Candia 1L ${++names}", "selling_price" to 130.0, "purchase_price" to cost, "stock" to stock))["id"] as Number).toInt()

    private suspend fun cost(id: Int): Double = db.productDao().getProductById(id)!!.purchase_price

    private fun line(productId: Int, quantity: Double, unitCost: Double) = mapOf("product_id" to productId, "quantity" to quantity, "unit_cost" to unitCost)

    /** A pending bon of [lines] (product to (quantity to unit cost)) with [remise]; its id. */
    private suspend fun bon(remise: Remise.Typed, vararg lines: Pair<Int, Pair<Double, Double>>): Int {
        val supplier = (repository.addSupplier(mapOf("name" to "Laiterie ${++names}"))["id"] as Number).toInt()
        repository.createPurchaseOrder(
            mapOf("supplier_id" to supplier, "montant_paye" to 0.0, "items" to lines.map { (id, line) -> line(id, line.first, line.second) }),
            remise = remise
        )
        return double("SELECT MAX(id) FROM purchase_orders").toInt()
    }

    private inline fun refused(block: () -> Unit) {
        try {
            block()
            fail("should be refused")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty(), e.message.orEmpty().isNotBlank())
        }
    }

    private fun double(q: String): Double = sql.query(q).use { it.moveToFirst(); it.getDouble(0) }
    private fun text(q: String): String = sql.query(q).use { it.moveToFirst(); it.getString(0) }
    private fun texts(q: String): List<String> = sql.query(q).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    private fun doubles(q: String): List<Double> = sql.query(q).use { c -> buildList { while (c.moveToNext()) add(c.getDouble(0)) } }
}
