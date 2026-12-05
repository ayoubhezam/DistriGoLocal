package com.distrigo.app.ui.products

import com.distrigo.app.ui.common.userMessage

import com.distrigo.app.data.repository.ProductDuplicate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.distrigo.app.data.model.Product
import com.distrigo.app.data.repository.ProductRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.distrigo.app.data.model.Category
import com.distrigo.app.data.model.PriceHistory
import com.distrigo.app.data.model.Supplier
import com.distrigo.app.data.model.SousCategorie
import com.distrigo.app.data.model.Marque
import com.distrigo.app.data.model.ProductImage
import com.distrigo.app.data.model.PriceMovement
import com.distrigo.app.data.model.StockMovement
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.snapshotFlow
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.distrigo.app.data.local.paging.ProductListQuery
import com.distrigo.app.data.local.paging.ProductSort
import com.distrigo.app.ui.common.PagedProductList
import com.distrigo.app.ui.common.debouncedSearch
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import com.distrigo.app.ui.purchases.toListQuery as toStep2Query
import com.distrigo.app.data.local.paging.PriceColumn
import com.distrigo.app.R
import com.distrigo.app.core.text.UiText
import com.distrigo.app.core.text.AppStrings
import com.distrigo.app.data.local.entity.MAX_IMAGES_PER_PRODUCT
import com.distrigo.app.data.display.ProductViewStore
import kotlinx.coroutines.flow.drop

