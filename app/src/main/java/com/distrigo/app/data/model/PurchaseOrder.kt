package com.distrigo.app.data.model

data class PurchaseOrder(
    val id                 : Int,
    val date               : String,
    val total              : Double,
    val status             : String,
    val note               : String?,
    val supplier_id        : Int,
    val supplier_name      : String,
    val items_count        : Int? = null,
    val created_at         : String? = null,
    val items              : List<PurchaseOrderItem>? = null,
    val montant_paye       : Double? = null,
    val supplier_image_uri : String? = null,  // ← جديد
    /** See [numberLabel]. */
    val numero             : String? = null,
    /** Still to be paid once the supplier's later payments are spent, oldest bons first (REP-02); null if unknown. */
    val reste              : Double? = null,
    /** The supplier's remise on the whole bon, in DA (docs/remise_plan.md): [total] is what is left once it is taken off. */
    val remise             : Double = 0.0,
    /** The percentage typed, when the remise was typed as one. */
    val remise_pct         : Double? = null
) {
    /** What the lines add up to at the supplier's prices, before the remise. */
    val gross: Double get() = Amount.documentTotal(listOf(total, remise))
}