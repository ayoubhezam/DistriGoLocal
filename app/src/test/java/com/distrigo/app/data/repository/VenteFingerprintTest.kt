package com.distrigo.app.data.repository

import com.distrigo.app.data.model.VenteDraftLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The Dépôt Vente form's fingerprint and the remise (docs/remise_plan.md, R2). */
class VenteFingerprintTest {

    private val lines = listOf(VenteDraftLine(10, "Lait", "carton", 3.0, 100.0), VenteDraftLine(20, "Huile", "carton", 5.0, 100.0))

    private fun fingerprint(remise: Pair<String, Boolean>? = null) =
        if (remise == null) VenteFingerprint.of(1, "500.00", "", "", lines)
        else VenteFingerprint.of(1, "500.00", "", "", lines, remise)

    @Test
    fun noRemiseKeepsTheFingerprintFromBeforeRemises() {
        // A draft written before the update holds this one: it must still match its sale
        assertEquals(fingerprint(), fingerprint("" to false))
        assertEquals(fingerprint(), fingerprint("0" to true))
    }

    @Test
    fun aRemiseIsAnEdit() {
        assertNotEquals(fingerprint(), fingerprint("10" to true))
        // 10 % and 10 DA are not the same remise
        assertNotEquals(fingerprint("10" to true), fingerprint("10" to false))
    }

    @Test
    fun theSameRemiseWrittenTwoWaysIsTheSame() {
        assertEquals(fingerprint("10" to true), fingerprint("10.00" to true))
        assertEquals(fingerprint("12.5" to false), fingerprint("12.50" to false))
    }
}
