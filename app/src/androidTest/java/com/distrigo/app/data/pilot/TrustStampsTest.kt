package com.distrigo.app.data.pilot

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.license.Clocks
import com.distrigo.app.data.license.TrustedTime
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.local.database.LicenseWriteGate
import com.distrigo.app.data.local.database.withChangeTracking
import com.distrigo.app.data.local.entity.TourneeClientEntity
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

/** A rep's stamps, written in the same transaction as each event (docs/p1_plan.md P1.4). */
@RunWith(AndroidJUnit4::class)
class TrustStampsTest {

    private lateinit var db: AppDatabase
    private lateinit var sql: SupportSQLiteDatabase
    private lateinit var products: ProductRepository
    private lateinit var retours: RetourClientRepository

    private var identity = PilotIdentity(PilotRole.REP, PilotIdentity.TEST_REP_ID, PilotIdentity.TEST_REP_NAME)

    /** A phone whose date was set back by hand: the stamps must keep it as it was. */
    private val clocks = object : Clocks {
        override fun elapsedRealtime() = 3_600_000L
        override fun bootCount() = 7
        override fun wall() = 1_700_000_000_000L
        override fun autoTime() = false
        override fun networkTime(): Long? = null
    }
    private val stamper = TrustStamper({ TrustedTime.Unknown }, clocks)

    private var product = 0
    private var client = 0

