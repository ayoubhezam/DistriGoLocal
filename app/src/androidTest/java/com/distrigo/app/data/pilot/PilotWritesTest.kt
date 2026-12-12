package com.distrigo.app.data.pilot

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.data.repository.RetourClientRepository
import com.distrigo.app.data.repository.recordedSale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Who recorded each document (docs/p1_plan.md P1.2): the v73 columns `created_by` and `rep_id`, and `user_name`.
 *
 * With no role (every Solo license) the writes store exactly what they stored before v73: this is the Solo check of
 * §2, and later parts add their own writes here.
 */
@RunWith(AndroidJUnit4::class)
class PilotWritesTest {

    private lateinit var db: AppDatabase
    private lateinit var sql: SupportSQLiteDatabase
    private lateinit var products: ProductRepository
    private lateinit var retours: RetourClientRepository

    /** Who records now: each test switches it as the debug card would. */
    private var identity = PilotIdentity.NONE

    private val rep = PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME)
    private val manager = PilotIdentity(PilotRole.MANAGER, "11111111-2222-4333-8444-555555555555", "Gérant Benali")

    private var product = 0
    private var client = 0

    @Before
    fun open() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        sql = db.openHelper.writableDatabase
        products = ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db, pilot = { identity })
        retours = RetourClientRepository(db, pilot = { identity })
        product = (products.addProduct(mapOf("name" to "Lait Candia 1L", "selling_price" to 110.0, "purchase_price" to 95.0, "stock" to 50.0))["id"] as Number).toInt()
        client = (products.addClient(mapOf("name" to "Épicerie El Amel"))["id"] as Number).toInt()
    }

    @After
    fun close() = db.close()

    @Test
    fun withNoRoleEveryWriteLeavesTheNewColumnsNull() = runBlocking {
        val written = recordOneOfEach(userName = "Caissier")

        for ((key, id) in written) assertEquals("$key $id", Who(null, null), who(key.substringBefore(':'), id))
        // The name stays the caller's, as before v73
        assertEquals("Caissier", text("SELECT user_name FROM ventes WHERE id = ${written.getValue("ventes")}"))
        assertEquals("Caissier", text("SELECT user_name FROM stock_movements WHERE source_type = 'vente' AND source_id = ${written.getValue("ventes")}"))
    }

    @Test
    fun aRepRecordsEverythingAsTheirs() = runBlocking {
        identity = rep
        val written = recordOneOfEach(userName = "")
        val me = PilotIdentity.TEST_REP_ID

        assertEquals(Who(me, me), who("tournees", written.getValue("tournees")))
        assertEquals(Who(me, null), who("chargements", written.getValue("chargements")))
        assertEquals(Who(me, me), who("ventes", written.getValue("ventes")))
        assertEquals(Who(me, null), who("ventes", written.getValue("ventes:depot")))
        assertEquals(Who(me, me), who("client_payments", written.getValue("client_payments")))
        assertEquals(Who(me, me), who("retour_client", written.getValue("retour_client")))
        assertEquals(Who(me, null), who("retour_client", written.getValue("retour_client:depot")))

        assertEquals("Vendeur test", text("SELECT user_name FROM ventes WHERE id = ${written.getValue("ventes")}"))
        assertEquals("Vendeur test", text("SELECT user_name FROM stock_movements WHERE source_type = 'vente' AND source_id = ${written.getValue("ventes")}"))
        assertEquals("Vendeur test", text("SELECT user_name FROM stock_movements WHERE source_type = 'retour_client' AND source_id = ${written.getValue("retour_client")}"))
    }

    /**
     * The manager's documents count for no rep: since P1.6 only a rep records into the rep's camion (a sale in the rep's
     * tournée, a return into it). A tournée is its opener's.
     */
    @Test
    fun aManagersDocumentsCountForNoRep() = runBlocking {
        identity = rep
        products.createTournee("Tournée Est", null, null, null)
        val tournee = lastId("tournees")

        identity = manager
        val me = manager.userId
        products.createChargement(null, listOf(line("vers_camion", 5.0)))
        // A dépôt sale names no camion. A sale in the rep's tournée is the rep's to make since P1.6 (DocumentLocksTest)
        products.createVente(client, null, "depot", listOf(sale(1.0)), null, 0.0, userName = "")
        products.addClientPayment(client, 50.0, null)
        val sold = db.recordedSale(client, "camion", product to 1.0)
        assertNull(retours.createRetour(client, sold.venteId, "camion", "2026-12-09", "Client insatisfait", null, listOf(sold.returning(0, 1.0)))["error"])

        assertEquals(Who(PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_ID), who("tournees", tournee))
        assertEquals(Who(me, null), who("chargements", lastId("chargements")))
        assertEquals(Who(me, null), who("ventes", lastId("ventes", "created_by IS NOT NULL")))
        assertEquals(Who(me, null), who("client_payments", lastId("client_payments")))
        // A sale on no tournée goes back into the manager's own camion (none open here), not the rep's open one
        assertEquals(Who(me, null), who("retour_client", lastId("retour_client")))
        // A manager's tournée is the manager's: whoever opens it drives it (the rep closes the rep's own, P1.6)
        identity = rep
        products.closeTournee(tournee)
        identity = manager
        products.createTournee("Tournée Ouest", null, null, null)
        assertEquals(Who(me, me), who("tournees", lastId("tournees")))
    }

    /** An edit keeps who recorded the sale, and with a role its author's name, whatever name the edit passes. */
    @Test
    fun anEditKeepsWhoRecordedTheSale() = runBlocking {
        identity = rep
        products.createChargement(null, listOf(line("vers_camion", 5.0)))
        products.createVente(client, null, "camion", listOf(sale(1.0)), null, 0.0, userName = "")
        val vente = lastId("ventes")

        // Its author edits it: since P1.6 nobody else may (the manager's edit is refused, DocumentLocksTest)
        products.updateVente(vente, client, listOf(sale(2.0)), "corrigée", 0.0, userName = "Autre")

        assertEquals(Who(PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_ID), who("ventes", vente))
        assertEquals("Vendeur test", text("SELECT user_name FROM ventes WHERE id = $vente"))
        assertEquals("Vendeur test", text("SELECT user_name FROM stock_movements WHERE source_type = 'vente' AND source_id = $vente"))
        assertEquals("corrigée", text("SELECT note FROM ventes WHERE id = $vente"))
    }

    /** With no role an edit stores the caller's name, as before v73, and the new columns stay null. */
    @Test
    fun withNoRoleAnEditIsAsBefore() = runBlocking {
        products.createVente(client, null, "depot", listOf(sale(1.0)), null, 0.0, userName = "Caissier")
        val vente = lastId("ventes")
        products.updateVente(vente, client, listOf(sale(2.0)), null, 0.0, userName = "Autre")

        assertEquals(Who(null, null), who("ventes", vente))
        assertEquals("Autre", text("SELECT user_name FROM ventes WHERE id = $vente"))
    }

    /** One of each of the five writes, as [identity]: table (or table:variant) to the row's id. */
    private suspend fun recordOneOfEach(userName: String): Map<String, Int> = buildMap {
        products.createTournee("Tournée Est", null, null, null)
        val tournee = lastId("tournees")
        put("tournees", tournee)
        products.createChargement(null, listOf(line("vers_camion", 10.0)), userName = userName)
        put("chargements", lastId("chargements"))
        products.createVente(client, tournee, "camion", listOf(sale(1.0)), null, 0.0, userName = userName)
        put("ventes", lastId("ventes"))
        products.createVente(client, null, "depot", listOf(sale(1.0)), null, 0.0, userName = userName)
        put("ventes:depot", lastId("ventes"))
        products.addClientPayment(client, 50.0, null)
        put("client_payments", lastId("client_payments"))
        val sold = db.recordedSale(client, "camion", product to 2.0)
        assertNull(retours.createRetour(client, sold.venteId, "camion", "2026-12-09", "Client insatisfait", null, listOf(sold.returning(0, 1.0)), userName = userName)["error"])
        put("retour_client", lastId("retour_client"))
        assertNull(retours.createRetour(client, sold.venteId, "depot", "2026-12-09", "Client insatisfait", null, listOf(sold.returning(0, 1.0)), userName = userName)["error"])
        put("retour_client:depot", lastId("retour_client"))
    }

    private fun sale(quantity: Double) = mapOf("product_id" to product, "quantity" to quantity, "unit_price" to 110.0)
    private fun line(direction: String, quantity: Double) = mapOf("product_id" to product, "quantity" to quantity, "direction" to direction)

    private data class Who(val createdBy: String?, val repId: String?)

    private fun who(table: String, id: Int): Who =
        sql.query("SELECT created_by, rep_id FROM $table WHERE id = $id").use {
            check(it.moveToFirst()) { "$table $id" }
            Who(it.getString(0), it.getString(1))
        }

    private fun lastId(table: String, where: String = "1"): Int =
        sql.query("SELECT MAX(id) FROM $table WHERE $where").use { it.moveToFirst(); it.getInt(0) }

    private fun text(query: String): String? = sql.query(query).use { check(it.moveToFirst()) { query }; it.getString(0) }
}
