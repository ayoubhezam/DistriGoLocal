package com.distrigo.app.data.model

import com.distrigo.app.data.model.Remise.Applied
import com.distrigo.app.data.model.Remise.Problem
import com.distrigo.app.data.model.Remise.Typed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The remise on a whole bon (docs/remise_plan.md §5). */
class RemiseTest {

    /** A unit's net cost on a bon (R5, D5): the line's net over its quantity, to the centime, half up. */
    @Test
    fun aUnitCostsItsLinesNetOverItsQuantity() {
        assertEquals(99.0, Remise.unitCost(990.0, 10.0), 0.0)
        // 66,66 ÷ 4 = 16,665 → 16,67
        assertEquals(16.67, Remise.unitCost(66.66, 4.0), 0.0)
        assertEquals(33.33, Remise.unitCost(100.0, 3.0), 0.0)
        // A weighed line: 2,5 kg for 337,50
        assertEquals(135.0, Remise.unitCost(337.5, 2.5), 0.0)
        // No quantity, which a saved bon never has: the line as it is
        assertEquals(12.0, Remise.unitCost(12.0, 0.0), 0.0)
    }

    private fun da(value: Double) = Typed(value, isPercent = false)
    private fun pct(value: Double) = Typed(value, isPercent = true)

    // ── What it takes off ──

    @Test
    fun noRemiseLeavesTheTotal() {
        val applied = Remise.apply(Typed.NONE, 1_250.0)
        assertEquals(Applied(0.0, null), applied)
        assertEquals(1_250.0, Remise.net(1_250.0, applied), 0.0)
    }

    @Test
    fun anAmountInDaIsTakenOffAsTyped() {
        val applied = Remise.apply(da(150.0), 1_000.0)
        assertEquals(Applied(150.0, null), applied)
        assertEquals(850.0, Remise.net(1_000.0, applied), 0.0)
    }

    @Test
    fun aPercentageIsRoundedHalfUpToTheCentimeAndKept() {
        // 10 % of 1 234,56 is 123,456: 123,46 off, 1 111,10 to pay
        val applied = Remise.apply(pct(10.0), 1_234.56)
        assertEquals(Applied(123.46, 10.0), applied)
        assertEquals(1_111.10, Remise.net(1_234.56, applied), 0.0)
        // 2,5 % of 333,33 is 8,33325
        assertEquals(Applied(8.33, 2.5), Remise.apply(pct(2.5), 333.33))
    }

    @Test
    fun aPercentageFollowsNewLinesAndAnAmountStays() {
        // An edit: the lines went from 1 000 to 1 500
        assertEquals(150.0, Remise.apply(pct(10.0), 1_500.0).amount, 0.0)
        assertEquals(100.0, Remise.apply(da(100.0), 1_500.0).amount, 0.0)
    }

    @Test
    fun theNetIsExactToTheCentime() {
        // 0,1 + 0,2 in binary: the net must still be 0,07 off 0,3, not 0,22999…
        assertEquals(0.23, Remise.net(0.3, Applied(0.07, null)), 0.0)
        assertEquals(0.0, Remise.net(450.45, Applied(450.45, null)), 0.0)
    }

    // ── What may be saved ──

    @Test
    fun aRemiseIsNeverNegative() {
        assertEquals(Problem.NEGATIVE, Remise.problem(da(-1.0), 1_000.0, null))
        assertEquals(Problem.NEGATIVE, Remise.problem(pct(-5.0), 1_000.0, null))
        assertEquals(Problem.NEGATIVE, Remise.problem(da(Double.NaN), 1_000.0, null))
    }

    @Test
    fun aPercentageIsAtMostAHundred() {
        assertNull(Remise.problem(pct(100.0), 1_000.0, null))
        assertEquals(Problem.PERCENT_OVER_100, Remise.problem(pct(100.01), 1_000.0, null))
    }

    @Test
    fun aRemiseIsAtMostTheLinesTotal() {
        assertNull(Remise.problem(da(1_000.0), 1_000.0, null))
        assertEquals(Problem.OVER_TOTAL, Remise.problem(da(1_000.01), 1_000.0, null))
        // Free samples: nothing to take off
        assertNull(Remise.problem(Typed.NONE, 0.0, null))
        assertNull(Remise.problem(pct(10.0), 0.0, null))
        assertEquals(Problem.OVER_TOTAL, Remise.problem(da(1.0), 0.0, null))
    }

    @Test
    fun theBusinessMaximumHoldsInPercentAndInDa() {
        val max = 10.0
        assertNull(Remise.problem(pct(10.0), 1_000.0, max))
        assertEquals(Problem.OVER_MAXIMUM, Remise.problem(pct(10.5), 1_000.0, max))
        assertNull(Remise.problem(da(100.0), 1_000.0, max))
        assertEquals(Problem.OVER_MAXIMUM, Remise.problem(da(100.01), 1_000.0, max))
        // 10 % of 1 234,56 rounds to 123,46: that much in DA is still within the maximum
        assertNull(Remise.problem(da(123.46), 1_234.56, max))
        assertEquals(Problem.OVER_MAXIMUM, Remise.problem(da(123.47), 1_234.56, max))
        // No maximum set: only the total limits it
        assertNull(Remise.problem(pct(90.0), 1_000.0, null))
    }

    // ── Each line's share ──

    @Test
    fun theSharesAddUpToTheRemiseExactly() {
        val lines = listOf(333.33, 333.33, 333.34)
        val shares = Remise.spread(lines, 100.0)
        assertEquals(100.0, Amount.documentTotal(shares), 0.0)
        assertEquals(listOf(33.33, 33.33, 33.34), shares)
    }

