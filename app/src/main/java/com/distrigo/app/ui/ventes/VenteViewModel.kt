package com.distrigo.app.ui.ventes

import com.distrigo.app.data.local.paging.PriceColumn
import com.distrigo.app.ui.purchases.toListQuery
import com.distrigo.app.ui.common.ProductPicker
import com.distrigo.app.data.model.DraftBaseState
import com.distrigo.app.data.model.Remise
import com.distrigo.app.data.model.Vente
import com.distrigo.app.data.model.VenteDraft
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.data.repository.VenteDraftRepository
import com.distrigo.app.ui.common.extractErrorMessage
import androidx.compose.runtime.snapshotFlow
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.distrigo.app.data.local.dao.VenteClientChoice
import com.distrigo.app.data.local.paging.VenteListQuery
import com.distrigo.app.data.time.BusinessDates
import com.distrigo.app.ui.common.VenteListFilters
import com.distrigo.app.ui.common.debouncedSearch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import com.distrigo.app.data.display.ProductViewStore

@HiltViewModel
class VenteViewModel @Inject constructor(
    private val repository: ProductRepository,
    private val draftRepository: VenteDraftRepository,
    productViews: ProductViewStore,
) : ViewModel() {

    /** Why this phone may not edit or delete the document (docs/p1_plan.md P1.6); null when it may. */
    suspend fun lockOf(kind: com.distrigo.app.data.pilot.LockedDocument, id: Int): com.distrigo.app.data.pilot.LockReason? =
        repository.documentLock(kind, id)

    /**
     * Step 02 of a dépôt sale: the products, searched and filtered. Held here, for the section the
     * form opens from, so its cached pages are there on a sale's first frame — see ProductPicker.
     */
    val saleProducts = ProductPicker(viewModelScope, repository, productViews) { filters, search ->
        filters.toListQuery(search, priceColumn = PriceColumn.SELLING)
    }

    // ── Brouillons ──
    // Room-observed, so the "Brouillons (N)" chip and the list stay live while a draft is being
    // written from the form graph. Reads only — a draft is created and deleted by the session
    // ViewModel and by the commit transaction, never from here.
    val drafts: StateFlow<List<VenteDraft>> = draftRepository.observeDrafts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val draftCount: StateFlow<Int> = draftRepository.observeCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** The pending edit draft for a vente, if any. Every route into edit mode has to ask first. */
    suspend fun draftForVente(venteId: Int): VenteDraft? = draftRepository.draftForVente(venteId)

    /** Whether a draft can still be applied, once its vente has been re-read. */
    suspend fun resolveDraftBase(draft: VenteDraft): DraftBaseState =
        draftRepository.resolveBaseState(draft)

    fun deleteDraft(id: Int) { viewModelScope.launch { draftRepository.delete(id) } }

    /** Deletes every selected draft in one statement. Empty input is a no-op. */
    fun deleteDrafts(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { draftRepository.deleteAll(ids.toList()) }
    }

    private val _selectedVente = MutableStateFlow<Vente?>(null)
    val selectedVente: StateFlow<Vente?> = _selectedVente

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    // Form state (client / cart / note / userName / montantPaye) used to live here, shared across
    // the vente_form_graph destinations. It moved to VenteFormSessionViewModel, which is scoped to
    // that graph's back stack entry instead of to the whole tab — so it is destroyed when the user
    // leaves the form rather than lingering until the tab goes away, and its SavedStateHandle
    // survives process death. This ViewModel keeps the list, the detail, the commands and the
    // filters.

    // -- The list --
    //
    // Paged from the database a screenful at a time, filtered and searched in SQL, and live: Room
    // invalidates the pages when a sale changes anywhere, so no command below has to reload it.

    /** The search and the filter sheet, as the query they ask for. The search waits for typing to pause. */
    private val listQuery: Flow<VenteListQuery> = combine(
        snapshotFlow {
            VenteListFilters(filterStatus, filterPaymentStatus, filterClientId, filterDateFrom, filterDateTo)
        },
        debouncedSearch { searchQuery },
    ) { filters, search -> filters.toListQuery(search) }
        .distinctUntilChanged()

    /** The dépôt's sales, newest first, with a header row before each day's first sale. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedVentes: Flow<PagingData<VentesListItem>> = listQuery
        .flatMapLatest { repository.pageVentes(it) }
        .map { page -> page.map<Vente, VentesListItem> { VentesListItem.Sale(it) }.withDayHeaders() }
        .cachedIn(viewModelScope)

    /** How many sales the search and filters match - null until the first count lands. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val venteCount: StateFlow<Int?> = listQuery
        .flatMapLatest { repository.observeVenteCount(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The client filter's choices: every client with a dépôt sale. */
    val venteClients: StateFlow<List<VenteClientChoice>> = repository.observeVenteClients("depot")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** One sale, live, for the detail screen: loading, found, or gone. */
    fun observeVente(id: Int): Flow<VenteLookup> =
        repository.observeVente(id).map { vente -> vente?.let { VenteLookup.Found(it) } ?: VenteLookup.Gone }

    fun loadVenteDetail(id: Int) {
        viewModelScope.launch {
            try {
                _selectedVente.value = repository.getVente(id)
            } catch (e: Exception) {
                android.util.Log.e("DISTRIGO", "vente detail error: ${e.message}")
            }
        }
    }

    fun createVente(
        clientId    : Int,
        tourneeId   : Int?,
        source      : String,
        items       : List<Map<String, Any?>>,
        note        : String?,
        montantPaye : Double,
        userName    : String? = null,
        draftId     : Int? = null,
        /** A `tournee_vente_drafts` row to delete inside the sale's own transaction. */
        tourneeDraftId : Int? = null,
        /** The remise on the whole sale, as typed (docs/remise_plan.md). No default: each form says what it holds. */
        remise      : Remise.Typed,
        /** A rep's tournée sale: where it was made (docs/p1_plan.md P1.5). Null from the other forms. */
        place       : com.distrigo.app.data.pilot.BonPlace? = null,
        onSuccess   : () -> Unit,
        onError     : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.createVente(
                    clientId, tourneeId, source, items, note, montantPaye, userName, draftId, tourneeDraftId,
                    remise = remise, place = place,
                )
                onSuccess()
            } catch (e: Exception) {
                onError(extractErrorMessage(e))
            }
        }
    }
    /** The sale as saved right now, lines included — what an edit is compared against before it is saved. */
    fun loadSavedVente(id: Int, onLoaded: (Vente?) -> Unit) {
        viewModelScope.launch { onLoaded(runCatching { repository.getVente(id) }.getOrNull()) }
    }

    fun updateVente(
        id          : Int,
        clientId    : Int,
        items       : List<Map<String, Any?>>,
        note        : String?,
        montantPaye : Double,
        userName    : String? = null,
        draftId     : Int? = null,
        /** The remise as the edit form holds it (docs/remise_plan.md). No default: each form says what it holds. */
        remise      : Remise.Typed,
        onSuccess   : () -> Unit,
        onError     : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.updateVente(id, clientId, items, note, montantPaye, userName, draftId, remise = remise)
                loadVenteDetail(id)
                onSuccess()
            } catch (e: Exception) {
                onError(extractErrorMessage(e))
            }
        }
    }

    fun undeliverVente(id: Int, onSuccess: () -> Unit = {}, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                repository.undeliverVente(id)
                onSuccess()
            } catch (e: Exception) {
                onError(extractErrorMessage(e))
            }
        }
    }

    fun deliverVente(
        id        : Int,
        onSuccess : () -> Unit,
        onError   : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.deliverVente(id)
                onSuccess()
            } catch (e: Exception) {
                onError(extractErrorMessage(e))
            }
        }
    }

    fun deleteVente(
        id        : Int,
        onSuccess : () -> Unit,
        onError   : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.deleteVente(id)
                onSuccess()
            } catch (e: Exception) {
                onError(extractErrorMessage(e))
            }
        }
    }


    // ── Filter state ──
    var searchQuery          by mutableStateOf("")
    var filterStatus         by mutableStateOf<String?>(null)
    var filterPaymentStatus  by mutableStateOf<String?>(null)
    var filterClientId       by mutableStateOf<Int?>(null)
    var filterDateFrom       by mutableStateOf<String?>(null)
    var filterDateTo         by mutableStateOf<String?>(null)

    fun clearAllFilters() {
        searchQuery         = ""
        filterStatus        = null
        filterPaymentStatus = null
        filterClientId      = null
        filterDateFrom      = null
        filterDateTo        = null
    }
}

