package com.distrigo.app.ui.tournees

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.distrigo.app.data.model.Client
import com.distrigo.app.data.model.Product
import com.distrigo.app.data.model.TourneeVenteDraft
import com.distrigo.app.data.model.TourneeVenteDraftLine
import com.distrigo.app.data.model.TourneeVenteDraftSnapshot
import com.distrigo.app.data.repository.BusinessSettingsRepository
import com.distrigo.app.data.repository.ProductRepository
import com.distrigo.app.data.repository.TourneeVenteDraftRepository
import com.distrigo.app.ui.common.DraftAutosave
import com.distrigo.app.ui.common.DraftAutosaveHost
import com.distrigo.app.ui.common.SessionPhase
import dagger.hilt.android.lifecycle.HiltViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.distrigo.app.data.local.paging.ProductListQuery
import com.distrigo.app.data.local.paging.ProductSort
import com.distrigo.app.ui.common.PagedProductList
import com.distrigo.app.ui.common.debouncedSearch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.distrigo.app.ui.purchases.ProductListFilters
import com.distrigo.app.ui.purchases.toListQuery
import com.distrigo.app.data.local.paging.PriceColumn
import kotlinx.coroutines.flow.combine
import androidx.compose.runtime.snapshotFlow

/**
 * Owns one pass through the Tournée Vente form: the form's own state, whether this pass is new or
 * resumed, and the autosave that keeps a Brouillon behind it.
 *
 * Scoped to the form graph's back stack entry, like its two siblings, and for the same two reasons:
 * a process-death return finds the handle saying a session was already started and restores from
 * the draft silently, while leaving the graph destroys the handle so the next entry is free to ask
 * "Reprendre ou recommencer ?".
 *
 * ### Thinner than the other two, deliberately
 *
 * The tournée form is create-only — its graph takes no `venteId` and it calls `createVente`. There
 * is no committed record to be an unsaved edit of, so there is no prefill-from-source, no base
 * fingerprint, no conflict check and no OBSOLÈTE state. [isEdit] is constantly false and
 * [baseFingerprint] constantly null, which is what makes the shared [DraftAutosave] fall through
 * to its new-record path: emptiness decides whether a write happens.
 *
 * ### Two things it has that the others do not
 *
 * A van sells from what is on the van. A draft resumed an hour later can name a product that has
 * since been deleted, exactly as the other two can — and it can also ask for more of a product than
 * is left in the camion, because the goods it wanted were sold to somebody else in the meantime.
 * Both are resolved at [hydrate] and published as blocks, so the form can mark the offending line
 * and refuse to commit rather than failing inside the save transaction.
 *
 * [TourneeViewModel] keeps the tournées, their clients, and the commands that act on them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TourneeVenteFormSessionViewModel @Inject constructor(
    private val draftRepository  : TourneeVenteDraftRepository,
    private val productRepository: ProductRepository,
    businessSettings             : BusinessSettingsRepository,
    private val savedState       : SavedStateHandle,
    pilot                        : com.distrigo.app.data.pilot.PilotIdentitySource,
    locationSource               : com.distrigo.app.data.pilot.LocationSource,
) : ViewModel(), DraftAutosaveHost<TourneeVenteDraftSnapshot> {

    // ── Where the bon is made (Business pilot, docs/p1_plan.md P1.5) ─────────
    // Only on a « Vendeur » phone; a manager's phone and every Solo phone never ask for a location.

    private val locator: com.distrigo.app.data.pilot.BonLocator? =
        if (pilot.current().role == com.distrigo.app.data.pilot.PilotRole.REP) com.distrigo.app.data.pilot.BonLocator(locationSource)
        else null

    /** Whether this sale wants a position: Android's permission prompt is shown only then. */
    val locatesBon: Boolean get() = locator != null

    /** Android's permission prompt was shown during this sale (once per sale, whatever its answer). */
    var locationAsked: Boolean
        get() = savedState.get<Boolean>(KEY_LOCATION_ASKED) == true
        set(value) { savedState[KEY_LOCATION_ASKED] = value }

    /** The one location request: when the client is known, and again after Android's prompt. */
    fun locateBon() { locator?.start() }

    /** At save: where the bon was made, or why that is unknown; null when this phone does not locate bons. */
    fun bonPlace(): com.distrigo.app.data.pilot.BonPlace? = locator?.place()

    override fun onCleared() {
        locator?.stop()
        super.onCleared()
    }

    /** The largest remise allowed, in % of the lines; null for none. The repository checks it again on save. */
    val remiseMaxPct: StateFlow<Double?> = businessSettings.observeRemiseMaxPct()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ── Form state ───────────────────────────────────────────────────────────

    private val _formClient = MutableStateFlow<Client?>(null)
    val formClient: StateFlow<Client?> = _formClient

    private val _formCartItems = MutableStateFlow<List<TourneeVenteCartItem>>(emptyList())
    val formCartItems: StateFlow<List<TourneeVenteCartItem>> = _formCartItems

    private val _formNote = MutableStateFlow("")
    val formNote: StateFlow<String> = _formNote

    private val _formMontantPaye = MutableStateFlow("")
    val formMontantPaye: StateFlow<String> = _formMontantPaye

    // The remise on the whole sale, as typed, and whether in % (docs/remise_plan.md)
    private val _formRemiseInput = MutableStateFlow("")
    val formRemiseInput: StateFlow<String> = _formRemiseInput
    private val _formRemiseIsPct = MutableStateFlow(false)
    val formRemiseIsPct: StateFlow<Boolean> = _formRemiseIsPct
    fun setFormRemiseInput(value: String) { _formRemiseInput.value = value }
    fun setFormRemiseIsPct(value: Boolean) { _formRemiseIsPct.value = value }


    fun setFormClient(client: Client?) { _formClient.value = client }

    fun setFormCartItems(items: List<TourneeVenteCartItem>) {
        _formCartItems.value = items
        pruneBlocks(items.map { it.product.id })
    }

    // ── Step 02: the product list, and the cart kept current ────────────────

    // Step 02's list, its search and its filters are the Tournées section's — see TourneeViewModel.camionProducts.

    init {
        // The client known (picked, set by the tournée, or from a resumed draft): the location request starts
        if (locator != null) {
            viewModelScope.launch { _formClient.collect { if (it != null) locator.start() } }
        }
        // A cart line's camion stock can move elsewhere (a chargement, a perte) while a sale is being
        // written; the stepper's ceiling and "Disponible" line follow it. UX only — createVente
        // re-checks the camion at save time regardless. Only the cart's own products are watched.
        viewModelScope.launch {
            _formCartItems
                .map { items -> items.map { it.product.id }.toSet() }
                .distinctUntilChanged()
                .flatMapLatest { ids -> if (ids.isEmpty()) emptyFlow() else productRepository.observeProductsByIds(ids) }
                .collect { fresh -> resyncCart(fresh) }
        }
    }

    /** Each line's product replaced by its [fresh] copy when its camion stock moved; unchanged otherwise. */
    private fun resyncCart(fresh: List<Product>) {
        if (fresh.isEmpty()) return
        val byId = fresh.associateBy { it.id }
        var changed = false
        val resynced = _formCartItems.value.map { ci ->
            val product = byId[ci.product.id] ?: return@map ci
            if (product.camion_stock == ci.product.camion_stock) {
                ci
            } else {
                changed = true
                ci.copy(product = product)
            }
        }
        if (changed) setFormCartItems(resynced)
    }

    fun setFormNote(note: String) { _formNote.value = note }
    fun setFormMontantPaye(value: String) { _formMontantPaye.value = value }

    // ── Session state ────────────────────────────────────────────────────────

    private val _phase = MutableStateFlow(SessionPhase.UNDECIDED)
    val phase: StateFlow<SessionPhase> = _phase

    /**
     * Products a restored draft names that are no longer in the catalogue. Their cart lines still
     * render, from the name the draft stored, but the sale cannot be confirmed until they are
     * removed — dropping them silently would change a total the user remembers.
     */
    private val _missingProductIds = MutableStateFlow<Set<Int>>(emptySet())
    val missingProductIds: StateFlow<Set<Int>> = _missingProductIds

    /**
     * Products the draft asks for more of than the camion still holds.
     *
     * The tournée form enforces a hard ceiling live — its stepper will not go past what is on the
     * van — but a draft is written before that ceiling moves and read after. Selling the stock to
     * somebody else in between is not an error, it is Tuesday, so the resumed form says so on the
     * line and blocks the save rather than letting `createVente`'s camion pre-check throw at the
     * end of the flow.
     */
    private val _overStockProductIds = MutableStateFlow<Set<Int>>(emptySet())
    val overStockProductIds: StateFlow<Set<Int>> = _overStockProductIds

    /**
     * Drops ids whose cart line has gone, for both blocks.
     *
     * Only [hydrate] can *discover* either problem — each needs a live catalogue lookup — so this
     * never adds to a set. It only lets a block lift when the user does the thing the cart line
     * asks of them, which is the whole point: without it, removing the line left the id behind and
     * the form stayed un-saveable with no way out that anything on screen suggested.
     *
     * An over-stock line can also be fixed by lowering its quantity rather than removing it, and
     * that is handled where the quantity changes — see [reviseOverStock].
     */
    private fun pruneBlocks(presentIds: Collection<Int>) {
        val present = presentIds.toSet()
        if (_missingProductIds.value.isNotEmpty()) {
            _missingProductIds.value = _missingProductIds.value intersect present
        }
        if (_overStockProductIds.value.isNotEmpty()) {
            _overStockProductIds.value = _overStockProductIds.value intersect present
        }
    }

    /**
     * Re-checks the over-stock block against what the cart now asks for.
     *
     * Called by the cart step when a quantity changes: unlike a deleted product, this block has a
     * second, better cure than removing the line — asking for less. `product.camion_stock` is the
     * live figure the products step keeps re-synced, so this compares against the truck as it is
     * now rather than as it was at hydrate.
     */
    fun reviseOverStock() {
        if (_overStockProductIds.value.isEmpty()) return
        _overStockProductIds.value = _formCartItems.value
            .filter { it.quantity > it.product.camion_stock }
            .map { it.product.id }
            .toSet()
    }

    /**
     * Synchronous guard against double entry. During a navigation transition the outgoing and
     * incoming destinations are both composed, so [beginOrResumeSession] can be called twice before
     * the coroutine it launches has moved [_phase] off UNDECIDED.
     */
    private var entering = false

    /** The draft row this session owns, once it has one. Null until the form is first dirtied. */
    val draftId: Int? get() = savedState[KEY_DRAFT_ID]

    private val tourneeId: Int get() = savedState[KEY_TOURNEE_ID] ?: 0

    // ── Autosave ─────────────────────────────────────────────────────────────

    private val autosave = DraftAutosave(
        host    = this,
        scope   = viewModelScope,
        signals = listOf(_formClient, _formCartItems, _formNote, _formMontantPaye, _formRemiseInput, _formRemiseIsPct)
    )

    /** Writes the current form now rather than waiting out the debounce. */
    fun flushDraft() = autosave.flush()

    // ── DraftAutosaveHost ────────────────────────────────────────────────────

    /** Always null: create-only, so there is never a base to have diverged from. */
    override val baseFingerprint: String? get() = null

    override var draftRowId: Int?
        get()      = savedState[KEY_DRAFT_ID]
        set(value) { savedState[KEY_DRAFT_ID] = value }

    /** Always false, for the same reason [baseFingerprint] is always null. */
    override fun isEdit(snapshot: TourneeVenteDraftSnapshot) = false

    override fun isEmpty(snapshot: TourneeVenteDraftSnapshot) = snapshot.isEmpty

    /**
     * Never consulted — [DraftAutosave] only fingerprints an edit session, and this one is never
     * an edit. Returning the empty string rather than hashing something is the honest answer: there
     * is no base to compare a hash against.
     */
    override fun fingerprintOf(snapshot: TourneeVenteDraftSnapshot) = ""

    override suspend fun upsertDraft(existing: Int?, snapshot: TourneeVenteDraftSnapshot): Int? =
        draftRepository.upsert(existing, snapshot)

    override suspend fun deleteDraft(id: Int) = draftRepository.delete(id)

    override fun snapshot() = TourneeVenteDraftSnapshot(
        tourneeId   = tourneeId,
        clientId    = _formClient.value?.id,
        clientName  = _formClient.value?.name,
        lines       = _formCartItems.value.map { it.toDraftLine() },
        note        = _formNote.value,
        montantPaye = _formMontantPaye.value,
        userName    = "",   // "Effectué par" is hidden until it comes from the user profile
        lastStep    = savedState[KEY_LAST_STEP] ?: "",
        remiseInput = _formRemiseInput.value,
        remiseIsPct = _formRemiseIsPct.value
    )

    fun setLastStep(route: String) { savedState[KEY_LAST_STEP] = route }

    // ── Session entry ────────────────────────────────────────────────────────

    /**
     * The single entry point the graph calls on arrival. Idempotent across recomposition, and
     * across process death — which is the point.
     *
     * As in the other two flows, nothing here decides whether to prompt. That happens upstream at
     * the FAB or the draft card, before this graph is entered; a process-death return re-enters
     * without passing through those, so it cannot prompt — not by choosing not to, but because
     * there is no code here that could.
     *
     * @param tourneeId the round this sale belongs to. Recorded on the session because every draft
     *                  write needs it and the graph's arguments are not reachable from here.
     * @param clientId  a client chosen before the form opened (tapping a client circle), or null.
     * @param draftId   a Brouillon to resume, or null to start clean.
     */
    fun beginOrResumeSession(tourneeId: Int, clientId: Int?, draftId: Int?) {
        if (entering || _phase.value != SessionPhase.UNDECIDED) return
        entering = true

        savedState[KEY_TOURNEE_ID] = tourneeId

        if (savedState.get<Boolean>(KEY_STARTED) == true) {
            restoreAfterProcessDeath(clientId)
            return
        }
        savedState[KEY_STARTED] = true

        viewModelScope.launch {
            when {
                draftId != null -> {
                    draftRepository.getDraft(draftId)?.let { draft ->
                        savedState[KEY_DRAFT_ID] = draft.id
                        hydrate(draft)
                    }
                    arm()
                }

                else -> {
                    resetForm()
                    if (clientId != null) preselectClient(clientId)
                    arm()
                }
            }
        }
    }

    /**
     * Comes back from a kill with the same draft row and the same content, and no dialog.
     *
     * The row id survives on the handle, so the draft is re-read rather than re-created. If it is
     * gone — committed on another path, or deleted from the Brouillons screen — the form falls back
     * to a clean start rather than resurrecting a row that no longer exists.
     */
    private fun restoreAfterProcessDeath(clientId: Int?) {
        viewModelScope.launch {
            val id    = savedState.get<Int>(KEY_DRAFT_ID)
            val draft = id?.let { draftRepository.getDraft(it) }
            if (draft != null) {
                hydrate(draft)
            } else {
                savedState[KEY_DRAFT_ID] = null
                resetForm()
                if (clientId != null) preselectClient(clientId)
            }
            arm()
        }
    }

    private suspend fun preselectClient(clientId: Int) {
        _formClient.value = productRepository.getClientById(clientId)
    }

    // ── Hydration ────────────────────────────────────────────────────────────

    /**
     * Rebuilds cart lines from stored lines, taking the [Product] live from the catalogue and the
     * quantity and price from the draft. What the user negotiated comes back exactly as they left
     * it; what belongs to the catalogue — the name, the unit, and above all `camion_stock` — comes
     * back current.
     *
     * Both blocks are decided here, and only here, because both need the live catalogue.
     */
    private suspend fun hydrate(draft: TourneeVenteDraft) {
        val products  = productRepository.getLiveProductsByIds(draft.lines.map { it.product_id }).associateBy { it.id }
        val missing   = mutableSetOf<Int>()
        val overStock = mutableSetOf<Int>()

        _formClient.value = draft.clientId?.let { id ->
            productRepository.getClientById(id)
        }

        _formCartItems.value = draft.lines.map { line ->
            val product = products[line.product_id] ?: run {
                missing += line.product_id
                placeholderProduct(line)
            }
            if (line.product_id !in missing && line.quantity > product.camion_stock) {
                overStock += line.product_id
            }
            TourneeVenteCartItem(
                product   = product,
                quantity  = line.quantity,
                unitPrice = line.unit_price
            )
        }

        _missingProductIds.value   = missing
        _overStockProductIds.value = overStock
        _formNote.value            = draft.note
        _formMontantPaye.value     = draft.montantPaye
        _formRemiseInput.value     = draft.remiseInput
        _formRemiseIsPct.value     = draft.remiseIsPct
    }

    /** Keeps a deleted product's line visible and named instead of dropping it. */
    private fun placeholderProduct(line: TourneeVenteDraftLine) = Product(
        id             = line.product_id,
        name           = line.product_name,
        barcode        = null,
        selling_price  = line.unit_price,
        purchase_price = 0.0,
        stock          = 0.0,
        min_stock      = 0.0,
        unit_type      = line.unit_type,
        packages       = 0,
        pack_size      = 0,
        has_expiry     = 0,
        expiry_date    = null,
        image_uri      = null,
        category_name  = null,
        category_id    = null,
        supplier_name  = null,
        supplier_id    = null,
        camion_stock   = 0.0
    )

    private fun TourneeVenteCartItem.toDraftLine() = TourneeVenteDraftLine(
        product_id   = product.id,
        product_name = product.name,
        unit_type    = product.unit_type,
        quantity     = quantity,
        unit_price   = unitPrice
    )

    private fun resetForm() {
        _formClient.value          = null
        _formCartItems.value       = emptyList()
        _formNote.value            = ""
        _formMontantPaye.value     = ""
        _formRemiseInput.value     = ""
        _formRemiseIsPct.value     = false
        _missingProductIds.value   = emptySet()
        _overStockProductIds.value = emptySet()
    }

    private fun arm() {
        autosave.arm()
        _phase.value = SessionPhase.READY
    }

    /**
     * Called after the sale commits. The draft row is already gone — deleted inside the same
     * transaction — so this only clears the session's memory of it, keeping the handle from
     * pointing at an id that no longer exists if the graph is re-entered.
     */
    /**
     * Runs [save] once no draft write can land after it: autosave stops taking changes and the write in progress, if
     * any, finishes first (DATA-01). [save] ends in [onCommitted], or in [onCommitFailed] when it is refused.
     */
    fun beforeCommit(save: () -> Unit) {
        viewModelScope.launch {
            autosave.hold()
            save()
        }
    }

    /** The save [beforeCommit] started was refused: the form is still being edited, and its draft kept current. */
    fun onCommitFailed() = autosave.release()

    fun onCommitted() {
        autosave.disarm()
        savedState[KEY_DRAFT_ID] = null
    }

    private companion object {
        const val KEY_STARTED    = "tv_session_started"
        const val KEY_DRAFT_ID   = "tv_session_draft_id"
        const val KEY_LAST_STEP  = "tv_session_last_step"
        const val KEY_TOURNEE_ID = "tv_session_tournee_id"
        const val KEY_LOCATION_ASKED = "tv_session_location_asked"
    }
}