    @Test
    fun theSharesFollowEachLinesWeight() {
        // 1 000 off lines adding up to 10 000: a tenth of each line
        assertEquals(listOf(200.0, 600.0, 200.0), Remise.spread(listOf(2_000.0, 6_000.0, 2_000.0), 1_000.0))
    }

    @Test
    fun theLeftoverCentimesGoToTheLinesCutTheMost() {
        // 0,10 over three equal lines: 3,33… centimes each; the one centime left goes to the first
        assertEquals(listOf(0.04, 0.03, 0.03), Remise.spread(listOf(10.0, 10.0, 10.0), 0.10))
        // 1,00 over 1 and 2: 33,33… and 66,66… centimes; the larger cut is the second line's
        assertEquals(listOf(0.33, 0.67), Remise.spread(listOf(1.0, 2.0), 1.0))
    }

    @Test
    fun nothingToSpreadGivesNothing() {
        assertEquals(listOf(0.0, 0.0), Remise.spread(listOf(100.0, 200.0), 0.0))
        assertEquals(listOf(0.0, 0.0), Remise.spread(listOf(0.0, 0.0), 0.0))
        assertEquals(emptyList<Double>(), Remise.spread(emptyList(), 10.0))
        assertEquals(listOf(120.0), Remise.spread(listOf(1_200.0), 120.0))
    }

    // ── A return from a discounted sale (R4) ──

    @Test
    fun eachLineIsWorthItsTotalLessItsShare() {
        // 2 600 of lines, 260 off: 1 100 → 990, 1 500 → 1 350
        assertEquals(listOf(990.0, 1_350.0), Remise.lineNets(listOf(1_100.0, 1_500.0), 260.0))
        assertEquals(listOf(1_100.0, 1_500.0), Remise.lineNets(listOf(1_100.0, 1_500.0), 0.0))
    }

    @Test
    fun aReturnRefundsTheNetInProportion() {
        // 10 sold for 990 net: 4 back is 396
        assertEquals(396.0, Remise.refund(990.0, 10.0, 0.0, 4.0), 0.0)
        // Then the 6 left: 594, the whole net between the two
        assertEquals(594.0, Remise.refund(990.0, 10.0, 4.0, 6.0), 0.0)
    }

    @Test
    fun returnedPieceByPieceTheRefundsAddUpToTheNet() {
        // 100 net over 3 pieces: 33,33 + 33,34 + 33,33, never 99,99 or 100,02
        val refunds = (0 until 3).map { Remise.refund(100.0, 3.0, it.toDouble(), 1.0) }
        assertEquals(listOf(33.33, 33.34, 33.33), refunds)
        assertEquals(100.0, Amount.documentTotal(refunds), 0.0)
        // A fractional quantity too: 2,5 kg of 7 kg for 1 234,56
        val first = Remise.refund(1_234.56, 7.0, 0.0, 2.5)
        val rest = Remise.refund(1_234.56, 7.0, 2.5, 4.5)
        assertEquals(1_234.56, Amount.documentTotal(listOf(first, rest)), 0.0)
    }

    // ── The form's field ──

    @Test
    fun aBlankFieldIsNoRemiseAndZeroTypedIsNoneEither() {
        val blank = Remise.entry(1_000.0, "", isPercent = false, maximumPercent = null)
        assertEquals(true, blank.valid)
        assertEquals(Applied.NONE, blank.applied)
        assertEquals(1_000.0, blank.net, 0.0)
        // « 0 » in % keeps no percentage: nothing to follow on an edit
        assertEquals(Applied.NONE, Remise.apply(pct(0.0), 1_000.0))
        assertEquals(Applied.NONE, Remise.entry(1_000.0, "0", isPercent = true, maximumPercent = null).applied)
    }

    @Test
    fun theFieldIsReadAsTyped() {
        val tenPercent = Remise.entry(1_000.0, "10", isPercent = true, maximumPercent = null)
        assertEquals(Applied(100.0, 10.0), tenPercent.applied)
        assertEquals(900.0, tenPercent.net, 0.0)
        // A French keyboard's comma
        assertEquals(Applied(12.5, null), Remise.entry(1_000.0, "12,5", isPercent = false, maximumPercent = null).applied)
    }

    @Test
    fun aFieldThatBreaksARuleTakesNothingOff() {
        val over = Remise.entry(1_000.0, "1500", isPercent = false, maximumPercent = null)
        assertEquals(Problem.OVER_TOTAL, over.problem)
        assertEquals(false, over.valid)
        assertEquals(Applied.NONE, over.applied)
        assertEquals(1_000.0, over.net, 0.0)
        val overMax = Remise.entry(1_000.0, "15", isPercent = true, maximumPercent = 10.0)
        assertEquals(Problem.OVER_MAXIMUM, overMax.problem)
        // Text a draft kept from before the field cleaned what was typed
        val unreadable = Remise.entry(1_000.0, "1.2.3", isPercent = false, maximumPercent = null)
        assertEquals(true, unreadable.unreadable)
        assertEquals(false, unreadable.valid)
        assertEquals(1_000.0, unreadable.net, 0.0)
    }

    @Test
    fun aSavedRemiseFillsTheFieldAsItWasTyped() {
        assertEquals("10" to true, Remise.inputOf(100.0, 10.0))
        assertEquals("2.5" to true, Remise.inputOf(8.33, 2.5))
        assertEquals("150" to false, Remise.inputOf(150.0, null))
        assertEquals("12.5" to false, Remise.inputOf(12.5, null))
        assertEquals("" to false, Remise.inputOf(0.0, null))
    }

    @Test
    fun aPercentageIsWrittenWithoutTrailingZeros() {
        assertEquals("10", Remise.percentFigure(10.0))
        assertEquals("7,5", Remise.percentFigure(7.50))
        assertEquals("2,25", Remise.percentFigure(2.25))
    }
}
