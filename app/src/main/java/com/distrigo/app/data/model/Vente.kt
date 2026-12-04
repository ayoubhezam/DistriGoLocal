package com.distrigo.app.data.model

data class Vente(
    val id             : Int,
    val client_id      : Int,
    val client_name    : String,
    val tournee_id     : Int?,
    val source         : String,
    val total          : Double,
    val montant_paye   : Double?,
    val status         : String,
    val note           : String?,
    val created_at     : String?,
    val items_count    : Int? = null,
    val items          : List<VenteItem>? = null,
    val client_image_uri: String? = null,    // ← جديد
    /** "Effectué par" — who made the sale. Null on sales recorded before it was stored. */
    val user_name      : String? = null,
    /** See [numberLabel]. */
    val numero         : String? = null,
    /** Still to be paid once the client's later payments are spent, oldest sales first (REP-02); null if unknown. */
    val reste          : Double? = null,
    /** The remise on the whole sale, in DA (docs/remise_plan.md): [total] is what is left once it is taken off. */
    val remise         : Double = 0.0,
    /** The percentage typed, when the remise was typed as one. */
    val remise_pct     : Double? = null
) {
    /** What the lines add up to, before the remise. */
    val gross: Double get() = Amount.documentTotal(listOf(total, remise))
}

data class VenteItem(
    val id           : Int,
    val product_id   : Int,
    val product_name : String,
    val unit_type    : String,
    val quantity     : Double,
    val unit_price   : Double,
    val total_price  : Double
)