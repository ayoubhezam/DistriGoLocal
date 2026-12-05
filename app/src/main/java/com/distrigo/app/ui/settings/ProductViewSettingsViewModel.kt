package com.distrigo.app.ui.settings

import androidx.lifecycle.ViewModel
import com.distrigo.app.data.display.ProductView
import com.distrigo.app.data.display.ProductViewStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** « Vue par défaut des produits » in Paramètres: the view every product list opens in, on this phone. */
@HiltViewModel
class ProductViewSettingsViewModel @Inject constructor(
    private val store: ProductViewStore,
) : ViewModel() {

    val view: StateFlow<ProductView> = store.view

    fun choose(view: ProductView) = store.set(view)
}
