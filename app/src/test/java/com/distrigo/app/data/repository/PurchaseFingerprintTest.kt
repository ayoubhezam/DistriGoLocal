package com.distrigo.app.data.repository

import com.distrigo.app.data.model.DraftLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The Achats form's fingerprint and the supplier's remise (docs/remise_plan.md, R5). */
class PurchaseFingerprintTest {

    private val lines = listOf(
        DraftLine(10, "Lait", 10.0, 110.0, 10.0, 1, false, null),
        DraftLine(20, "Huile", 2.0, 750.0, 2.0, 1, false, null),
    )

    private fun fingerprint(remise: Pair<String, Boolean>? = null) =
        if (remise == null) PurchaseFingerprint.of(1, "500.00", "", lines)
        else PurchaseFingerprint.of(1, "500.00", "", lines, remise)

    @Test
    fun noRemiseKeepsTheFingerprintFromBeforeRemises() {
        // A draft written before the update holds this one: it must still match its bon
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
