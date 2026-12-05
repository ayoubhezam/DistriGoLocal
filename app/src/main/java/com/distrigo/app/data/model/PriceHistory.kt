package com.distrigo.app.data.model

data class PriceHistory(
    val unit_cost     : Double,
    val date          : String,
    val created_at    : String,
    val supplier_name : String,
    /** The bon it was paid on; null for a price recorded before bons were linked (DB-01). */
    val purchase_order_id: Int? = null
)