    @Before
    fun open(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).withChangeTracking().build()
        sql = db.openHelper.writableDatabase
        products = ProductRepository(db.productDao(), db.categoryDao(), db.supplierDao(), db, pilot = { identity }, stamper = { stamper })
        retours = RetourClientRepository(db, pilot = { identity }, stamper = { stamper })
        product = (products.addProduct(mapOf("name" to "Lait Candia 1L", "selling_price" to 110.0, "purchase_price" to 95.0, "stock" to 50.0))["id"] as Number).toInt()
        client = (products.addClient(mapOf("name" to "Épicerie El Amel"))["id"] as Number).toInt()
        products.createChargement(null, listOf(mapOf("product_id" to product, "quantity" to 10.0, "direction" to "vers_camion")))
        Unit
    }

    @After
    fun close() = db.close()

    @Test
    fun aRepsSaleWritesOneBonStampAndItsDeleteTakesIt() = runBlocking {
        sell(2.0)
        val vente = uuid("ventes")
        val stamps = db.trustStampDao().getForSubject(vente)
        assertEquals(1, stamps.size)
        with(stamps.single()) {
            assertEquals("bon", kind)
            assertEquals(1_700_000_000_000L, wall_at)
            assertEquals(false, auto_time)
            assertNull(floor_at)
            assertEquals(3_600_000L, elapsed_ms)
            assertEquals(7, boot_count)
        }

        products.deleteVente(lastId("ventes"))
        assertEquals(0L, count())
    }

    @Test
    fun aRefusedSaleWritesNoStamp() = runBlocking {
        // More than the camion holds: refused, and the whole transaction with it
        assertTrue(runCatching { sell(99.0) }.isFailure)
        assertEquals(0L, count())
    }

    @Test
    fun withNoRoleOrAsManagerNothingIsStamped() = runBlocking {
        identity = PilotIdentity.NONE
        sell(1.0)
        products.addClientPayment(client, 10.0, null)
        identity = PilotIdentity(PilotRole.MANAGER, "11111111-2222-4333-8444-555555555555", "Gérant")
        sell(1.0)
        products.createTournee("Est", null, null, null)
        assertEquals(0L, count())
    }

    /** P1.5: a rep's tournée sale keeps where it was made, or why that is unknown; without a role, nothing. */
    @Test
    fun aRepsBonKeepsItsPlaceOrWhyThereIsNone() = runBlocking {
        products.createVente(client, null, "camion", listOf(line(1.0)), null, 0.0, place = BonPlace.At(31.62, -2.21, 9.0, 4_000L, mock = true))
        with(db.trustStampDao().getForSubject(uuid("ventes")).single()) {
            assertEquals(31.62, lat!!, 0.0)
            assertEquals(-2.21, lng!!, 0.0)
            assertEquals(9.0, accuracy_m!!, 0.0)
            assertEquals(4_000L, fix_age_ms)
            assertEquals(true, mock_location)
            assertNull(gps_issue)
        }

        products.createVente(client, null, "camion", listOf(line(1.0)), null, 0.0, place = BonPlace.Unknown(GpsIssue.NO_PERMISSION))
        with(db.trustStampDao().getForSubject(uuid("ventes")).single()) {
            assertEquals(GpsIssue.NO_PERMISSION, gps_issue)
            assertNull(lat)
        }

        identity = PilotIdentity.NONE
        products.createVente(client, null, "camion", listOf(line(1.0)), null, 0.0, place = BonPlace.At(1.0, 1.0, 1.0, 1L, mock = false))
        assertEquals(2L, count())
    }

    @Test
    fun anEditKeepsTheFirstStamp() = runBlocking {
        sell(1.0)
        val first = db.trustStampDao().getForSubject(uuid("ventes")).single()
        products.updateVente(lastId("ventes"), client, listOf(line(2.0)), "corrigée", 0.0)
        assertEquals(listOf(first), db.trustStampDao().getForSubject(uuid("ventes")))
    }

    /** The six events of a rep's day, each with its stamp; the deletes take theirs. */
    @Test
    fun aRepsDayIsStampedEventByEvent() = runBlocking {
        products.createTournee("Est", null, null, null)
        val tournee = lastId("tournees")
        db.tourneeClientDao().insertAll(listOf(TourneeClientEntity(tournee_id = tournee, client_id = client, status = "a_visiter", visited_at = null)))
        products.markTourneeClientVisited(tournee, client)
        products.createVente(client, tournee, "camion", listOf(line(2.0)), null, 0.0)
        products.addClientPayment(client, 50.0, null)
        val sold = db.recordedSale(client, "camion", product to 1.0)
        assertNull(retours.createRetour(client, sold.venteId, "camion", "2026-12-09", "Client insatisfait", null, listOf(sold.returning(0, 1.0)))["error"])

        // Closed under « Consultation seule »: still closed, and still stamped
        LicenseWriteGate.install(sql)
        LicenseWriteGate.write(sql, open = false)
        products.closeTournee(tournee)
        LicenseWriteGate.write(sql, open = true)

        assertEquals(
            listOf("tournee_start", "visit", "bon", "encaissement", "retour", "tournee_close"),
            kinds(),
        )
        assertEquals(listOf("tournee_start", "tournee_close"), kindsFor(uuid("tournees")))
        assertEquals(listOf("visit"), kindsFor(text("SELECT uuid FROM clients WHERE id = $client")!!))
        assertEquals(listOf("encaissement"), kindsFor(uuid("client_payments")))
        assertEquals(listOf("retour"), kindsFor(uuid("retour_client")))

        // An unsent encaissement or return deleted takes its stamp
        products.deleteClientPayment(client, lastId("client_payments"))
        assertNull(retours.deleteRetour(lastId("retour_client"))["error"])
        assertEquals(listOf("tournee_start", "visit", "bon", "tournee_close"), kinds())
    }

    private suspend fun sell(quantity: Double) {
        products.createVente(client, null, "camion", listOf(line(quantity)), null, 0.0)
    }

    private fun line(quantity: Double) = mapOf("product_id" to product, "quantity" to quantity, "unit_price" to 110.0)

    private fun count(): Long = sql.query("SELECT COUNT(*) FROM trust_stamps").use { it.moveToFirst(); it.getLong(0) }
    private fun kinds(): List<String> = sql.query("SELECT kind FROM trust_stamps ORDER BY id").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    private suspend fun kindsFor(subject: String): List<String> = db.trustStampDao().getForSubject(subject).map { it.kind }
    private fun lastId(table: String): Int = sql.query("SELECT MAX(id) FROM $table").use { it.moveToFirst(); it.getInt(0) }
    private fun uuid(table: String): String = text("SELECT uuid FROM $table WHERE id = ${lastId(table)}")!!
    private fun text(query: String): String? = sql.query(query).use { check(it.moveToFirst()) { query }; it.getString(0) }
}
