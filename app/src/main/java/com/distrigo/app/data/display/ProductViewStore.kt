package com.distrigo.app.data.display

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** How a list of products is drawn: rows, or a grid of cards with their photos. */
enum class ProductView(val key: String) {
    LIST("list"),
    GRID("grid");

    val isGrid: Boolean get() = this == GRID

    companion object {
        /** A stored key. Nothing stored yet, or a key this version does not know, is the list: what the app always opened in. */
        fun fromKey(key: String?): ProductView = entries.firstOrNull { it.key == key } ?: LIST

        fun of(isGrid: Boolean): ProductView = if (isGrid) GRID else LIST
    }
}

/**
 * « Vue par défaut des produits » (Paramètres › Préférences; docs/product_grid_plan.md): the view Produits, Stock Camion
 * and the four form pickers open in.
 *
 * This phone's, as « Langue » is: each rep chooses on their own phone, so it is kept in the phone's preferences and not
 * in the business's database, and no backup carries it (G-D2, owner 2026-12-05). Read from disk once, at injection, as
 * PrintSettingsStore does; every later read is the cached value.
 */
@Singleton
class ProductViewStore @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val state = MutableStateFlow(ProductView.fromKey(prefs.getString(KEY_DEFAULT, null)))

    /** The default view, and each change to it. */
    val view: StateFlow<ProductView> = state.asStateFlow()

    fun set(view: ProductView) {
        prefs.edit().putString(KEY_DEFAULT, view.key).apply()
        state.value = view
    }

    private companion object {
        const val PREFS = "product_view"
        const val KEY_DEFAULT = "default_view"
    }
}