/** A row of the Ventes list: a day's header, or a sale. */
sealed interface VentesListItem {
    data class DayHeader(val day: String) : VentesListItem
    data class Sale(val vente: Vente) : VentesListItem
}

/** The detail screen's sale: still being read, read, or no longer in the database. */
sealed interface VenteLookup {
    data object Loading : VenteLookup
    data class Found(val vente: Vente) : VenteLookup
    data object Gone : VenteLookup
}

/** The filter sheet in database terms: the dépôt's sales, the picked local days as instant bounds. */
private fun VenteListFilters.toListQuery(search: String): VenteListQuery {
    val (from, before) = BusinessDates.dayRangeBounds(dateFrom, dateTo)
    return VenteListQuery(
        source        = "depot",
        search        = search,
        status        = status,
        paymentStatus = paymentStatus,
        clientId      = clientId,
        createdFrom   = from,
        createdBefore = before,
    )
}

/** A header before the first sale of each local day, inserted between loaded rows as they load. */
private fun PagingData<VentesListItem>.withDayHeaders(): PagingData<VentesListItem> =
    insertSeparators { before, after ->
        val next = (after as? VentesListItem.Sale)?.vente ?: return@insertSeparators null
        val previous = (before as? VentesListItem.Sale)?.vente
        val day = BusinessDates.localDay(next.created_at)
        if (previous == null || BusinessDates.localDay(previous.created_at) != day) VentesListItem.DayHeader(day) else null
    }
