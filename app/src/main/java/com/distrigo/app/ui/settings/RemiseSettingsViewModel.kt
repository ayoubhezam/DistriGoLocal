package com.distrigo.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.distrigo.app.data.repository.BusinessSettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The business's « Remise maximale (%) »: [percent] null for no limit. */
data class RemiseMaximum(val percent: Double?)

/** « Remise maximale (%) » in Paramètres (docs/remise_plan.md, D4): the largest remise a sale may carry. */
@HiltViewModel
class RemiseSettingsViewModel @Inject constructor(
    private val settings: BusinessSettingsRepository,
) : ViewModel() {

    /** Null while it loads. */
    val maximum: StateFlow<RemiseMaximum?> =
        settings.observeRemiseMaxPct().map { RemiseMaximum(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** [percent] between 0 and 100, or null for no limit. */
    fun set(percent: Double?) {
        viewModelScope.launch { settings.setRemiseMaxPct(percent) }
    }
}