@HiltViewModel
class ProductViewModel @Inject constructor(
    private val repository: ProductRepository,
    private val productViews: ProductViewStore,
) : ViewModel() {

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /**
     * « Décharger le camion »: everything the truck holds of [product] back to the dépôt. It is the chargement form's
     * unload — a chargement whose one line goes `vers_depot` — so the stock moves through the same ledger and guard,
     * the total unchanged, and it stays allowed whatever the license (D4). The quantity is read afresh, not taken from
     * the list's copy. [onDone] gets what was unloaded, 0 when the truck held none of it.
     */
    fun unloadFromTruck(product: Product, onDone: (Double) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val quantity = repository.getLiveProduct(product.id)?.camion_stock ?: product.camion_stock
                if (quantity <= 0.0) return@launch onDone(0.0)
                repository.createChargement(
                    note  = null,
                    items = listOf(mapOf("product_id" to product.id, "quantity" to quantity, "direction" to "vers_depot"))
                )
                onDone(quantity)
            } catch (e: Exception) {
                onError(userMessage(e, com.distrigo.app.core.text.AppStrings.write(com.distrigo.app.core.text.UiText.Res(com.distrigo.app.R.string.products_unload_failed))))
            }
        }
    }

    // No whole-catalogue flow any more. Every screen reads what it shows: a page (pagedProducts,
    // PagedProductList), one product (observeProduct), a few by id, or a sum.

    private val _categories = MutableStateFlow<List<Category>>(emptyList())
    val categories: StateFlow<List<Category>> = _categories

    private val _sousCategories = MutableStateFlow<List<SousCategorie>>(emptyList())
    val sousCategories: StateFlow<List<SousCategorie>> = _sousCategories

    private val _marques = MutableStateFlow<List<Marque>>(emptyList())
    val marques: StateFlow<List<Marque>> = _marques

    // Observés depuis Room — mise à jour automatique à chaque écriture sur la table suppliers
    val suppliers: StateFlow<List<Supplier>> = repository.observeSuppliers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _priceHistory = MutableStateFlow<List<PriceHistory>>(emptyList())
    val priceHistory: StateFlow<List<PriceHistory>> = _priceHistory

    // -- Product gallery -----------------------------------------------------
    //
    // Keyed on the product being viewed rather than exposed as one flow, because the detail screen
    // is the only consumer and it only ever shows one product. flatMapLatest means opening a
    // second product cancels the first one's collection instead of leaving it running behind the
    // back stack.

    private val _galleryProductId = MutableStateFlow<Int?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val productImages: StateFlow<List<ProductImage>> =
        _galleryProductId
            .flatMapLatest { id ->
                if (id == null) flowOf(emptyList()) else repository.observeProductImages(id)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Points the gallery at a product. Called by the detail screen as it opens. */
    fun observeGalleryFor(productId: Int) { _galleryProductId.value = productId }

    /**
     * Adds picked photos to a product's gallery: one from the camera, several from the gallery.
     *
     * [onError] says what was left out and why — unreadable, already in the gallery, past the
     * ceiling — so a batch that partly lands says so rather than quietly dropping the rest.
     */
    fun addProductImages(
        productId  : Int,
        refs       : List<String>,
        unreadable : Int,
        onError    : (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val plan = if (refs.isEmpty()) null else repository.addProductImages(productId, refs)
                photosLeftOut(unreadable, plan)?.let(onError)
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    private fun photosLeftOut(unreadable: Int, plan: com.distrigo.app.data.model.ImageAddPlan?): String? {
        val parts = buildList {
            if (unreadable > 0) add(UiText.Plural(R.plurals.products_photos_unreadable, unreadable))
            if (plan != null && plan.duplicates > 0) add(UiText.Plural(R.plurals.products_photos_duplicates, plan.duplicates))
            if (plan != null && plan.overLimit > 0) {
                add(UiText.Plural(R.plurals.products_photos_over_limit, plan.overLimit, listOf(plan.overLimit, MAX_IMAGES_PER_PRODUCT)))
            }
        }
        return if (parts.isEmpty()) null else AppStrings.write(UiText.Joined(parts, separator = "\n"))
    }

    fun deleteProductImage(imageId: Int, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            try {
                repository.deleteProductImage(imageId)
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    fun setPrimaryProductImage(imageId: Int, onError: (String) -> Unit = {}) {
        viewModelScope.launch {
            try {
                repository.setPrimaryProductImage(imageId)
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    init {
        loadCategories()
        loadSousCategories()
        loadMarques()
    }

    fun deleteProduct(id: Int) {
        viewModelScope.launch {
            try {
                repository.deleteProduct(id)
            } catch (e: Exception) {
                _error.value = userMessage(e)
            }
        }
    }

    /** Whether another live product already has this name or one of these barcodes — asked of the database, not the list. */
    suspend fun duplicateOf(name: String, barcodes: List<String>, excludeId: Int): ProductDuplicate? =
        repository.duplicateOf(name, barcodes, excludeId)

    /** The first of [codes] another live product already has, or null. */
    suspend fun takenBarcode(codes: List<String>, excludeId: Int): String? =
        repository.takenBarcode(codes, excludeId)

    fun addProduct(
        product   : Map<String, Any?>,
        onSuccess : (Map<String, Any>) -> Unit,
        onError   : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val result = repository.addProduct(product)
                onSuccess(result)
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    fun updateProduct(
        id        : Int,
        product   : Map<String, Any?>,
        onSuccess : () -> Unit,
        onError   : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.updateProduct(id, product)
                onSuccess()
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    fun loadCategories() {
        viewModelScope.launch {
            try {
                _categories.value = repository.getCategories()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun addCategoryAndRefresh(
        name      : String,
        onSuccess : (Int) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val result = repository.addCategory(mapOf("name" to name, "sort_order" to 0))
                val newId  = (result["id"] as? Double)?.toInt() ?: 0
                loadCategories()
                onSuccess(newId)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun loadSousCategories() {
        viewModelScope.launch {
            try {
                _sousCategories.value = repository.getSousCategories()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun addSousCategorieAndRefresh(
        name       : String,
        categoryId : Int,
        onSuccess  : (Int) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val result = repository.addSousCategorie(
                    mapOf("name" to name, "category_id" to categoryId, "sort_order" to 0)
                )
                val newId  = (result["id"] as? Double)?.toInt() ?: 0
                loadSousCategories()
                onSuccess(newId)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun loadMarques() {
        viewModelScope.launch {
            try {
                _marques.value = repository.getMarques()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun addMarqueAndRefresh(
        name      : String,
        onSuccess : (Int) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val result = repository.addMarque(mapOf("name" to name, "sort_order" to 0))
                val newId  = (result["id"] as? Double)?.toInt() ?: 0
                loadMarques()
                onSuccess(newId)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun linkProductToSupplier(
        supplierId    : Int,
        productId     : Int,
        purchasePrice : Double,
        onSuccess     : () -> Unit,
        onError       : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.linkProductToSupplier(supplierId, productId, purchasePrice)
                onSuccess()
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    fun unlinkProductFromAllSuppliers(
        productId : Int,
        onSuccess : () -> Unit,
        onError   : (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                repository.unlinkProductFromAllSuppliers(productId)
                onSuccess()
            } catch (e: Exception) {
                onError(userMessage(e))
            }
        }
    }

    fun addSupplierAndRefresh(
        name      : String,
        phone     : String?,
        onSuccess : (Int) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val result = repository.addSupplier(mapOf(
                    "name"    to name,
                    "phone"   to phone,
                    "address" to null,
                    "note"    to null,
                    "balance" to 0.0
                ))
                val newId = (result["id"] as? Double)?.toInt() ?: 0
                onSuccess(newId)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    // ── Price history ────────────────────────────────────────────────────────
    //
    // The prices a product changed hands at, read from the bons and the ventes themselves. Held here
    // rather than in the screen so that opening a document and coming back finds the list, the
    // filters and the scroll as they were — this ViewModel is scoped to the Produits graph.

    private val _priceMovements = MutableStateFlow<List<PriceMovement>>(emptyList())
    val priceMovements: StateFlow<List<PriceMovement>> = _priceMovements

    private val _priceHistoryLoading = MutableStateFlow(false)
    val priceHistoryLoading: StateFlow<Boolean> = _priceHistoryLoading

    private val _priceHistoryError = MutableStateFlow<String?>(null)
    val priceHistoryError: StateFlow<String?> = _priceHistoryError

    /** What the price history screen is narrowed by. Survives a trip into a bon or a vente. */
    var priceFilters by mutableStateOf(PriceHistoryFilters())

    fun loadPriceMovements(productId: Int) {
        viewModelScope.launch {
            _priceHistoryLoading.value = true
            _priceHistoryError.value = null
            try {
                _priceMovements.value = repository.getPriceMovements(productId)
            } catch (e: Exception) {
                _priceMovements.value = emptyList()
                _priceHistoryError.value = userMessage(e)
            }
            _priceHistoryLoading.value = false
        }
    }

    private val _recentMovements = MutableStateFlow<List<StockMovement>>(emptyList())
    /** The product's latest stock movements, for the detail screen's short list. */
    val recentMovements: StateFlow<List<StockMovement>> = _recentMovements

    fun loadRecentMovements(productId: Int, count: Int = 4) {
        viewModelScope.launch {
            try {
                _recentMovements.value = repository.getRecentMovementsForProduct(productId, count)
            } catch (e: Exception) {
                _recentMovements.value = emptyList()
            }
        }
    }

    fun loadPriceHistory(productId: Int) {
        viewModelScope.launch {
            try {
                _priceHistory.value = repository.getProductPriceHistory(productId)
            } catch (e: Exception) {
                _priceHistory.value = emptyList()
            }
        }
    }

    // ── Filter, sort and view state ──
    // Held here, not in the screen, so the list comes back the way it was left after a detour
    // into a product or another tab — the ViewModel is scoped to the Produits graph, while the
    // screen's own `remember`s die with its composition. clearAllFilters() deliberately leaves
    // the search box, the sort order and the grid toggle alone: none of them is a filter chip.
    // ── The Produits list, paged ──
    //
    // Read a screenful at a time from a query that already applies the search, the sheet and the sort.
    // [products] above stays for the screens that still hold the whole catalogue; they move to paged
    // or by-id reads one at a time.

    /** The search, the sheet and the sort, as the query they ask for. The search waits for typing to pause. */
    @OptIn(FlowPreview::class)
    private val listQuery: Flow<ProductListQuery> = combine(
        snapshotFlow {
            ProductListFilters(
                categoryId      = filterCategoryId,
                sousCategorieId = filterSousCategorieId,
                marqueId        = filterMarqueId,
                supplierId      = filterSupplierId,
                unitType        = filterUnitType,
                stockLevel      = filterStockLevel,
                priceMin        = filterPriceMin,
                priceMax        = filterPriceMax,
                expiringSoon    = filterExpiringSoon,
            ) to sortOption
        },
        snapshotFlow { searchQuery }.debounce { if (it.isEmpty()) 0L else 300L },
    ) { (filters, sort), search -> filters.toListQuery(search, sort) }
        .distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedProducts: Flow<PagingData<Product>> = listQuery
        .flatMapLatest { repository.pageProducts(it) }
        .cachedIn(viewModelScope)

    // -- The camion, for Stock Camion and the tournée --

    /** Stock Camion's search — a name, or a barcode typed or scanned. */
    var camionSearch by mutableStateOf("")

    /** Stock Camion's sort, as Produits sorts — by name first. "Stock" sorts what the camion carries. */
    var camionSort by mutableStateOf(SortOption.NAME_ASC)

    /**
     * Stock Camion's filters: step 02's, read against the selling price the list shows. The stock
     * level is left out — its bands read dépôt stock (see PurchaseProductFilterSheet).
     */
    var camionFilters by mutableStateOf(com.distrigo.app.ui.purchases.ProductListFilters())

    /** Stock Camion's list or grid, as Produits offers: « Vue par défaut des produits » until its switch is tapped. */
    var camionGridView by mutableStateOf(productViews.view.value.isGrid)

    /** What the camion carries, paged, with its search, filters and sort applied in the database. */
    val camionProducts: PagedProductList by lazy {
        PagedProductList(
            scope      = viewModelScope,
            repository = repository,
            query      = combine(snapshotFlow { camionFilters to camionSort }, debouncedSearch { camionSearch }) { (filters, sort), search ->
                filters.toStep2Query(search, priceColumn = PriceColumn.SELLING, inCamionOnly = true).copy(sort = sort.toCamionSort())
            },
        )
    }

    /** The camion's stock summed over the catalogue, live — null until it is first read. */
    val camionStockTotal: StateFlow<Double?> = repository.observeCamionStockTotal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** One live product, once. */
    suspend fun liveProduct(id: Int): Product? = repository.getLiveProduct(id)

    /** The live products among [ids], once. */
    suspend fun liveProducts(ids: Collection<Int>): List<Product> = repository.getLiveProductsByIds(ids)

    /** The first [limit] products [search] finds, newest first. */
    suspend fun searchProducts(search: String, limit: Int): List<Product> = repository.searchProducts(search, limit)

    /** One product, live, for the detail, form and history screens: loading, found, or gone. */
    fun observeProduct(id: Int): Flow<ProductLookup> =
        repository.observeProduct(id).map { product -> product?.let { ProductLookup.Found(it) } ?: ProductLookup.Gone }

    /** A barcode made from the next product id, 13 digits — what the form's "Générer" button fills in. */
    fun generateBarcode(onResult: (String) -> Unit) {
        viewModelScope.launch { onResult((repository.maxLiveProductId() + 1).toString().padStart(13, '0')) }
    }

    /** How many products the search and sheet match — null until the first count lands. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val productCount: StateFlow<Int?> = listQuery
        .flatMapLatest { repository.observeProductCount(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var searchQuery           by mutableStateOf("")
    var sortOption            by mutableStateOf(SortOption.NAME_ASC)
    /** Produits' list or grid: « Vue par défaut des produits » until its switch is tapped. */
    var isGridView            by mutableStateOf(productViews.view.value.isGrid)
    var filterCategoryId      by mutableStateOf<Int?>(null)
    var filterSousCategorieId by mutableStateOf<Int?>(null)
    var filterMarqueId        by mutableStateOf<Int?>(null)
    var filterSupplierId      by mutableStateOf<Int?>(null)
    var filterUnitType        by mutableStateOf<String?>(null)
    var filterStockLevel      by mutableStateOf<String?>(null)
    var filterPriceMin        by mutableStateOf("")
    var filterPriceMax        by mutableStateOf("")
    var filterExpiringSoon    by mutableStateOf(false)

    init {
        // A new default in Paramètres applies at once, over a switch tapped before it (docs/product_grid_plan.md, G-D4).
        // drop(1): the value both views were just set from.
        viewModelScope.launch {
            productViews.view.drop(1).collect {
                isGridView = it.isGrid
                camionGridView = it.isGrid
            }
        }
    }

    fun clearAllFilters() {
        filterCategoryId      = null
        filterSousCategorieId = null
        filterMarqueId        = null
        filterSupplierId      = null
        filterUnitType        = null
        filterStockLevel      = null
        filterPriceMin        = ""
        filterPriceMax        = ""
        filterExpiringSoon    = false
    }
}

/** A screen's product: still being read, read, or no longer in the catalogue. */
sealed interface ProductLookup {
    data object Loading : ProductLookup
    data class Found(val product: Product) : ProductLookup
    data object Gone : ProductLookup
}
