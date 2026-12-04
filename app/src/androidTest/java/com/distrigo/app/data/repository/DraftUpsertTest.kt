package com.distrigo.app.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.data.model.TourneeVenteDraftSnapshot
import com.distrigo.app.data.model.VenteDraftLine
import com.distrigo.app.data.model.VenteDraftSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * DATA-01 on the real tables: a draft the save deleted is never written again, so no Brouillon of a sale already
 * saved can come back to be saved a second time.
 */
@RunWith(AndroidJUnit4::class)
class DraftUpsertTest {

    private lateinit var db: AppDatabase
    private lateinit var drafts: VenteDraftRepository

    private fun snapshot(note: String) = VenteDraftSnapshot(
        clientId = 1, clientName = "AHMED", lines = emptyList(), note = note, montantPaye = "", userName = "",
        lastStep = "validation",
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java).build()
        drafts = VenteDraftRepository(db)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aDeletedDraftIsNotWrittenAgain() = runBlocking {
        val id = drafts.upsert(null, snapshot("first"))
        assertNotNull(id)
        assertEquals(id, drafts.upsert(id, snapshot("second")))
        assertEquals(1, db.venteDraftDao().count())

        db.venteDraftDao().deleteById(id!!)            // what the sale's transaction does
        assertNull(drafts.upsert(id, snapshot("late write")))
        assertEquals(0, db.venteDraftDao().count())
    }

    @Test
    fun aNewDraftIsStillCreated() = runBlocking {
        assertNotNull(drafts.upsert(null, snapshot("new")))
        assertEquals(1, db.venteDraftDao().count())
    }

    // ── The remise, as typed (docs/remise_plan.md, R2) ──

    @Test
    fun aVenteDraftKeepsItsRemiseAndShowsTheNet() = runBlocking {
        val lines = listOf(VenteDraftLine(1, "Lait", "carton", 10.0, 100.0))
        val id = drafts.upsert(null, snapshot("").copy(lines = lines, remiseInput = "10", remiseIsPct = true))!!
        val draft = drafts.getDraft(id)!!
        assertEquals("10", draft.remiseInput)
        assertEquals(true, draft.remiseIsPct)
        // The card: 1 000 less 10 %
        assertEquals(900.0, draft.total, 0.0)

        drafts.upsert(id, snapshot("").copy(lines = lines, remiseInput = "150", remiseIsPct = false))
        drafts.getDraft(id)!!.let {
            assertEquals("150", it.remiseInput)
            assertEquals(false, it.remiseIsPct)
            assertEquals(850.0, it.total, 0.0)
        }
    }

    @Test
    fun aRemiseAloneIsWorthKeeping() {
        assertEquals(false, snapshot("").copy(remiseInput = "5").isEmpty)
        assertEquals(true, snapshot("").isEmpty)
    }

    @Test
    fun aTourneeVenteDraftKeepsItsRemise() = runBlocking {
        val tournees = TourneeVenteDraftRepository(db)
        val id = tournees.upsert(
            null,
            TourneeVenteDraftSnapshot(
                tourneeId = 1, clientId = 1, clientName = "AHMED", lines = emptyList(), note = "", montantPaye = "",
                userName = "", lastStep = "validation", remiseInput = "7.5", remiseIsPct = true,
            )
        )!!
        tournees.getDraft(id)!!.let {
            assertEquals("7.5", it.remiseInput)
            assertEquals(true, it.remiseIsPct)
        }
    }
}
