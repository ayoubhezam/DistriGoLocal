package com.distrigo.app.data.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A remise on a whole bon (docs/remise_plan.md): typed in DA or as a percentage of the lines' total, it is taken off
 * that total. The document's `total` is then the net, what is left to pay (D1); the lines still add up to the gross,
 * `total + remise`.
 *
 * Pure rules, the same for the form (which says what is wrong on the field) and the repository (which refuses again
 * on save), as the stock rule's two layers.
 */
object Remise {

    /** What was typed: [value] DA off, or [value] % of the lines' total when [isPercent]. */
    data class Typed(val value: Double, val isPercent: Boolean) {
        companion object {
            /** No remise. */
            val NONE = Typed(0.0, isPercent = false)
        }
    }

    /**
     * A remise as a document stores it: [amount] DA off, and [percent] when it was typed as one (null when typed in
     * DA). A percentage keeps following the lines: an edit takes the same percentage of the new total.
     */
    data class Applied(val amount: Double, val percent: Double?) {
        companion object {
            val NONE = Applied(0.0, null)
        }
    }

    /** Why a remise cannot be saved. */
    enum class Problem { NEGATIVE, PERCENT_OVER_100, OVER_TOTAL, OVER_MAXIMUM }

    /**
     * The remise as a form holds it: [input] as typed (blank for none), a percentage when [isPercent], on lines adding up
     * to [gross]. What the totals block shows and what « Confirmer » saves.
     */
    data class Entry(val gross: Double, val input: String, val isPercent: Boolean, val typed: Typed?, val problem: Problem?) {
        /** Text that is not a number: the field says so, and the sale cannot be saved. */
        val unreadable: Boolean get() = typed == null
        /** It may be saved as it stands. */
        val valid: Boolean get() = typed != null && problem == null
        /** What it takes off: nothing while it is not valid. */
        val applied: Applied get() = typed?.takeIf { problem == null }?.let { apply(it, gross) } ?: Applied.NONE
        /** What is left to pay. */
        val net: Double get() = net(gross, applied)
    }

    /** [input] in the form's field, read as « Montant payé » reads its own (Amount.paidOrNull). */
    fun entry(gross: Double, input: String, isPercent: Boolean, maximumPercent: Double?): Entry {
        val typed = Amount.paidOrNull(input)?.let { Typed(it, isPercent) }
        return Entry(gross, input, isPercent, typed, typed?.let { problem(it, gross, maximumPercent) })
    }

    /**
     * What a form's field holds for a saved remise, and whether it is a percentage: the percentage when it was typed as
     * one, else the amount; blank for none.
     */
    fun inputOf(amount: Double, percent: Double?): Pair<String, Boolean> = when {
        percent != null -> Amount.inputText(percent) to true
        amount > 0      -> Amount.inputText(amount) to false
        else            -> "" to false
    }

    /** [typed] on lines adding up to [gross]: the amount to the centime (a percentage rounded half up), and the %. */
    fun apply(typed: Typed, gross: Double): Applied {
        // Nothing typed, in DA or in %, is no remise
        if (typed.value == 0.0) return Applied.NONE
        if (!typed.isPercent) return Applied(Amount.normalize(typed.value), null)
        val percent = normalizePercent(typed.value)
        val amount = BigDecimal.valueOf(gross).multiply(BigDecimal.valueOf(percent))
            .divide(HUNDRED, Amount.DECIMALS, RoundingMode.HALF_UP).toDouble()
        return Applied(amount, percent)
    }

    /** What is left to pay: [gross] less the remise, to the centime. */
    fun net(gross: Double, applied: Applied): Double =
        BigDecimal.valueOf(gross).subtract(BigDecimal.valueOf(applied.amount)).setScale(Amount.DECIMALS, RoundingMode.HALF_UP).toDouble()

    /**
     * The first rule [typed] breaks on lines adding up to [gross], or null: not negative, a percentage at most 100,
     * no more than the lines' total, and at most [maximumPercent] of it when the business set one.
     */
    fun problem(typed: Typed, gross: Double, maximumPercent: Double?): Problem? {
        if (!typed.value.isFinite() || typed.value < 0) return Problem.NEGATIVE
        if (typed.isPercent && typed.value > 100) return Problem.PERCENT_OVER_100
        val applied = apply(typed, gross)
        if (applied.amount > gross) return Problem.OVER_TOTAL
        if (maximumPercent != null) {
            val over = if (typed.isPercent) normalizePercent(typed.value) > maximumPercent
            // In DA: the most the maximum allows, to the centime, as a percentage would have rounded it
            else applied.amount > apply(Typed(maximumPercent, isPercent = true), gross).amount
            if (over) return Problem.OVER_MAXIMUM
        }
        return null
    }

