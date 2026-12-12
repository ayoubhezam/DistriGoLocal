package com.distrigo.app.data.pilot

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.R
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

/** A document recorded by another account is refused on this phone, and nothing changes (docs/p1_plan.md P1.6). */
@RunWith(AndroidJUnit4::class)
class DocumentLocksTest {

    private lateinit var db: AppDatabase
    private lateinit var sql: SupportSQLiteDatabase
    private lateinit var products: ProductRepository
    private lateinit var retours: RetourClientRepository

    private val rep = PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME)
    private val manager = PilotIdentity(PilotRole.MANAGER, "11111111-2222-4333-8444-555555555555", "Gérant")
    private var identity = rep

    private var product = 0
    private var client = 0

    @Before
    fun open(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        sql = db.openHelper.writableDatabase
        products = ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db, pilot = { identity })
        retours = RetourClientRepository(db, pilot = { identity })
        identity = PilotIdentity.NONE
        product = (products.addProduct(mapOf("name" to "Lait Candia 1L", "selling_price" to 110.0, "purchase_price" to 95.0, "stock" to 50.0))["id"] as Number).toInt()
        client = (products.addClient(mapOf("name" to "Épicerie El Amel"))["id"] as Number).toInt()
        products.createChargement(null, listOf(mapOf("product_id" to product, "quantity" to 10.0, "direction" to "vers_camion")))
        Unit
    }

    @After
    fun close() = db.close()

    @Test
    fun aRepsSaleIsRefusedToTheManagerAndNothingChanges() = runBlocking {
        identity = rep
        sell(2.0)
        val vente = lastId("ventes")
        val before = snapshot()

        identity = manager
        assertEquals(LockReason.OTHER_AUTHOR, products.documentLock(LockedDocument.VENTE, vente))
        assertRefused(LockReason.OTHER_AUTHOR) { products.deleteVente(vente) }
        assertRefused(LockReason.OTHER_AUTHOR) { products.updateVente(vente, client, listOf(line(1.0)), "corrigée", 0.0) }
        assertEquals(before, snapshot())

        // Its author still may
        identity = rep
        assertNull(products.documentLock(LockedDocument.VENTE, vente))
        products.deleteVente(vente)
        assertEquals(0L, count("ventes"))
    }

    @Test
    fun aDocumentFromBeforeThePilotIsTheManagersNotTheReps() = runBlocking {
        sell(1.0) // no role: no author
        val vente = lastId("ventes")
        identity = rep
        assertEquals(LockReason.BUSINESS, products.documentLock(LockedDocument.VENTE, vente))
        assertRefused(LockReason.BUSINESS) { products.deleteVente(vente) }
        identity = manager
        assertNull(products.documentLock(LockedDocument.VENTE, vente))
        products.deleteVente(vente)
        assertEquals(0L, count("ventes"))
    }

    @Test
    fun encaissementsTourneesAndReturnsAreLockedTheSameWay() = runBlocking {
        identity = rep
        products.addClientPayment(client, 50.0, null)
        val payment = lastId("client_payments")
        products.createTournee("Est", null, null, null)
        val tournee = lastId("tournees")
        val sold = db.recordedSale(client, "camion", product to 1.0)
        assertNull(retours.createRetour(client, sold.venteId, "camion", "2026-12-11", "Client insatisfait", null, listOf(sold.returning(0, 1.0)))["error"])
        val retour = lastId("retour_client")
        val before = snapshot()

        identity = manager
        assertEquals(LockReason.OTHER_AUTHOR, products.documentLock(LockedDocument.ENCAISSEMENT, payment))
        assertEquals(LockReason.OTHER_AUTHOR, products.documentLock(LockedDocument.TOURNEE, tournee))
        assertEquals(LockReason.OTHER_AUTHOR, products.documentLock(LockedDocument.RETOUR, retour))
        assertRefused(LockReason.OTHER_AUTHOR) { products.deleteClientPayment(client, payment) }
        assertRefused(LockReason.OTHER_AUTHOR) { products.updateClientPayment(client, payment, 80.0) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.updateTournee(tournee, "Ouest", null, null, null) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.deleteTournee(tournee) }
        assertRefused(LockReason.OTHER_AUTHOR) { retours.deleteRetour(retour) }
        assertEquals(before, snapshot())
    }

    /** A rep's tournée is sold in, visited, closed, reopened and given or relieved of clients by the rep only (rule 1). */
    @Test
    fun theManagerNeitherClosesReopensNorChangesTheClientsOfARepsTournee() = runBlocking {
        identity = rep
        products.createTournee("Est", null, null, null)
        val tournee = lastId("tournees")
        products.addClientsToTournee(tournee, listOf(client))
        val before = snapshot()

        identity = manager
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.closeTournee(tournee) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.addClientsToTournee(tournee, listOf(client)) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.removeClientFromTournee(tournee, client) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.createVente(client, tournee, "camion", listOf(line(1.0)), null, 0.0) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.markTourneeClientVisited(tournee, client) }
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.setCurrentTourneeClient(tournee, client) }
        assertEquals(before, snapshot())

        // A dépôt sale stays the manager's to make
        products.createVente(client, null, "depot", listOf(line(1.0)), null, 0.0)
        assertEquals(1L, count("ventes"))
        assertNull(text("SELECT tournee_id FROM ventes"))
        products.deleteVente(lastId("ventes"))

        // Closed by the rep, it is not reopened by the manager either
        identity = rep
        products.createVente(client, tournee, "camion", listOf(line(1.0)), null, 0.0)
        products.markTourneeClientVisited(tournee, client)
        assertEquals(1L, count("ventes"))
        products.closeTournee(tournee)
        val closed = snapshot()
        identity = manager
        assertRefused(LockReason.OTHER_AUTHOR, TOURNEE) { products.reopenTournee(tournee) }
        assertEquals(closed, snapshot())

        // The rep may, all of it
        identity = rep
        products.reopenTournee(tournee)
        products.removeClientFromTournee(tournee, client)
        assertEquals(0L, count("tournee_clients"))
    }

    /** A rep's camion takes the rep's returns only; the manager returns into the dépôt (rule 1). */
    @Test
    fun theManagerReturnsARepsSaleIntoTheDepotNotTheRepsCamion() = runBlocking {
        identity = rep
        products.createTournee("Est", null, null, null)
        products.createVente(client, lastId("tournees"), "camion", listOf(line(2.0)), null, 0.0)
        val vente = lastId("ventes")
        val item = sql.query("SELECT id FROM vente_items WHERE vente_id = $vente").use { it.moveToFirst(); it.getInt(0) }
        suspend fun back(where: String) =
            retours.createRetour(client, vente, where, "2026-12-12", "Client insatisfait", null, listOf(mapOf("vente_item_id" to item, "quantity" to 1.0)))
        val before = snapshot()

        identity = manager
        assertTrue(retours.camionReturnLocked(vente))
        val error = runCatching { back("camion") }.exceptionOrNull()
        assertTrue("expected a refusal, got $error", error is UserFacingException)
        assertEquals(R.string.pilot_locked_camion_return, ((error as UserFacingException).text as com.distrigo.app.core.text.UiText.Res).id)
        assertEquals(before, snapshot())

        // Into the dépôt: the manager's, for no rep
        assertNull(back("depot")["error"])
        assertEquals(manager.userId, text("SELECT created_by FROM retour_client ORDER BY id DESC LIMIT 1"))
        assertNull(text("SELECT rep_id FROM retour_client ORDER BY id DESC LIMIT 1"))

        // Into the camion: the rep's
        identity = rep
        assertEquals(false, retours.camionReturnLocked(vente))
        assertNull(back("camion")["error"])
        assertEquals(rep.userId, text("SELECT rep_id FROM retour_client ORDER BY id DESC LIMIT 1"))
    }

    @Test
    fun withNoRoleNothingIsLocked() = runBlocking {
        identity = rep
        sell(1.0)
        products.addClientPayment(client, 50.0, null)
        identity = PilotIdentity.NONE
        assertNull(products.documentLock(LockedDocument.VENTE, lastId("ventes")))
        products.updateClientPayment(client, lastId("client_payments"), 60.0)
        products.deleteClientPayment(client, lastId("client_payments"))
        products.deleteVente(lastId("ventes"))
        assertEquals(0L, count("ventes"))
        assertEquals(0L, count("client_payments"))
    }

    private suspend fun assertRefused(reason: LockReason, kind: LockedDocument? = null, write: suspend () -> Unit) {
        val error = runCatching { write() }.exceptionOrNull()
        assertTrue("expected a refusal, got $error", error is UserFacingException)
        assertEquals(reason.noteFor(kind), ((error as UserFacingException).text as com.distrigo.app.core.text.UiText.Res).id)
    }

    private val TOURNEE = LockedDocument.TOURNEE

    private suspend fun sell(quantity: Double) {
        products.createVente(client, null, "camion", listOf(line(quantity)), null, 0.0)
    }

    private fun line(quantity: Double) = mapOf("product_id" to product, "quantity" to quantity, "unit_price" to 110.0)

    /** What a refused write must leave as it was: rows, amounts, stock, balances, tombstones. */
    private fun snapshot(): List<Any?> = listOf(
        count("ventes"), count("vente_items"), count("client_payments"), count("tournees"), count("retour_client"),
        count("stock_movements"), count("tombstones"), count("trust_stamps"),
        number("SELECT COALESCE(SUM(amount), 0) FROM client_payments"),
        number("SELECT balance FROM clients WHERE id = $client"),
        number("SELECT COALESCE(SUM(total), 0) FROM ventes"),
        text("SELECT GROUP_CONCAT(nom) FROM tournees"),
        text("SELECT GROUP_CONCAT(status) FROM tournees"),
        count("tournee_clients"),
        text("SELECT GROUP_CONCAT(status) FROM tournee_clients"),
    )

    private fun count(table: String): Long = sql.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getLong(0) }
    private fun number(query: String): Double = sql.query(query).use { it.moveToFirst(); it.getDouble(0) }
    private fun text(query: String): String? = sql.query(query).use { it.moveToFirst(); it.getString(0) }
    private fun lastId(table: String): Int = sql.query("SELECT MAX(id) FROM $table").use { it.moveToFirst(); it.getInt(0) }
}
