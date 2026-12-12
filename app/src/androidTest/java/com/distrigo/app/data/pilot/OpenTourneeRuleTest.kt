package com.distrigo.app.data.pilot

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.core.text.UserFacingException
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.data.repository.RetourClientRepository
import com.distrigo.app.data.repository.recordedSale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** One open tournée per rep in the Business pilot, one in all with no role (docs/p1_plan.md P1.3). */
@RunWith(AndroidJUnit4::class)
class OpenTourneeRuleTest {

    private lateinit var db: AppDatabase
    private lateinit var sql: SupportSQLiteDatabase
    private lateinit var products: ProductRepository
    private lateinit var retours: RetourClientRepository

    private var identity = PilotIdentity.NONE

    private val rep = PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME)
    private val rep2 = PilotIdentity(PilotRole.REP, "22222222-3333-4444-8555-666666666666", "Karim")
    private val manager = PilotIdentity(PilotRole.MANAGER, "11111111-2222-4333-8444-555555555555", "Gérant Benali")

    @Before
    fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        sql = db.openHelper.writableDatabase
        products = ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db, pilot = { identity })
        retours = RetourClientRepository(db, pilot = { identity })
    }

    @After
    fun close() = db.close()

    @Test
    fun withNoRoleASecondOpenTourneeIsRefusedAsToday() = runBlocking {
        open("Est")
        assertRefused { open("Ouest") }
        assertEquals(1L, openCount())
        assertEquals("Est", products.getOpenTournee()?.nom)
    }

    @Test
    fun twoRepsEachHaveOneAndNeitherHasTwo() = runBlocking {
        identity = rep
        open("Est")
        identity = rep2
        open("Ouest")
        assertRefused { open("Sud") }
        identity = rep
        assertRefused { open("Nord") }

        assertEquals(2L, openCount())
        // Each phone's banner shows its own
        assertEquals("Est", products.getOpenTournee()?.nom)
        identity = rep2
        assertEquals("Ouest", products.getOpenTournee()?.nom)
        identity = manager
        assertNull(products.getOpenTournee())
    }

    /** The P1.3 walk: a rep's open tournée does not stop the manager opening one, nor the reverse. */
    @Test
    fun theManagerAndARepEachHaveOne() = runBlocking {
        identity = rep
        open("Est")
        identity = manager
        open("Ouest")
        assertRefused { open("Sud") }
        identity = rep
        assertRefused { open("Nord") }
        assertEquals(2L, openCount())
    }

    /** A tournée left open from before the pilot is the business's: it counts as the manager's, not a rep's. */
    @Test
    fun aTourneeFromBeforeThePilotCountsAsTheManagers() = runBlocking {
        open("Avant le pilote")
        identity = manager
        assertEquals("Avant le pilote", products.getOpenTournee()?.nom)
        assertRefused { open("Ouest") }
        identity = rep
        assertNull(products.getOpenTournee())
        open("Est")
        assertEquals(2L, openCount())
    }

    /** Reopening counts with the tournée's own rep: refused while that rep has another one open. */
    @Test
    fun reopeningCountsWithTheTourneesRep() = runBlocking {
        identity = rep
        open("Est")
        val first = lastId()
        products.closeTournee(first)
        open("Nord")

        // The manager's own open tournée does not count for the rep. Since P1.6 only the rep reopens the rep's
        // tournée (rule 1; the manager is refused, DocumentLocksTest)
        identity = manager
        open("Ouest")
        identity = rep
        assertRefused { products.reopenTournee(first) }

        products.closeTournee(lastIdNamed("Nord"))
        products.reopenTournee(first)
        assertEquals("ouverte", text("SELECT status FROM tournees WHERE id = $first"))
        assertEquals(2L, openCount())
    }

    /**
     * With several open, a return into the camion counts for the rep whose tournée made the sale, and only that rep
     * makes it (P1.6); a sale on no tournée goes back into this phone's own camion.
     */
    @Test
    fun aManagersReturnCountsForTheSalesTourneeRep() = runBlocking {
        val product = (products.addProduct(mapOf("name" to "Lait Candia 1L", "selling_price" to 110.0, "purchase_price" to 95.0, "stock" to 50.0))["id"] as Number).toInt()
        val client = (products.addClient(mapOf("name" to "Épicerie El Amel"))["id"] as Number).toInt()
        // The rep's opened first: the one « the open tournée » used to mean
        identity = rep2
        open("Sud")
        val tournee = lastId()
        products.createChargement(null, listOf(mapOf("product_id" to product, "quantity" to 5.0, "direction" to "vers_camion")))
        products.createVente(client, tournee, "camion", listOf(mapOf("product_id" to product, "quantity" to 2.0, "unit_price" to 110.0)), null, 0.0)
        val vente = (sql.query("SELECT MAX(id) FROM ventes").use { it.moveToFirst(); it.getInt(0) })
        val line = sql.query("SELECT id FROM vente_items WHERE vente_id = $vente").use { it.moveToFirst(); it.getInt(0) }
        identity = manager
        open("Ouest")

        // The rep's sale goes back into the rep's camion by the rep only (P1.6)
        assertRefused {
            retours.createRetour(client, vente, "camion", "2026-12-09", "Client insatisfait", null, listOf(mapOf("vente_item_id" to line, "quantity" to 1.0)))
        }
        identity = rep2
        assertNull(retours.createRetour(client, vente, "camion", "2026-12-09", "Client insatisfait", null,
            listOf(mapOf("vente_item_id" to line, "quantity" to 1.0)))["error"])
        assertEquals(rep2.userId, text("SELECT rep_id FROM retour_client ORDER BY id DESC LIMIT 1"))

        // A sale on no tournée goes back into the manager's own camion, not the rep's opened first
        val sold = db.recordedSale(client, "camion", product to 1.0)
        identity = manager
        assertNull(retours.createRetour(client, sold.venteId, "camion", "2026-12-09", "Client insatisfait", null,
            listOf(sold.returning(0, 1.0)))["error"])
        assertEquals(manager.userId, text("SELECT rep_id FROM retour_client ORDER BY id DESC LIMIT 1"))
        assertEquals(manager.userId, text("SELECT created_by FROM retour_client ORDER BY id DESC LIMIT 1"))
    }

    private suspend fun open(nom: String) {
        products.createTournee(nom, null, null, null)
    }

    private suspend fun assertRefused(block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertTrue("expected a refusal, got $failure", failure is UserFacingException)
    }

    private fun openCount(): Long = sql.query("SELECT COUNT(*) FROM tournees WHERE status = 'ouverte'").use { it.moveToFirst(); it.getLong(0) }
    private fun lastId(): Int = sql.query("SELECT MAX(id) FROM tournees").use { it.moveToFirst(); it.getInt(0) }
    private fun lastIdNamed(nom: String): Int = sql.query("SELECT id FROM tournees WHERE nom = ?", arrayOf(nom)).use { it.moveToFirst(); it.getInt(0) }
    private fun text(query: String): String? = sql.query(query).use { check(it.moveToFirst()) { query }; it.getString(0) }
}