    /**
     * Each line's share of [remise], in proportion to its total, to the centime: the shares add up to [remise]
     * exactly, the centimes rounding leaves going to the lines whose share was cut the most (the first such line on a
     * tie). What a line was really sold or bought for is its total less its share.
     */
    fun spread(lineTotals: List<Double>, remise: Double): List<Double> {
        val cents = toCents(remise)
        val weights = lineTotals.map { toCents(it).coerceAtLeast(0) }
        val whole = weights.sum()
        if (cents == 0L || whole == 0L) return lineTotals.map { 0.0 }
        // Exact shares in centimes: the floor of each, and what the floor cut off
        val exact = weights.map { BigDecimal.valueOf(cents).multiply(BigDecimal.valueOf(it)) }
        val floors = exact.map { it.divide(BigDecimal.valueOf(whole), 0, RoundingMode.FLOOR).toLong() }
        val cut = exact.mapIndexed { i, e -> e.subtract(BigDecimal.valueOf(floors[i]).multiply(BigDecimal.valueOf(whole))) }
        val left = (cents - floors.sum()).toInt()
        val extra = cut.indices.sortedWith(compareByDescending<Int> { cut[it] }.thenBy { it }).take(left).toSet()
        return floors.mapIndexed { i, f -> fromCents(f + if (i in extra) 1 else 0) }
    }

    /** What each line was really sold or bought for: its total less its share of [remise] ([spread]). */
    fun lineNets(lineTotals: List<Double>, remise: Double): List<Double> =
        lineTotals.zip(spread(lineTotals, remise)) { total, share ->
            BigDecimal.valueOf(total).subtract(BigDecimal.valueOf(share)).setScale(Amount.DECIMALS, RoundingMode.HALF_UP).toDouble()
        }

    /**
     * The cost of one unit of a line bought for [lineNet] after the bon's remise ([lineNets]), [quantity] units of it: to the
     * centime, half up, as the cost a receipt gives the product (docs/remise_plan.md, D5). [lineNet] as it is for a line with
     * no quantity, which a saved bon never has.
     */
    fun unitCost(lineNet: Double, quantity: Double): Double {
        if (!(quantity > 0)) return lineNet
        return BigDecimal.valueOf(lineNet).divide(BigDecimal.valueOf(quantity), Amount.DECIMALS, RoundingMode.HALF_UP).toDouble()
    }

    /**
     * What coming back of [quantity] refunds, of a line [sold] for [lineNet] after the remise, [returnedBefore] of it having
     * come back already: the net in proportion, counted on everything returned so far, so that the refunds of a line add
     * up to its net exactly once all of it has come back (docs/remise_plan.md, R4).
     */
    fun refund(lineNet: Double, sold: Double, returnedBefore: Double, quantity: Double): Double {
        if (sold <= 0) return 0.0
        fun upTo(returned: BigDecimal) = BigDecimal.valueOf(lineNet).multiply(returned)
            .divide(BigDecimal.valueOf(sold), Amount.DECIMALS, RoundingMode.HALF_UP)
        val before = BigDecimal.valueOf(returnedBefore)
        return upTo(before.add(BigDecimal.valueOf(quantity))).subtract(upTo(before)).toDouble()
    }

    /** A percentage as the fields keep one: two decimals. */
    fun normalizePercent(value: Double): Double =
        if (!value.isFinite()) value else BigDecimal.valueOf(value).setScale(Amount.DECIMALS, RoundingMode.HALF_UP).toDouble()

    /** A percentage's figure, without trailing zeros and with a decimal comma: `10`, `7,5`. See core.format.percentText. */
    fun percentFigure(value: Double): String =
        BigDecimal.valueOf(normalizePercent(value)).stripTrailingZeros().toPlainString().replace('.', ',')

    private val HUNDRED = BigDecimal.valueOf(100)

    private fun toCents(value: Double): Long = BigDecimal.valueOf(value).movePointRight(Amount.DECIMALS).setScale(0, RoundingMode.HALF_UP).toLong()

    private fun fromCents(cents: Long): Double = BigDecimal.valueOf(cents).movePointLeft(Amount.DECIMALS).toDouble()
}
