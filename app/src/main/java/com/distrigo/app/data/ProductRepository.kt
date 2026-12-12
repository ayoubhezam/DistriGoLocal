package com.distrigo.app.data.repository

import com.distrigo.app.data.model.Quantity
import com.distrigo.app.data.time.BusinessDates
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.distrigo.app.data.model.numberLabel
import com.distrigo.app.data.local.database.AppDatabase
import com.distrigo.app.core.text.AppStrings
import com.distrigo.app.core.text.refuse
import com.distrigo.app.data.local.database.LicenseWriteGate
import com.distrigo.app.data.local.dao.*
import com.distrigo.app.data.model.*
import com.distrigo.app.data.local.entity.*
import com.distrigo.app.data.local.entity.mouvement.StockMovementEntity
import com.distrigo.app.data.local.dao.mouvement.PartyRow
import com.distrigo.app.data.local.entity.ProductImageEntity
import com.distrigo.app.data.local.entity.MAX_IMAGES_PER_PRODUCT
import com.distrigo.app.data.model.ProductImage
import com.distrigo.app.data.local.entity.SecteurEntity
import com.distrigo.app.data.local.entity.TourneeSecteurEntity
import com.distrigo.app.data.model.Secteur
import com.distrigo.app.data.model.TourneeSecteur
import androidx.paging.Pager
import androidx.paging.PagingData
import com.distrigo.app.core.paging.PagingDefaults
import com.distrigo.app.data.local.paging.ProductListQuery
import com.distrigo.app.data.local.paging.ProductListSql
import com.distrigo.app.data.local.paging.ProductSort
import com.distrigo.app.data.local.paging.ProductPagingSource
import com.distrigo.app.data.local.dao.mouvement.MovementTotals
import com.distrigo.app.data.local.paging.MovementListQuery
import com.distrigo.app.data.local.paging.MovementListSql
import com.distrigo.app.data.local.paging.MovementPagingSource
import com.distrigo.app.data.local.paging.PurchaseOrderListQuery
import com.distrigo.app.data.local.paging.VenteListQuery
import com.distrigo.app.data.local.paging.VenteListSql
import com.distrigo.app.data.local.paging.VentePagingSource
import com.distrigo.app.data.local.paging.PurchaseOrderListSql
import com.distrigo.app.data.local.paging.PurchaseOrderPagingSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.distrigo.app.data.model.UnsettledBalanceException
import com.distrigo.app.data.model.CostMethod
import com.distrigo.app.core.format.percentText
import com.distrigo.app.data.pilot.Authorship
import com.distrigo.app.data.pilot.OpenTourneeScope
import com.distrigo.app.data.pilot.PilotRole
import com.distrigo.app.data.pilot.TimeReading
import com.distrigo.app.data.pilot.BonPlace
import com.distrigo.app.data.pilot.TrustStampKind
import com.distrigo.app.data.pilot.TrustStamper
import com.distrigo.app.data.pilot.PilotIdentity
import com.distrigo.app.data.pilot.DocumentLock
import com.distrigo.app.data.pilot.LockReason
import com.distrigo.app.data.pilot.LockedDocument
import com.distrigo.app.R
import com.distrigo.app.core.text.UiText
class ProductRepository(
    private val productDao: ProductDao,
    private val categoryDao: CategoryDao,
    private val supplierDao: SupplierDao,
    private val db: AppDatabase,
    private val clientDao: ClientDao = db.clientDao(),
    private val sousCategorieDao: SousCategorieDao = db.sousCategorieDao(),
    private val marqueDao: MarqueDao = db.marqueDao(),
    /** Who records on this phone, read at each write (Business pilot, docs/p1_plan.md P1.2). Solo: [PilotIdentity.NONE]. */
    private val pilot: () -> PilotIdentity = { PilotIdentity.NONE },
    /** Reads the time for a rep's stamps (docs/p1_plan.md P1.4). Solo, and tests that don't stamp: none. */
    private val stamper: () -> TrustStamper? = { null },
) {
    /**
     * On a rep's phone, the time for a write's stamp, read **before** its transaction (see [TrustStamper]); else
     * null, and the write stamps nothing.
     */
    private fun stampTime(): TimeReading? = if (pilot().role == PilotRole.REP) stamper()?.read() else null

    /** Inside the event's transaction: a stamp with [time], when there is one; a bon's with its [place] (P1.5). */
    private suspend fun stamp(time: TimeReading?, kind: String, subjectUuid: String, place: BonPlace? = null) {
        if (time != null) db.trustStampDao().insert(time.stamp(kind, subjectUuid, place))
    }

    /** Strict stock ("Autoriser le stock négatif" off): see DepotStockGuard. */
    private val depotGuard = DepotStockGuard(db)

    /** A document recorded by [createdBy] that this phone may not change is refused (docs/p1_plan.md P1.6). */
    private fun requireUnlocked(createdBy: String?, kind: LockedDocument? = null) {
        DocumentLock.reason(pilot(), createdBy)?.let { refuse(it.noteFor(kind)) }
    }

    /**
     * A tournée is changed only by its author (rule 1): its fields, its clients, its visits, its status, and the
     * sales made in it. The manager's forced close, with a reason, comes in P6.
     */
    private suspend fun requireTourneeUnlocked(id: Int) {
        db.tourneeDao().getTourneeById(id)?.let { requireUnlocked(it.created_by, LockedDocument.TOURNEE) }
    }

    /**
     * Why the screens hide « Modifier » and « Supprimer » for this document; null when this phone may change it, or
     * when it is gone. With no role, nothing is read.
     */
    suspend fun documentLock(kind: LockedDocument, id: Int): LockReason? {
        val identity = pilot()
        if (identity.role == PilotRole.NONE) return null
        val author = when (kind) {
            LockedDocument.VENTE -> db.venteDao().getVenteById(id)?.let { Author(it.created_by) }
            LockedDocument.ENCAISSEMENT -> db.clientPaymentDao().getPaymentById(id)?.let { Author(it.created_by) }
            LockedDocument.TOURNEE -> db.tourneeDao().getTourneeById(id)?.let { Author(it.created_by) }
            LockedDocument.RETOUR -> db.retourClientDao().getRetourById(id)?.let { Author(it.created_by) }
        } ?: return null
        return DocumentLock.reason(identity, author.createdBy)
    }

    /** A document's author, null when it has none (recorded before the pilot). */
    private class Author(val createdBy: String?)


    private fun ProductEntity.toProduct(codes: List<String>? = null): Product {
        return Product(
            id = this.id,
            name = this.name,
            barcode = this.barcode,
            barcodes = codes ?: listOfNotNull(this.barcode),
            selling_price = this.selling_price,
            purchase_price = this.purchase_price,
            stock = this.stock,
            min_stock = this.min_stock,
            unit_type = this.unit_type,
            packages = this.packages,
            pack_size = this.pack_size,
            has_expiry = this.has_expiry,
            expiry_date = this.expiry_date,
            image_uri = this.image_uri,
            category_name = this.category_name,
            category_id = this.category_id,
            supplier_name = this.supplier_name,
            supplier_id = this.supplier_id,
            camion_stock = this.camion_stock,
            sous_categorie_id = this.sous_categorie_id,
            sous_categorie_name = this.sous_categorie_name,
            marque_id = this.marque_id,
            marque_name = this.marque_name
        )
    }
    private fun CategoryEntity.toCategory(): Category {
        return Category(id = this.id, name = this.name, sort_order = this.sort_order)
    }

    private fun SousCategorieEntity.toSousCategorie(): SousCategorie {
        return SousCategorie(id = this.id, category_id = this.category_id, name = this.name, sort_order = this.sort_order)
    }

    private fun MarqueEntity.toMarque(): Marque {
        return Marque(id = this.id, name = this.name, sort_order = this.sort_order)
    }

    private fun SupplierEntity.toSupplier(): Supplier {
        return Supplier(
            id = this.id,
            name = this.name,
            phone = this.phone,
            address = this.address,
            note = this.note,
            balance = this.balance,
            initial_balance = this.initial_balance,
            latitude = this.latitude,
            longitude = this.longitude,
            wilaya_name = this.wilaya_name,
            commune_name = this.commune_name,
            image_uri = this.image_uri
        )
    }
    private fun ClientEntity.toClient(): Client {
        return Client(
            id = this.id, name = this.name, phone = this.phone,
            wilaya_id = null, commune_id = null,
            wilaya_name = this.wilaya_name, commune_name = this.commune_name,
            secteur_id = this.secteur_id, secteur_name = this.secteur_name,
            address = this.address, note = this.note, balance = this.balance,
            customer_type = this.customer_type, image_uri = this.image_uri,
            latitude = this.latitude, longitude = this.longitude,
            quartier_id = this.quartier_id, quartier_name = this.quartier_name
        )
    }

    /**
     * Records a change of stock that has no document behind it — a product created with stock, or a
     * stock typed over — as an `ajustement` at the dépôt. The movement is what changes the stock: the
     * ledger triggers recompute the product from it (see StockLedger.kt).
     */
    private suspend fun recordStockAdjustment(product: ProductEntity, rawDelta: Double, label: String) {
        val delta = Quantity.normalize(rawDelta)
        if (Quantity.isZero(delta)) return
        db.stockMovementDao().insert(
            StockMovementEntity(
                product_id   = product.id,
                product_name = product.name,
                type         = "ajustement",
                direction    = if (delta > 0) "entree" else "sortie",
                quantity     = kotlin.math.abs(delta),
                emplacement  = "depot",
                source_label = label,
                source_type  = "product",
                source_id    = product.id,
                unit_price   = product.purchase_price,
                total_value  = kotlin.math.abs(delta) * product.purchase_price,
                user_name    = null,
                note         = null,
                created_at   = java.time.Instant.now().toString()
            )
        )
    }

    private fun ChargementItemEntity.toChargementItem() = ChargementItem(
        id           = this.id,
        product_id   = this.product_id,
        quantity     = this.quantity,
        direction    = this.direction,
        product_name = this.product_name,
        unit_type    = this.unit_type
    )
    private fun VenteItemEntity.toItem() = VenteItem(
        id = this.id, product_id = this.product_id, product_name = this.product_name,
        unit_type = this.unit_type, quantity = this.quantity,
        unit_price = this.unit_price, total_price = this.total_price
    )

    private suspend fun VenteEntity.toVente(items: List<VenteItem>? = null): Vente =
        toVenteWith(
            clientName = clientDao.getClientById(this.client_id)?.name ?: "",
            itemsCount = items?.size,
            items      = items
        )

    /**
     * The one place a VenteEntity becomes a Vente. [toVente] looks the client up itself; the tournée
     * detail path already has the live name and the item count from its query and passes them in,
     * so the two paths cannot drift apart field by field.
     */
    private fun VenteEntity.toVenteWith(clientName: String, itemsCount: Int?, items: List<VenteItem>?) = Vente(
        id = this.id, client_id = this.client_id, client_name = clientName,
        tournee_id = this.tournee_id, source = this.source, total = this.total,
        montant_paye = this.montant_paye, status = this.status, note = this.note,
        created_at = this.created_at, items_count = itemsCount, items = items,
        client_image_uri = this.client_image_uri,  // ← جديد
        user_name = this.user_name,
        numero = this.numero,
        reste = this.reste,
        remise = this.remise,
        remise_pct = this.remise_pct
    )
    /**
     * The one place a tournée row becomes a Tournee. The callers supply the counters, and the sales
     * only for the detail screen, because they arrive in different shapes: the list's from one
     * aggregate query, the detail's from that tournée's own sales rows.
     */
    private fun TourneeEntity.toTournee(
        secteurs     : List<TourneeSecteurEntity>,
        clientsCount : Int,
        clientsTotal : Int,
        ventesCount  : Int,
        totalVentes  : Double,
        resteTotal   : Double,
        ventes       : List<Vente>?
    ) = Tournee(
        id = this.id, session_id = 0, status = this.status,
        date_debut = this.date_debut, date_fin = this.date_fin, note = this.note,
        nom = this.nom, wilaya_id = null, commune_id = null,
        wilaya_name = this.wilaya_name, commune_name = this.commune_name,
        secteurs = secteurs.map { TourneeSecteur(secteurId = it.secteur_id, nom = it.secteur_name) },
        clients_count = clientsCount, clients_total = clientsTotal, ventes_count = ventesCount,
        total_ventes = totalVentes, reste_total = resteTotal, ventes = ventes
    )

    /** A list-shaped Tournee: its four counters and no sales. See TourneeDao.getAllTourneeSummaries. */
    private fun TourneeSummaryRow.toTournee(secteurs: List<TourneeSecteurEntity>) = tournee.toTournee(
        secteurs, clients_count, clients_total, ventes_count, total_ventes, reste_total, ventes = null
    )

    private fun PurchaseOrderItemEntity.toItem() = PurchaseOrderItem(
        id = this.id, quantity = this.quantity, unit_cost = this.unit_cost,
        total_cost = this.total_cost, product_id = this.product_id,
        product_name = this.product_name, unit_type = this.unit_type,
        nb_colis = this.nb_colis, unite_par_colis = this.unite_par_colis,
        has_expiry = this.has_expiry, expiry_date = this.expiry_date
    )

    private fun PurchaseOrderEntity.toOrder(items: List<PurchaseOrderItem>, supplierName: String) = PurchaseOrder(
        id = this.id, date = this.date, total = this.total, status = this.status,
        note = this.note, supplier_id = this.supplier_id, supplier_name = supplierName,
        items_count = items.size, created_at = this.created_at, items = items,
        montant_paye = this.montant_paye,
        supplier_image_uri = this.supplier_image_uri,
        numero = this.numero,
        reste = this.reste,
        remise = this.remise,
        remise_pct = this.remise_pct
    )

    private fun PriceHistoryEntity.toPriceHistory() = PriceHistory(
        unit_cost = this.unit_cost, date = this.date,
        created_at = this.created_at, supplier_name = this.supplier_name,
        purchase_order_id = this.purchase_order_id
    )

    private fun ChargementEntity.toChargement(items: List<ChargementItem>) = Chargement(
        id         = this.id,
        note       = this.note,
        created_at = this.created_at,
        session_id = this.session_id,
        items      = items
    )

    private fun ChargementSessionEntity.toChargementSession(chargements: List<Chargement>) = ChargementSession(
        id           = this.id,
        session_date = this.session_date,
        note         = this.note,
        created_at   = this.created_at,
        chargements  = chargements
    )

    /**
     * How a document is shown when all a screen holds is its id — a form title, a draft card, a stock
     * movement's source: "#26" for a document from before numbering, "V-6DED-000027" for a new one.
     * [sourceType] is the name stock movements use (`vente`, `purchase_order`, `retour_client`,
     * `retour_fournisseur`); anything else has no printed number and keeps "#id".
     */
    /**
     * The record a stock movement came from, as a kind and an id: the sale, the bon, the perte, the
     * inventory session (an inventory movement names its line), or — a return having no page of its
     * own — the client or supplier whose returns list it. Null when there is none to open: an initial
     * stock, or a record since deleted.
     */
    suspend fun movementDocument(sourceType: String, sourceId: Int): Pair<String, Int>? = when (sourceType) {
        "vente"              -> db.venteDao().getVenteById(sourceId)?.let { "vente" to it.id }
        "purchase_order"     -> db.purchaseDao().getOrderById(sourceId)?.let { "bon" to it.id }
        "perte"              -> db.perteDao().getPerteById(sourceId)?.let { "perte" to it.id }
        "inventory_item"     -> db.inventoryDao().getItemById(sourceId)?.let { "inventaire" to it.session_id }
        "retour_client"      -> db.retourClientDao().getRetourById(sourceId)?.let { "retours_client" to it.client_id }
        "retour_fournisseur" -> db.retourFournisseurDao().getRetourById(sourceId)?.let { "retours_fournisseur" to it.supplier_id }
        else                 -> null
    }

    suspend fun documentLabel(sourceType: String, id: Int): String {
        val numero = when (sourceType) {
            "vente"              -> db.venteDao().getNumero(id)
            "purchase_order"     -> db.purchaseDao().getNumero(id)
            "retour_client"      -> db.retourClientDao().getNumero(id)
            "retour_fournisseur" -> db.retourFournisseurDao().getNumero(id)
            else                 -> null
        }
        return numberLabel(numero, id)
    }

    /**
     * A product list, paged — see [ProductPagingSource]. What the Produits screen and the product
     * pickers read instead of [observeProducts], which re-materialised the whole catalogue on every
     * write to `products` — and every sale is one.
     */
    fun pageProducts(query: ProductListQuery): Flow<PagingData<Product>> =
        Pager(PagingDefaults.config) { ProductPagingSource(db, query) { entity, codes -> entity.toProduct(codes) } }.flow

    /**
     * One product with its codes, live, or null once it is gone: the Produits detail, form and
     * history screens, which used to find it in the whole catalogue.
     */
    fun observeProduct(id: Int): Flow<Product?> =
        combine(productDao.observeLiveProduct(id), db.productBarcodeDao().observeForProduct(id)) { entity, rows ->
            entity?.toProduct(rows.map { it.code }.takeIf { it.isNotEmpty() })
        }

    /**
     * The live products among [ids], live — what a form's cart re-reads to keep each line's stock and
     * prices current, instead of scanning the whole catalogue on every write to it.
     */
    fun observeProductsByIds(ids: Collection<Int>): Flow<List<Product>> =
        productDao.observeLiveProductsByIds(ids.toList()).map { rows -> rows.map { it.toProduct() } }

    /**
     * The live products among [ids], once, with their codes — what a form reads to rebuild a draft's
     * or an edit's lines, instead of the whole catalogue it used to read for them.
     */
    suspend fun getLiveProductsByIds(ids: Collection<Int>): List<Product> =
        // In chunks: a client's returnable products can run to thousands, and SQLite on older
        // Android takes at most 999 values in one statement.
        ids.distinct().chunked(IN_LIST_CHUNK).flatMap { chunk ->
            val entities = productDao.getLiveProductsByIds(chunk)
            val codes = db.productBarcodeDao().getForProducts(entities.map { it.id }).groupBy({ it.product_id }, { it.code })
            entities.map { it.toProduct(codes[it.id]) }
        }

    /** The live product a scanned [code] belongs to, or null - see ProductDao.findLiveByBarcode. */
    suspend fun findLiveProductByBarcode(code: String): Product? =
        code.trim().takeIf { it.isNotEmpty() }?.let { productDao.findLiveByBarcode(it)?.toProduct() }

    /** The camion's stock summed over the catalogue, live. */
    fun observeCamionStockTotal(): Flow<Double> = productDao.observeCamionStockTotal()

    /**
     * The first [limit] products [search] finds, newest first, without their codes: a short list of
     * suggestions under a search box.
     */
    suspend fun searchProducts(search: String, limit: Int): List<Product> =
        productDao.pageProducts(ProductListSql.page(ProductListQuery(search = search, sort = ProductSort.NEWEST), null, limit))
            .map { it.product.toProduct() }

    /** One live product, once: a product just created from a picker, to put in the cart. */
    suspend fun getLiveProduct(id: Int): Product? = productDao.getProductById(id)?.toProduct()

    /** The highest id of a live product, or 0. */
    suspend fun maxLiveProductId(): Int = productDao.maxLiveId() ?: 0

    /** Live products the dépôt holds less than none of: what strict stock would stop selling. */
    suspend fun countNegativeDepotProducts(): Int = productDao.countNegativeDepot()

    /** How many products [query] matches, live. */
    fun observeProductCount(query: ProductListQuery): Flow<Int> =
        productDao.observeProductCount(ProductListSql.count(query))

    /**
     * The live product, other than [excludeId], that already has [name] (ignoring case and spaces) or one of
     * [barcodes]; null when none is taken. The forms ask before saving, and the writes refuse regardless, so the
     * rule holds whatever list a screen happens to hold.
     */
    suspend fun duplicateOf(name: String, barcodes: List<String>, excludeId: Int): ProductDuplicate? {
        if (name.isNotBlank() && productDao.findLiveByName(name, excludeId) != null) return ProductDuplicate.NAME
        if (takenBarcode(barcodes, excludeId) != null) return ProductDuplicate.BARCODE
        return null
    }

    /** The first of [codes] a live product other than [excludeId] already has, or null. */
    suspend fun takenBarcode(codes: List<String>, excludeId: Int): String? =
        cleanCodes(codes).firstOrNull { db.productBarcodeDao().findLiveOwner(it, excludeId) != null }

    private suspend fun requireNoDuplicate(name: String, barcodes: List<String>, excludeId: Int) {
        if (barcodes.size > MAX_BARCODES_PER_PRODUCT) refuse(R.string.error_too_many_barcodes, MAX_BARCODES_PER_PRODUCT)
        if (name.isNotBlank() && productDao.findLiveByName(name, excludeId) != null) {
            refuse(ProductDuplicate.NAME.text)
        }
        takenBarcode(barcodes, excludeId)?.let { refuse(R.string.error_barcode_taken, it) }
    }

    // -- Barcodes ----------------------------------------------------------------
    //
    // `product_barcodes` holds every code; `products.barcode` holds the primary one. As with the gallery,
    // every write runs in the product's transaction and leaves positions dense from 0, and
    // `products.barcode` equal to the code at position 0 (null when there is none).
    //
    // A write's map says what the codes become:
    //   - "barcodes" (a list, primary first) replaces them all — what the form sends;
    //   - "barcode" alone (a code) makes that code the primary and keeps the others — older callers;
    //   - neither leaves them as they are.

    /** Trimmed, blanks and repeats dropped, first occurrence kept. */
    private fun cleanCodes(codes: List<String>): List<String> =
        codes.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** The codes [product] asks for, given the product's [current] codes; null when it leaves them alone. */
    private fun requestedCodes(product: Map<String, Any?>, current: List<String>): List<String>? = when {
        product.containsKey("barcodes") ->
            cleanCodes((product["barcodes"] as? List<*>).orEmpty().filterIsInstance<String>())
        (product["barcode"] as? String)?.isNotBlank() == true ->
            cleanCodes(listOf(product["barcode"] as String) + current)
        else -> null
    }

    /** Makes the product's codes exactly [codes], in that order, keeping the rows of codes it already had. */
    private suspend fun writeBarcodes(productId: Int, codes: List<String>) {
        val dao = db.productBarcodeDao()
        val existing = dao.getForProduct(productId)
        val byCode = existing.associateBy { it.code }
        existing.filter { it.code !in codes }.forEach { dao.deleteById(it.id) }
        codes.forEachIndexed { index, code ->
            val row = byCode[code]
            when {
                row == null -> dao.insert(ProductBarcodeEntity(product_id = productId, code = code, position = index))
                row.position != index -> dao.setPosition(row.id, index)
            }
        }
        val product = productDao.getProductById(productId) ?: return
        val primary = codes.firstOrNull()
        if (product.barcode != primary) productDao.updateProduct(product.copy(barcode = primary))
    }

    suspend fun addProduct(product: Map<String, Any?>): Map<String, Any> {
        val catId = (product["category_id"] as? Number)?.toInt()

        // جلب اسم الصنف فوراً من جدول الفئات
        val catName = catId?.let { categoryDao.getCategoryById(it)?.name }

        val sousCatId = (product["sous_categorie_id"] as? Number)?.toInt()
        val sousCatName = sousCatId?.let { sousCategorieDao.getSousCategorieById(it)?.name }

        val marqueId = (product["marque_id"] as? Number)?.toInt()
        val marqueName = marqueId?.let { marqueDao.getMarqueById(it)?.name }

        val codes = requestedCodes(product, current = emptyList()).orEmpty()

        val entity = ProductEntity(
            name = product["name"] as? String ?: "",
            barcode = codes.firstOrNull(),
            selling_price = (product["selling_price"] as? Number)?.toDouble() ?: 0.0,
            purchase_price = (product["purchase_price"] as? Number)?.toDouble() ?: 0.0,
            stock = Quantity.normalize((product["stock"] as? Number)?.toDouble() ?: 0.0),
            min_stock = (product["min_stock"] as? Number)?.toDouble()?.let(Quantity::normalize) ?: 10.0,
            unit_type = product["unit_type"] as? String ?: "pièce",
            packages = (product["packages"] as? Number)?.toInt() ?: 0,
            pack_size = (product["pack_size"] as? Number)?.toInt() ?: 0,
            has_expiry = (product["has_expiry"] as? Number)?.toInt() ?: 0,
            expiry_date = product["expiry_date"] as? String,
            image_uri = product["image_uri"] as? String,
            category_id = catId,
            category_name = catName, // سيتم تخزين الاسم الفعلي هنا
            supplier_id = null,
            supplier_name = null,
            sous_categorie_id = sousCatId,
            sous_categorie_name = sousCatName,
            marque_id = marqueId,
            marque_name = marqueName
        )

        // Inserted at zero whatever the map says: stock only ever comes from movements, so a product
        // created with some gets it as a "Stock initial" adjustment, in the same transaction.
        val newId = db.withTransaction {
            requireNoDuplicate(entity.name, codes, excludeId = -1)
            val id = productDao.insertProduct(entity.copy(stock = 0.0, camion_stock = 0.0))
            writeBarcodes(id.toInt(), codes)
            recordStockAdjustment(entity.copy(id = id.toInt()), entity.stock, "Stock initial")
            id
        }
        // A product created with a photo starts its gallery with that photo as the cover, so the
        // form's single-image field and the gallery never disagree about what the product looks
        // like. See adoptCoverImage.
        entity.image_uri?.let { adoptCoverImage(newId.toInt(), it) }
        return mapOf("id" to newId.toDouble(), "message" to "Product added successfully")
    }

    suspend fun updateProduct(id: Int, product: Map<String, Any?>): Map<String, Any> {
        val existing = productDao.getProductById(id) ?: return mapOf("error" to "Product not found")

        val newCatId = if (product.containsKey("category_id")) (product["category_id"] as? Number)?.toInt() else existing.category_id

        // 🔥 التعديل هنا: سنجلب اسم الصنف دائماً من قاعدة البيانات، حتى لو لم يتم تغييره، لتصحيح أي خطأ سابق
        val newCatName = newCatId?.let { categoryDao.getCategoryById(it)?.name }

        val newSousCatId = if (product.containsKey("sous_categorie_id")) (product["sous_categorie_id"] as? Number)?.toInt() else existing.sous_categorie_id
        val newSousCatName = newSousCatId?.let { sousCategorieDao.getSousCategorieById(it)?.name }

        val newMarqueId = if (product.containsKey("marque_id")) (product["marque_id"] as? Number)?.toInt() else existing.marque_id
        val newMarqueName = newMarqueId?.let { marqueDao.getMarqueById(it)?.name }

        val currentCodes = db.productBarcodeDao().getForProduct(id).map { it.code }
        val codes = requestedCodes(product, currentCodes)

        val updatedEntity = existing.copy(
            name = product["name"] as? String ?: existing.name,
            barcode = if (codes != null) codes.firstOrNull() else existing.barcode,
            selling_price = (product["selling_price"] as? Number)?.toDouble() ?: existing.selling_price,
            purchase_price = (product["purchase_price"] as? Number)?.toDouble() ?: existing.purchase_price,
            min_stock = if (product.containsKey("min_stock")) (product["min_stock"] as? Number)?.toDouble()?.let(Quantity::normalize) ?: existing.min_stock else existing.min_stock,
            unit_type = product["unit_type"] as? String ?: existing.unit_type,
            packages = if (product.containsKey("packages")) (product["packages"] as? Number)?.toInt() ?: existing.packages else existing.packages,
            pack_size = if (product.containsKey("pack_size")) (product["pack_size"] as? Number)?.toInt() ?: existing.pack_size else existing.pack_size,
            has_expiry = if (product.containsKey("has_expiry")) (product["has_expiry"] as? Number)?.toInt() ?: existing.has_expiry else existing.has_expiry,
            expiry_date = if (product.containsKey("expiry_date")) product["expiry_date"] as? String else existing.expiry_date,
            image_uri = if (product.containsKey("image_uri")) product["image_uri"] as? String else existing.image_uri,
            category_id = newCatId,
            category_name = newCatName, // وضع الاسم الجديد المصحح
            sous_categorie_id = newSousCatId,
            sous_categorie_name = newSousCatName,
            marque_id = newMarqueId,
            marque_name = newMarqueName
        )

        // A stock typed over is not written to the column: the difference becomes an adjustment
        // movement, and the ledger triggers bring `stock` to it. The edit form does not send one
        // today; this keeps the ledger whole for any caller that does.
        val typedStock = if (product.containsKey("stock")) (product["stock"] as? Number)?.toDouble()?.let(Quantity::normalize) else null
        depotGuard.guard(if (typedStock != null) listOf(id) else emptyList()) {
            requireNoDuplicate(updatedEntity.name, codes ?: currentCodes, excludeId = id)
            productDao.updateProduct(updatedEntity)
            codes?.let { writeBarcodes(id, it) }
            if (typedStock != null) {
                val current = productDao.getProductById(id)?.stock ?: existing.stock
                recordStockAdjustment(updatedEntity, typedStock - current, "Ajustement manuel")
            }
        }
        // The edit form still carries a single image field. Picking a photo there means "this is
        // the cover", so it is adopted into the gallery rather than left to contradict it.
        if (product.containsKey("image_uri")) {
            (product["image_uri"] as? String)?.let { adoptCoverImage(id, it) }
        }
        return mapOf("message" to "Product updated successfully")
    }

    suspend fun linkProductToSupplier(supplierId: Int, productId: Int, purchasePrice: Double): Map<String, Any> {
        // جلب المنتج والمورد من القاعدة المحلية
        val product = productDao.getProductById(productId) ?: return mapOf("error" to "Product not found")
        val supplier = supplierDao.getSupplierById(supplierId)

        // تحديث المنتج بمعلومات المورد الجديد
        val updatedProduct = product.copy(
            supplier_id = supplierId,
            supplier_name = supplier?.name,
            purchase_price = purchasePrice
        )

        productDao.updateProduct(updatedProduct)
        return mapOf("message" to "Product linked to supplier successfully")
    }

    suspend fun unlinkProductFromAllSuppliers(productId: Int): Map<String, Any> {
        val product = productDao.getProductById(productId) ?: return mapOf("error" to "Product not found")

        // إزالة ارتباط المورد من المنتج
        val updatedProduct = product.copy(
            supplier_id = null,
            supplier_name = null
        )

        productDao.updateProduct(updatedProduct)
        return mapOf("message" to "Product unlinked successfully")
    }

    suspend fun deleteProduct(id: Int): Map<String, Any> {
        productDao.softDeleteProductById(id)
        return mapOf("message" to "Product deleted successfully")
    }

    // -- Product images (gallery) -------------------------------------------------
    //
    // `product_images` holds the gallery; `products.image_uri` holds the cover. Every mutation below
    // runs in one transaction and leaves two invariants true:
    //
    //   1. positions are dense and zero-based within the product, and
    //   2. `products.image_uri` equals the reference at position 0, or null when there are none.
    //
    // The second is what lets every single-image surface in the app -- the product rows, the cart
    // lines, the pickers, and the denormalised snapshots on ventes, purchase_orders, inventory_items
    // and pertes -- carry on reading one column and know nothing about galleries.

    private fun ProductImageEntity.toProductImage() = ProductImage(
        id = this.id, productId = this.product_id, ref = this.image_ref, position = this.position
    )

    /** The product's photos, cover first. Re-emits on every write to the gallery. */
    fun observeProductImages(productId: Int): Flow<List<ProductImage>> =
        db.productImageDao().observeForProduct(productId)
            .map { rows -> rows.map { it.toProductImage() } }

    suspend fun getProductImages(productId: Int): List<ProductImage> =
        db.productImageDao().getForProduct(productId).map { it.toProductImage() }

    /**
     * Adds photos to a product's gallery, in the order given, in one transaction: several picked at once from the
     * gallery land together or not at all.
     *
     * Stops at [MAX_IMAGES_PER_PRODUCT]. A photo the product already has is not added twice -- with content addressing
     * two identical photos are the same reference, and a gallery showing one picture twice is never what was meant.
     * The returned plan says how many were left out, and why, for the screen to tell the user.
     */
    suspend fun addProductImages(productId: Int, refs: List<String>): ImageAddPlan {
        var plan = ImageAddPlan(emptyList(), 0, 0)
        db.withTransaction {
            val dao = db.productImageDao()
            val existing = dao.getForProduct(productId)
            plan = planImageAdds(existing.map { it.image_ref }, refs.filter { it.isNotBlank() }, MAX_IMAGES_PER_PRODUCT)
            if (plan.toAdd.isEmpty()) return@withTransaction
            val now = java.time.Instant.now().toString()
            plan.toAdd.forEachIndexed { i, ref ->
                dao.insert(
                    ProductImageEntity(
                        product_id = productId,
                        image_ref  = ref,
                        position   = existing.size + i,
                        created_at = now
                    )
                )
            }
            syncCover(productId)
        }
        return plan
    }

    /**
     * Removes one photo and closes the gap its position left.
     *
     * Deleting the cover promotes whatever was next; deleting the last photo leaves the product
     * with none and nulls `products.image_uri`, which every caller already draws as a placeholder.
     *
     * The file itself is deliberately not deleted. It is content-addressed, so another product --
     * or a sale, or a loss, recording what this product looked like at the time -- may still point
     * at it.
     */
    suspend fun deleteProductImage(imageId: Int): Map<String, Any> {
        db.withTransaction {
            val dao = db.productImageDao()
            val image = dao.getById(imageId) ?: return@withTransaction
            dao.deleteById(imageId)
            renumber(image.product_id)
            syncCover(image.product_id)
        }
        return mapOf("message" to "Photo supprimée")
    }

    /** Moves one photo to position 0, keeping the order of the rest. */
    suspend fun setPrimaryProductImage(imageId: Int): Map<String, Any> {
        db.withTransaction {
            val dao = db.productImageDao()
            val image = dao.getById(imageId) ?: return@withTransaction
            val ordered = dao.getForProduct(image.product_id)
                .sortedBy { if (it.id == imageId) -1 else it.position }
            ordered.forEachIndexed { index, row -> dao.setPosition(row.id, index) }
            syncCover(image.product_id)
        }
        return mapOf("message" to "Photo principale mise à jour")
    }

    /**
     * Takes a reference arriving from the single-image edit form and makes it the cover.
     *
     * Already in the gallery -- promote it. Not there and there is room -- insert it at the front.
     * Not there and the gallery is full -- replace the current cover, because the form's field *is*
     * the cover, and silently ignoring the user's pick would be worse than dropping the photo it
     * replaces.
     */
    private suspend fun adoptCoverImage(productId: Int, ref: String) {
        if (ref.isBlank()) return
        db.withTransaction {
            val dao = db.productImageDao()
            val existing = dao.findByRef(productId, ref)
            if (existing != null) {
                val ordered = dao.getForProduct(productId)
                    .sortedBy { if (it.id == existing.id) -1 else it.position }
                ordered.forEachIndexed { index, row -> dao.setPosition(row.id, index) }
            } else {
                val all = dao.getForProduct(productId)
                if (all.size >= MAX_IMAGES_PER_PRODUCT) all.firstOrNull()?.let { dao.deleteById(it.id) }
                dao.insert(
                    ProductImageEntity(
                        product_id = productId,
                        image_ref  = ref,
                        position   = -1, // renumber() sorts it to the front
                        created_at = java.time.Instant.now().toString()
                    )
                )
                renumber(productId)
            }
            syncCover(productId)
        }
    }

    /** Rewrites positions to 0..n-1 in their current order. */
    private suspend fun renumber(productId: Int) {
        val dao = db.productImageDao()
        dao.getForProduct(productId).forEachIndexed { index, row ->
            if (row.position != index) dao.setPosition(row.id, index)
        }
    }

    /** Points `products.image_uri` at position 0, or null when the gallery is empty. */
    private suspend fun syncCover(productId: Int) {
        val cover = db.productImageDao().getCover(productId)?.image_ref
        val product = productDao.getProductById(productId) ?: return
        if (product.image_uri != cover) productDao.updateProduct(product.copy(image_uri = cover))
    }

    // 3. استبدل دوال الفئات الأربعة القديمة بهذه:
    suspend fun getCategories(): List<Category> {
        return categoryDao.getAllCategories().map { it.toCategory() }
    }

    suspend fun addCategory(category: Map<String, Any?>): Map<String, Any> {
        val entity = CategoryEntity(
            name = category["name"] as? String ?: "",
            sort_order = (category["sort_order"] as? Number)?.toInt() ?: 0
        )
        val newId = categoryDao.insertCategory(entity)
        return mapOf("id" to newId.toDouble(), "message" to "Category added successfully")
    }

    suspend fun updateCategory(id: Int, category: Map<String, Any?>): Map<String, Any> {
        val existing = categoryDao.getCategoryById(id) ?: return mapOf("error" to "Category not found")
        val updatedEntity = existing.copy(
            name = category["name"] as? String ?: existing.name,
            sort_order = if (category.containsKey("sort_order")) (category["sort_order"] as? Number)?.toInt() ?: existing.sort_order else existing.sort_order
        )
        categoryDao.updateCategory(updatedEntity)
        return mapOf("message" to "Category updated successfully")
    }

    suspend fun deleteCategory(id: Int): Map<String, Any> {
        categoryDao.softDeleteCategoryById(id)
        return mapOf("message" to "Category deleted successfully")
    }

    // ── Sous-catégories ──
    suspend fun getSousCategories(): List<SousCategorie> {
        return sousCategorieDao.getAllSousCategories().map { it.toSousCategorie() }
    }

    suspend fun getSousCategoriesForCategory(categoryId: Int): List<SousCategorie> {
        return sousCategorieDao.getSousCategoriesForCategory(categoryId).map { it.toSousCategorie() }
    }

    suspend fun addSousCategorie(sousCategorie: Map<String, Any?>): Map<String, Any> {
        val entity = SousCategorieEntity(
            category_id = (sousCategorie["category_id"] as Number).toInt(),
            name = sousCategorie["name"] as? String ?: "",
            sort_order = (sousCategorie["sort_order"] as? Number)?.toInt() ?: 0
        )
        val newId = sousCategorieDao.insertSousCategorie(entity)
        return mapOf("id" to newId.toDouble(), "message" to "SousCategorie added successfully")
    }

    suspend fun updateSousCategorie(id: Int, sousCategorie: Map<String, Any?>): Map<String, Any> {
        val existing = sousCategorieDao.getSousCategorieById(id) ?: return mapOf("error" to "SousCategorie not found")
        val updatedEntity = existing.copy(
            category_id = (sousCategorie["category_id"] as? Number)?.toInt() ?: existing.category_id,
            name = sousCategorie["name"] as? String ?: existing.name,
            sort_order = if (sousCategorie.containsKey("sort_order")) (sousCategorie["sort_order"] as? Number)?.toInt() ?: existing.sort_order else existing.sort_order
        )
        sousCategorieDao.updateSousCategorie(updatedEntity)
        return mapOf("message" to "SousCategorie updated successfully")
    }

    suspend fun deleteSousCategorie(id: Int): Map<String, Any> {
        sousCategorieDao.softDeleteSousCategorieById(id)
        return mapOf("message" to "SousCategorie deleted successfully")
    }

    // ── Marques ──
    suspend fun getMarques(): List<Marque> {
        return marqueDao.getAllMarques().map { it.toMarque() }
    }

    suspend fun addMarque(marque: Map<String, Any?>): Map<String, Any> {
        val entity = MarqueEntity(
            name = marque["name"] as? String ?: "",
            sort_order = (marque["sort_order"] as? Number)?.toInt() ?: 0
        )
        val newId = marqueDao.insertMarque(entity)
        return mapOf("id" to newId.toDouble(), "message" to "Marque added successfully")
    }

    suspend fun updateMarque(id: Int, marque: Map<String, Any?>): Map<String, Any> {
        val existing = marqueDao.getMarqueById(id) ?: return mapOf("error" to "Marque not found")
        val updatedEntity = existing.copy(
            name = marque["name"] as? String ?: existing.name,
            sort_order = if (marque.containsKey("sort_order")) (marque["sort_order"] as? Number)?.toInt() ?: existing.sort_order else existing.sort_order
        )
        marqueDao.updateMarque(updatedEntity)
        return mapOf("message" to "Marque updated successfully")
    }

    suspend fun deleteMarque(id: Int): Map<String, Any> {
        marqueDao.softDeleteMarqueById(id)
        return mapOf("message" to "Marque deleted successfully")
    }

    suspend fun getSuppliers(): List<Supplier> {
        return supplierDao.getAllSuppliers().map { it.toSupplier() }
    }

    // Source of truth réactive : émet automatiquement à chaque écriture sur la table suppliers
    // (création, modification, recalcul de solde après achat/paiement…), quel que soit l'écran.
    fun observeSuppliers(): Flow<List<Supplier>> =
        supplierDao.observeAllSuppliers().map { list -> list.map { it.toSupplier() } }

    // ── The supplier list and picker, searched and paged in SQL (PERF-01) ──

    fun pageSuppliers(query: com.distrigo.app.data.local.paging.SupplierListQuery): Flow<PagingData<Supplier>> =
        Pager(com.distrigo.app.data.local.paging.OffsetPagingSource.config) {
            com.distrigo.app.data.local.paging.OffsetPagingSource(
                db, arrayOf("suppliers"),
                count = { supplierDao.countSuppliers(com.distrigo.app.data.local.paging.SupplierListSql.count(query)) },
                rows  = { offset, limit -> supplierDao.pageSuppliers(com.distrigo.app.data.local.paging.SupplierListSql.page(query, offset, limit)).map { it.toSupplier() } },
            )
        }.flow

    fun observeSupplierCount(query: com.distrigo.app.data.local.paging.SupplierListQuery): Flow<Int> =
        supplierDao.observeSupplierCount(com.distrigo.app.data.local.paging.SupplierListSql.count(query))

    fun observeSupplierSummary(): Flow<com.distrigo.app.data.local.paging.PartySummary> =
        supplierDao.observeSummary(com.distrigo.app.data.local.paging.SupplierListSql.summary())

    /** The places the suppliers have, for the filter sheet: [column] is wilaya_name or commune_name. */
    suspend fun supplierPlaces(column: String, inWilaya: String? = null): List<String?> =
        supplierDao.supplierPlaces(com.distrigo.app.data.local.paging.SupplierListSql.places(column, inWilaya))

    fun observeSupplier(id: Int): Flow<Supplier?> = supplierDao.observeSupplier(id).map { it?.toSupplier() }

    suspend fun getSupplier(id: Int): Supplier? = supplierDao.getSupplierById(id)?.toSupplier()

    suspend fun addSupplier(supplier: Map<String, Any?>): Map<String, Any> {
        val entity = SupplierEntity(
            name = supplier["name"] as? String ?: "",
            phone = supplier["phone"] as? String,
            address = supplier["address"] as? String,
            note = supplier["note"] as? String,
            balance = (supplier["balance"] as? Number)?.toDouble() ?: 0.0,
            initial_balance = (supplier["initial_balance"] as? Number)?.toDouble() ?: 0.0,
            latitude = (supplier["latitude"] as? Number)?.toDouble(),
            longitude = (supplier["longitude"] as? Number)?.toDouble(),
            wilaya_name = supplier["wilaya_name"] as? String,
            commune_name = supplier["commune_name"] as? String,
            image_uri = supplier["image_uri"] as? String
        )
        val newId = supplierDao.insertSupplier(entity)
        return mapOf("id" to newId.toDouble(), "message" to "Supplier added successfully")
    }

    suspend fun updateSupplier(id: Int, supplier: Map<String, Any?>): Map<String, Any> {
        val existing = supplierDao.getSupplierById(id) ?: return mapOf("error" to "Supplier not found")
        val updatedEntity = existing.copy(
            name = supplier["name"] as? String ?: existing.name,
            phone = if (supplier.containsKey("phone")) supplier["phone"] as? String else existing.phone,
            address = if (supplier.containsKey("address")) supplier["address"] as? String else existing.address,
            note = if (supplier.containsKey("note")) supplier["note"] as? String else existing.note,
            initial_balance = if (supplier.containsKey("initial_balance")) (supplier["initial_balance"] as? Number)?.toDouble() ?: existing.initial_balance else existing.initial_balance,
            latitude = if (supplier.containsKey("latitude")) (supplier["latitude"] as? Number)?.toDouble() else existing.latitude,
            longitude = if (supplier.containsKey("longitude")) (supplier["longitude"] as? Number)?.toDouble() else existing.longitude,
            wilaya_name = if (supplier.containsKey("wilaya_name")) supplier["wilaya_name"] as? String else existing.wilaya_name,
            commune_name = if (supplier.containsKey("commune_name")) supplier["commune_name"] as? String else existing.commune_name,
            image_uri = if (supplier.containsKey("image_uri")) supplier["image_uri"] as? String else existing.image_uri
        )
        // One transaction, like every other write that touches a balance: the edit and the
        // recompute that follows it land together, or neither does.
        db.withTransaction {
            supplierDao.updateSupplier(updatedEntity)
            supplierDao.recomputeBalance(id)
        }
        return mapOf("message" to "Supplier updated successfully")
    }

    /** A supplier goes to the bin only once its account is settled: a hidden debt or advance is not one. */
    suspend fun deleteSupplier(id: Int): Map<String, Any> {
        db.withTransaction {
            val supplier = supplierDao.getSupplierById(id) ?: return@withTransaction
            requireSettled(supplier.balance)
            supplierDao.softDeleteSupplierById(id)
        }
        return mapOf("message" to "Supplier deleted successfully")
    }

    private fun requireSettled(balance: Double) {
        if (!Amount.settled(balance)) throw UnsettledBalanceException(balance)
    }


    // ✅ الكود الجديد الذي يقرأ من Room ويحول البيانات لـ SupplierProduct:
    suspend fun getSupplierProducts(id: Int): List<SupplierProduct> {
        return productDao.getProductsBySupplier(id).map { entity ->
            SupplierProduct(
                id = entity.id,
                name = entity.name,
                stock = entity.stock,
                unit_type = entity.unit_type,
                purchase_price = entity.purchase_price,
                is_default = 1 // نعتبره 1 لأننا ربطناه محلياً بهذا المورد
            )
        }
    }

// ── Purchases (محلي بالكامل) ──

    /**
     * The Achats list, paged — see [PurchaseOrderPagingSource]. It replaces a loader that read every bon
     * ever made and then ran two queries for each of them: at a few thousand bons, ten seconds to open.
     */
    fun pagePurchaseOrders(query: PurchaseOrderListQuery): Flow<PagingData<PurchaseOrder>> =
        Pager(PagingDefaults.config) { PurchaseOrderPagingSource(db, query) }.flow

    /** How many bons [query] matches, live. */
    fun observePurchaseOrderCount(query: PurchaseOrderListQuery): Flow<Int> =
        db.purchaseDao().observeOrderCount(PurchaseOrderListSql.count(query))

    /** The suppliers that have bons, by name: the Achats supplier filter's choices. */
    fun observePurchaseOrderSuppliers(): Flow<List<OrderSupplierChoice>> =
        db.purchaseDao().observeOrderSuppliers()

    /**
     * One bon with its lines, live, or null once it is gone — what the detail screen shows. It used to
     * take the bon from the loaded list; the list now holds only the page on screen.
     */
    fun observePurchaseOrder(id: Int): Flow<PurchaseOrder?> =
        db.purchaseDao().observeOrderById(id).map { order -> order?.withItems() }

    suspend fun getPurchaseOrder(id: Int): PurchaseOrder {
        val order = db.purchaseDao().getOrderById(id)
            ?: refuse(R.string.error_bon_not_found, id)
        return order.withItems()
    }

    private suspend fun PurchaseOrderEntity.withItems(): PurchaseOrder {
        val items = db.purchaseDao().getItemsForOrder(id).map { it.toItem() }
        val supplierName = supplier_name ?: supplierDao.getSupplierById(supplier_id)?.name ?: "Fournisseur supprimé"
        return toOrder(items, supplierName)
    }

    /**
     * [draftId] — the Brouillon this bon was composed in, if any. It is deleted as the final
     * statement *inside* the transaction, so the draft outlives any failure: if the insert, the
     * price history or the balance recalculation throws, the rollback takes the delete with it and
     * the user's work is still there. "Deleted only after the purchase commits" is enforced by
     * SQLite rather than by callback ordering.
     *
     * [remise] — the supplier's remise on the whole bon, as typed (docs/remise_plan.md, R5): taken off the lines' total,
     * which then is the net to pay. The lines and the price history keep the supplier's prices, which the next bon starts
     * from (D5 as amended, owner 2026-12-05); each line's net cost is what its receipt gives the product and the stock.
     * The business's « Remise maximale » is for sales only (owner, 2026-12-05): a supplier's remise is not a rep's choice.
     */
    suspend fun createPurchaseOrder(order: Map<String, Any?>, draftId: Int? = null, remise: Remise.Typed = Remise.Typed.NONE): Map<String, Any> {
        db.withTransaction {
            val supplierId = (order["supplier_id"] as Number).toInt()
            val date = order["date"] as? String ?: java.time.LocalDate.now().toString()
            val note = order["note"] as? String
            val montantPaye = (order["montant_paye"] as? Number)?.toDouble() ?: 0.0
            @Suppress("UNCHECKED_CAST")
            val itemsList = order["items"] as List<Map<String, Any?>>

            val now = java.time.Instant.now().toString()
            val lineTotals = itemsList.map { Amount.lineTotal(it.lineQuantity(), (it["unit_cost"] as Number).toDouble()) }
            val gross = Amount.documentTotal(lineTotals)
            requireDocumentAmounts(itemsList, "unit_cost", montantPaye, gross)
            val applied = requireRemise(remise, gross, maximum = null)
            val total = Remise.net(gross, applied)
            val supplierEntity = supplierDao.getSupplierById(supplierId)
            val supplierName   = supplierEntity?.name
            val supplierImageUri = supplierEntity?.image_uri

            val orderId = db.purchaseDao().insertOrder(
                PurchaseOrderEntity(
                    supplier_id = supplierId, date = date, total = total, status = "pending",
                    note = note, montant_paye = Amount.normalize(montantPaye), created_at = now,
                    supplier_name = supplierName,
                    supplier_image_uri = supplierImageUri,
                    remise = applied.amount, remise_pct = applied.percent
                )
            ).toInt()

            val itemEntities = mutableListOf<PurchaseOrderItemEntity>()
            val historyEntities = mutableListOf<PriceHistoryEntity>()

            for (map in itemsList) {
                val productId = (map["product_id"] as Number).toInt()
                val quantity = map.lineQuantity()
                val unitCost = (map["unit_cost"] as Number).toDouble()
                val product = productDao.getProductById(productId)
                    ?: refuse(R.string.error_product_not_found, productId)
                requireFitsUnit(product.name, product.unit_type, quantity)

                itemEntities.add(
                    PurchaseOrderItemEntity(
                        purchase_order_id = orderId, product_id = productId, quantity = quantity,
                        unit_cost = unitCost, total_cost = Amount.lineTotal(quantity, unitCost),
                        product_name = product.name, unit_type = product.unit_type,
                        nb_colis = (map["nb_colis"] as? Number)?.toDouble()?.let(Quantity::normalize) ?: 1.0,
                        unite_par_colis = (map["unite_par_colis"] as? Number)?.toInt() ?: 1,
                        has_expiry = (map["has_expiry"] as? Boolean) ?: false,
                        expiry_date = map["expiry_date"] as? String
                    )
                )
                historyEntities.add(
                    PriceHistoryEntity(
                        // The supplier's price, before the bon's remise: what the form suggests next (D5 as amended), so
                        // a remise the supplier gives again is not taken off twice
                        product_id = productId, unit_cost = unitCost,
                        date = date, created_at = now, supplier_name = supplierName ?: "",
                        purchase_order_id = orderId
                    )
                )
            }
            db.purchaseDao().insertItems(itemEntities)
            db.purchaseDao().insertPriceHistory(historyEntities)
            supplierDao.recomputeBalance(supplierId)
            draftId?.let { db.purchaseDraftDao().deleteById(it) }
        }
        return mapOf("message" to "Bon créé avec succès")
    }

    suspend fun receivePurchaseOrder(id: Int, userName: String? = null): Map<String, Any> {
        db.withTransaction {
            val order = db.purchaseDao().getOrderById(id)
                ?: refuse(R.string.error_bon_not_found, id)
            if (order.status == "received") return@withTransaction

            val supplierName = order.supplier_name ?: supplierDao.getSupplierById(order.supplier_id)?.name ?: "Fournisseur supprimé"
            val now = java.time.Instant.now().toString()
            val items = db.purchaseDao().getItemsForOrder(id).sortedBy { it.id }
            // What each line really cost once the bon's remise is shared out (docs/remise_plan.md, D5), in the order the
            // lines were written, as the bon's price history was: that is the cost the product and the stock get
            val lineNets = Remise.lineNets(items.map { it.total_cost }, order.remise)
            val movementEntities = mutableListOf<StockMovementEntity>()
            // The cost each product's lines move, as the setting says now (FIN-04); a product on two lines averages
            // the second on top of the first, so stock and cost run through the bon here.
            val costMethod = CostMethod.fromKey(db.businessSettingsDao().costMethod())
            val running = mutableMapOf<Int, Pair<Double, Double>>()

            for ((index, item) in items.withIndex()) {
                // Without a remise, the line's own price and total, exactly as before remises existed
                val discounted = order.remise > 0
                val lineNet = if (discounted) lineNets[index] else item.total_cost
                val unitNet = if (discounted) Remise.unitCost(lineNet, item.quantity) else item.unit_cost
                // A product moved to the bin since the bon was made still receives its goods — the stock is real
                // and comes back with the product. Only a product that no longer exists at all stops the receipt,
                // rather than marking the bon received with its goods never counted.
                val product = productDao.getProductByIdIncludingBin(item.product_id)
                    ?: refuse(R.string.error_bon_product_missing, item.product_name)

                // ── Date d'expiration : on garde toujours la plus proche (la plus urgente à vendre) ──
                val shouldUpdateExpiry = item.has_expiry && item.expiry_date != null && (
                        product.has_expiry == 0 ||
                                product.expiry_date.isNullOrEmpty() ||
                                item.expiry_date < product.expiry_date
                        )
                if (shouldUpdateExpiry) {
                    productDao.updateProduct(product.copy(has_expiry = 1, expiry_date = item.expiry_date))
                }
                // The stock itself comes from the movement below.

                val (stockBefore, costBefore) = running[item.product_id] ?: (product.stock to product.purchase_price)
                val costAfter = costMethod.costAfter(stockBefore, costBefore, item.quantity, unitNet)
                running[item.product_id] = (stockBefore + item.quantity) to costAfter
                if (kotlin.math.abs(costAfter - costBefore) >= COST_EPSILON) {
                    productDao.updatePurchasePrice(item.product_id, costAfter)
                    db.purchaseDao().setItemCost(item.id, costBefore, costAfter)
                }

                movementEntities += StockMovementEntity(
                    product_id   = item.product_id,
                    product_name = item.product_name,
                    type         = "achat",
                    direction    = "entree",
                    quantity     = item.quantity,
                    emplacement  = "depot",
                    source_label = supplierName,
                    source_type  = "purchase_order",
                    source_id    = id,
                    unit_price   = unitNet,
                    total_value  = lineNet,
                    user_name    = userName,
                    note         = order.note,
                    created_at   = now
                )
            }
            db.stockMovementDao().insertAll(movementEntities)
            db.purchaseDao().updateOrderStatus(id, "received")
        }
        return mapOf("message" to "Bon marqué comme reçu")
    }

    /**
     * [draftId] — the Brouillon this bon was composed in, if any. It is deleted as the final
     * statement *inside* the transaction, so the draft outlives any failure: if the insert, the
     * price history or the balance recalculation throws, the rollback takes the delete with it and
     * the user's work is still there. "Deleted only after the purchase commits" is enforced by
     * SQLite rather than by callback ordering.
     *
     * [remise] — the supplier's remise as typed on the edited bon (docs/remise_plan.md): a percentage is taken of the new
     * lines' total, an amount stays as it is and is refused when the new lines add up to less.
     */
    suspend fun updatePurchaseOrder(id: Int, order: Map<String, Any?>, draftId: Int? = null, remise: Remise.Typed = Remise.Typed.NONE): Map<String, Any> {
        db.withTransaction {
            val note = order["note"] as? String
            val montantPaye = (order["montant_paye"] as? Number)?.toDouble() ?: 0.0
            @Suppress("UNCHECKED_CAST")
            val itemsList = order["items"] as List<Map<String, Any?>>

            val existing = db.purchaseDao().getOrderById(id)
                ?: refuse(R.string.error_bon_not_found, id)
            // Its lines rewritten, a received bon's stock movements would be left as they were (FIN-06): reopen it first
            if (existing.status == "received") refuse(R.string.error_bon_received_edit)
            val supplierName = existing.supplier_name ?: supplierDao.getSupplierById(existing.supplier_id)?.name ?: "Fournisseur supprimé"

            val lineTotals = itemsList.map { Amount.lineTotal(it.lineQuantity(), (it["unit_cost"] as Number).toDouble()) }
            val gross = Amount.documentTotal(lineTotals)
            requireDocumentAmounts(itemsList, "unit_cost", montantPaye, gross)
            val applied = requireRemise(remise, gross, maximum = null)
            val total = Remise.net(gross, applied)
            db.purchaseDao().deleteItemsForOrder(id)

            val now = java.time.Instant.now().toString()
            val itemEntities = mutableListOf<PurchaseOrderItemEntity>()
            val historyEntities = mutableListOf<PriceHistoryEntity>()

            for (map in itemsList) {
                val productId = (map["product_id"] as Number).toInt()
                val quantity = map.lineQuantity()
                val unitCost = (map["unit_cost"] as Number).toDouble()
                val product = productDao.getProductById(productId)
                    ?: refuse(R.string.error_product_not_found, productId)
                requireFitsUnit(product.name, product.unit_type, quantity)

                itemEntities.add(
                    PurchaseOrderItemEntity(
                        purchase_order_id = id, product_id = productId, quantity = quantity,
                        unit_cost = unitCost, total_cost = Amount.lineTotal(quantity, unitCost),
                        product_name = product.name, unit_type = product.unit_type,
                        nb_colis = (map["nb_colis"] as? Number)?.toDouble()?.let(Quantity::normalize) ?: 1.0,
                        unite_par_colis = (map["unite_par_colis"] as? Number)?.toInt() ?: 1,
                        has_expiry = (map["has_expiry"] as? Boolean) ?: false,
                        expiry_date = map["expiry_date"] as? String
                    )
                )
                historyEntities.add(
                    PriceHistoryEntity(
                        product_id = productId, unit_cost = unitCost,
                        date = existing.date, created_at = now, supplier_name = supplierName,
                        purchase_order_id = id
                    )
                )
            }

            db.purchaseDao().insertItems(itemEntities)
            // Its prices replaced, as its lines are: an edit no longer adds a second copy of each (DB-01)
            db.purchaseDao().deletePriceHistoryForOrder(id)
            db.purchaseDao().insertPriceHistory(historyEntities)
            db.purchaseDao().updateOrderFields(id, note, Amount.normalize(montantPaye), total, applied.amount, applied.percent)

            supplierDao.recomputeBalance(existing.supplier_id)
            draftId?.let { db.purchaseDraftDao().deleteById(it) }
        }
        return mapOf("message" to "Bon mis à jour avec succès")
    }

    /**
     * "Annuler" on a reception just swiped by mistake: the bon goes back to pending and its
     * movements go, exactly as before the swipe — without the strict-stock check [reopenPurchaseOrder]
     * makes. That check refuses a reopen that would leave a product below zero, which is right for a
     * deliberate reopen but would trap the user in a reception they never meant: when a product was
     * already negative before the swipe, going back to that state is the whole point.
     */
    suspend fun undoReceivePurchaseOrder(id: Int): Map<String, Any> {
        db.withTransaction {
            val order = db.purchaseDao().getOrderById(id)
                ?: refuse(R.string.error_bon_not_found, id)
            if (order.status != "received") return@withTransaction
            db.purchaseDao().updateOrderStatus(id, "pending")
            db.stockMovementDao().deleteBySource("purchase_order", id)
            restoreReceiptCosts(id)
        }
        return mapOf("message" to "Réception annulée")
    }

    /**
     * Undoing a receipt puts back the costs it moved (FIN-04), last line first — each only if the product's cost is
     * still what that line made it: a cost edited by hand or moved by a later receipt since is left as it is.
     */
    private suspend fun restoreReceiptCosts(orderId: Int) {
        for (item in db.purchaseDao().getItemsForOrder(orderId).sortedByDescending { it.id }) {
            val before = item.cost_before ?: continue
            val after = item.cost_after ?: continue
            val product = productDao.getProductByIdIncludingBin(item.product_id)
            if (product != null && kotlin.math.abs(product.purchase_price - after) < COST_EPSILON) {
                productDao.updatePurchasePrice(item.product_id, before)
            }
            db.purchaseDao().setItemCost(item.id, null, null)
        }
    }

    suspend fun reopenPurchaseOrder(id: Int): Map<String, Any> {
        depotGuard.guard(purchaseProductIds(id)) {
            val order = db.purchaseDao().getOrderById(id)
                ?: refuse(R.string.error_bon_not_found, id)
            if (order.status != "received") return@guard

            db.purchaseDao().updateOrderStatus(id, "pending")
            // Removing the reception's movements takes their quantities back out of stock.
            db.stockMovementDao().deleteBySource("purchase_order", id)
            restoreReceiptCosts(id)
        }
        return mapOf("message" to "Bon rouvert avec succès")
    }

    suspend fun deletePurchaseOrder(id: Int): Map<String, Any> {
        depotGuard.guard(purchaseProductIds(id)) {
            val order = db.purchaseDao().getOrderById(id)
                ?: refuse(R.string.error_bon_not_found, id)

            // A pending bon has no movements; a received one's take their quantities back out of stock.
            db.stockMovementDao().deleteBySource("purchase_order", id)
            if (order.status == "received") restoreReceiptCosts(id)
            db.purchaseDao().deleteItemsForOrder(id)
            // Its prices and a Brouillon editing it go with it (DB-01; owner, 2026-11-13)
            db.purchaseDao().deletePriceHistoryForOrder(id)
            db.purchaseDraftDao().deleteForOrder(id)
            db.purchaseDao().deleteOrderById(id)
            supplierDao.recomputeBalance(order.supplier_id)
        }
        return mapOf("message" to "Bon supprimé avec succès")
    }

    /**
     * Every price this product changed hands at, newest first, each entry carrying its change from
     * the previous movement of its own kind — see [PriceMovement].
     */
    suspend fun getPriceMovements(productId: Int): List<PriceMovement> =
        db.priceMovementDao().forProduct(productId).map { row ->
            PriceMovement(
                kind          = if (row.kind == "achat") PriceMovementKind.ACHAT else PriceMovementKind.VENTE,
                documentId    = row.document_id,
                documentLabel = row.document_label,
                party         = row.party.orEmpty().ifBlank { "—" },
                date          = row.dated_at,
                unitPrice     = row.unit_price,
                quantity      = row.quantity,
                supplierPrice = row.supplier_price
            )
        }.withDeltas()

    /**
     * The price a new bon line of [productId] starts at: what [supplierId] last charged for it on a bon line, before any
     * remise — else what any supplier last charged — or null when it was never bought on a bon, and the product's cost is
     * the start. The supplier's price rather than the cost, which a remise lowers: taken again off the next bon's lines, a
     * remise the supplier always gives would be counted twice (docs/remise_plan.md, D5 as amended; owner 2026-12-05).
     */
    suspend fun suggestedPurchasePrice(productId: Int, supplierId: Int?): Double? =
        db.purchaseDao().lastLinePrice(productId, supplierId ?: -1)

    suspend fun getProductPriceHistory(id: Int): List<PriceHistory> {
        return db.purchaseDao().getPriceHistoryForProduct(id).map { it.toPriceHistory() }
    }

// ── Ventes (محلي بالكامل) ──

    // One query for the whole list. This used to run an item count and a client lookup for every
    // sale — the lookup hidden inside toVente() — so the Ventes screen cost 1 + 2V queries every
    // time it opened or a sale was saved or deleted.
    suspend fun getVentes(clientId: Int? = null): List<Vente> =
        db.venteDao().getVentesWithDetails(clientId).map { row ->
            row.vente.toVenteWith(
                clientName = row.live_client_name ?: "",
                itemsCount = row.items_count,
                items      = null
            )
        }

    /**
     * The Ventes list, paged — see [VentePagingSource]. It replaces reading every sale on each opening
     * of the screen (about 100,000 on the test data) and filtering them in the composable.
     */
    fun pageVentes(query: VenteListQuery): Flow<PagingData<Vente>> =
        Pager(PagingDefaults.config) {
            VentePagingSource(db, query) { row ->
                row.vente.toVenteWith(clientName = row.display_client_name, itemsCount = row.items_count, items = null)
            }
        }.flow

    /** How many sales [query] matches, live. */
    fun observeVenteCount(query: VenteListQuery): Flow<Int> =
        db.venteDao().observeVenteCount(VenteListSql.count(query))

    /** The clients with sales from [source], by name: the Ventes client filter's choices. */
    fun observeVenteClients(source: String): Flow<List<VenteClientChoice>> =
        db.venteDao().observeVenteClients(source)

    /** One sale with its lines, live, or null once it is gone — what the detail screen shows. */
    fun observeVente(id: Int): Flow<Vente?> =
        db.venteDao().observeVenteById(id).map { vente ->
            vente?.toVente(db.venteDao().getItemsForVente(vente.id).map { it.toItem() })
        }

    suspend fun getVente(id: Int): Vente {
        val entity = db.venteDao().getVenteById(id)
            ?: refuse(R.string.error_vente_not_found, id)
        val items = db.venteDao().getItemsForVente(id).map { it.toItem() }
        return entity.toVente(items)
    }

    /**
     * [draftId] — the Brouillon this vente was composed in, if any. It is deleted as the final
     * statement *inside* the transaction, so the draft outlives any failure: if the insert, the
     * stock deltas or the balance recalculation throw, the whole thing rolls back and the user's
     * unsaved work is still there to resume.
     */
    /**
     * @param draftId          a `vente_drafts` row to delete on success — a Dépôt Vente draft.
     * @param tourneeDraftId   a `tournee_vente_drafts` row to delete on success — a van-sale draft.
     *
     * Two parameters rather than one because they name rows in two different tables, and a single
     * id would have to be told which. At most one is ever set: a sale is composed in one form.
     */
    // ── What a document must satisfy before it is written ──

    /**
     * A sale from the camion cannot take more of a product than the camion holds — all its lines together,
     * so two lines of the same product are checked as one. The product may be in the bin: a sale being
     * edited already names it.
     */
    private fun productIdsOf(items: List<Map<String, Any?>>): List<Int> =
        items.map { (it["product_id"] as Number).toInt() }

    private suspend fun purchaseProductIds(orderId: Int): List<Int> =
        db.purchaseDao().getItemsForOrder(orderId).map { it.product_id }

    private suspend fun requireCamionStock(items: List<Map<String, Any?>>) {
        val wanted = items.groupBy { (it["product_id"] as Number).toInt() }
            .mapValues { (_, lines) -> lines.sumOf { it.lineQuantity() } }
        for ((productId, quantity) in wanted) {
            val product = productDao.getProductByIdIncludingBin(productId)
                ?: refuse(R.string.error_product_not_found, productId)
            requireFitsUnit(product.name, product.unit_type, quantity)
            if (quantity > product.camion_stock + AMOUNT_EPSILON) {
                refuse(R.string.error_camion_stock_short, product.name, Quantity.format(product.camion_stock), Quantity.format(quantity))
            }
        }
    }

    /**
     * Lines with a quantity above zero and a price that is not negative, and a paid amount that is not negative.
     * A paid amount above the total is allowed: the excess is an advance, and the party's solde shows it as one.
     */
    private fun requireDocumentAmounts(items: List<Map<String, Any?>>, priceKey: String, montantPaye: Double, total: Double) {
        for (line in items) {
            val quantity = line.lineQuantity()
            val price = (line[priceKey] as Number).toDouble()
            if (!(quantity > 0)) refuse(R.string.error_quantity_positive)
            if (!(price >= 0)) refuse(R.string.error_price_negative)
        }
        if (!(montantPaye >= 0)) refuse(R.string.error_paid_negative)
    }

    /**
     * [typed] taken off lines adding up to [gross], or a refusal naming the rule it breaks (docs/remise_plan.md §5): the
     * form says the same on its field; this is the check nothing gets past. [maximum]: the business's « Remise maximale »
     * for a sale, null for a purchase (a supplier's remise is not limited; owner, 2026-12-05).
     */
    private fun requireRemise(typed: Remise.Typed, gross: Double, maximum: Double?): Remise.Applied {
        when (Remise.problem(typed, gross, maximum)) {
            Remise.Problem.NEGATIVE -> refuse(R.string.error_remise_negative)
            Remise.Problem.PERCENT_OVER_100 -> refuse(R.string.error_remise_percent_over_100, percentText("100"))
            Remise.Problem.OVER_TOTAL -> refuse(R.string.error_remise_over_total)
            Remise.Problem.OVER_MAXIMUM -> refuse(R.string.error_remise_over_maximum, percentText(Remise.percentFigure(maximum ?: 0.0)))
            null -> Unit
        }
        return Remise.apply(typed, gross)
    }

    private fun requirePayment(amount: Double) {
        if (!(amount > 0)) refuse(R.string.error_amount_positive)
    }

    suspend fun createVente(
        clientId: Int, tourneeId: Int?, source: String,
        items: List<Map<String, Any?>>, note: String?, montantPaye: Double,
        userName: String? = null,
        draftId: Int? = null,
        tourneeDraftId: Int? = null,
        /** The remise on the whole sale, as typed (docs/remise_plan.md): taken off the lines' total, which then is the net. */
        remise: Remise.Typed = Remise.Typed.NONE,
        /** Where a rep's tournée sale was made, for its stamp (docs/p1_plan.md P1.5); null from the other forms. */
        place: BonPlace? = null,
    ): Map<String, Any> {
        val time = stampTime()
        depotGuard.guard(productIdsOf(items)) {
            val gross = Amount.documentTotal(items.map { Amount.lineTotal(it.lineQuantity(), (it["unit_price"] as Number).toDouble()) })
            val now = java.time.Instant.now().toString()
            requireDocumentAmounts(items, "unit_price", montantPaye, gross)
            // A sale in a tournée is its author's to make; a dépôt sale is anyone's
            if (tourneeId != null) requireTourneeUnlocked(tourneeId)
            val applied = requireRemise(remise, gross, maximum = db.businessSettingsDao().remiseMaxPct())
            val total = Remise.net(gross, applied)

            // ── تحقق مسبق: فقط للبيع من الشاحنة (Tournée). A dépôt sale goes below zero only when
            // negative stock is allowed; the guard around this refuses it otherwise. ──
            if (source == "camion") requireCamionStock(items)

            val clientEntity   = clientDao.getClientById(clientId)
            val clientName     = clientEntity?.name ?: "Client inconnu"
            val clientImageUri = clientEntity?.image_uri
            val who = Authorship.of(
                pilot(), forCamion = source == "camion",
                camionRep = tourneeId?.let { db.tourneeDao().getTourneeById(it)?.rep_id }, userName = userName,
            )

            val venteUuid = newRowUuid()
            val venteId = db.venteDao().insertVente(
                VenteEntity(
                    uuid = venteUuid,
                    client_id = clientId, tournee_id = tourneeId, source = source,
                    total = total, montant_paye = Amount.normalize(montantPaye), status = "pending",
                    note = note, created_at = now, client_name = clientName,
                    client_image_uri = clientImageUri,  // ← جديد
                    user_name = who.userName,
                    remise = applied.amount, remise_pct = applied.percent,
                    created_by = who.createdBy, rep_id = who.repId,
                )
            ).toInt()
            stamp(time, TrustStampKind.BON, venteUuid, place)

            val movementEntities = mutableListOf<StockMovementEntity>()

            val itemEntities = items.map { map ->
                val productId = (map["product_id"] as Number).toInt()
                val quantity = map.lineQuantity()
                val unitPrice = (map["unit_price"] as Number).toDouble()
                val product = productDao.getProductById(productId)
                    ?: refuse(R.string.error_product_not_found, productId)
                requireFitsUnit(product.name, product.unit_type, quantity)

                movementEntities += StockMovementEntity(
                    product_id   = productId,
                    product_name = product.name,
                    type         = "vente",
                    direction    = "sortie",
                    quantity     = quantity,
                    emplacement  = source,
                    source_label = clientName,
                    source_type  = "vente",
                    source_id    = venteId,
                    unit_price   = unitPrice,
                    total_value  = Amount.lineTotal(quantity, unitPrice),
                    user_name    = who.userName,
                    note         = note,
                    created_at   = now
                )

                VenteItemEntity(
                    vente_id = venteId, product_id = productId, product_name = product.name,
                    unit_type = product.unit_type, quantity = quantity,
                    unit_price = unitPrice, total_price = Amount.lineTotal(quantity, unitPrice),
                    purchase_price_snapshot = product.purchase_price
                )
            }
            db.venteDao().insertItems(itemEntities)
            db.stockMovementDao().insertAll(movementEntities)
            clientDao.recomputeBalance(clientId)
            draftId?.let { db.venteDraftDao().deleteById(it) }
            // Inside the same transaction as the sale, for the same reason: if anything
            // above throws, the draft is still there to resume.
            tourneeDraftId?.let { db.tourneeVenteDraftDao().deleteById(it) }
        }
        return mapOf("message" to "Vente créée avec succès")
    }

    /**
     * [draftId] — the Brouillon this vente was composed in, if any. It is deleted as the final
     * statement *inside* the transaction, so the draft outlives any failure: if the insert, the
     * stock deltas or the balance recalculation throw, the whole thing rolls back and the user's
     * unsaved work is still there to resume.
     */
    suspend fun updateVente(
        id: Int, clientId: Int, items: List<Map<String, Any?>>,
        note: String?, montantPaye: Double,
        userName: String? = null,
        draftId: Int? = null,
        /**
         * The remise as typed on the edited sale (docs/remise_plan.md): a percentage is taken of the new lines' total, an
         * amount in DA stays as typed. [Remise.Typed.NONE] takes it off.
         */
        remise: Remise.Typed = Remise.Typed.NONE,
    ): Map<String, Any> {
        // Only the new lines can lower the dépôt: a product taken off the sale gets its stock back.
        depotGuard.guard(productIdsOf(items)) {
            val existing = db.venteDao().getVenteById(id)
                ?: refuse(R.string.error_vente_not_found, id)
            requireUnlocked(existing.created_by)
            // A sale stays its client's: the edit never writes client_id, and another client's balance would be the one
            // recomputed while the real one stayed stale (FIN-06)
            if (existing.client_id != clientId) refuse(R.string.error_vente_client_changed)
            val gross = Amount.documentTotal(items.map { Amount.lineTotal(it.lineQuantity(), (it["unit_price"] as Number).toDouble()) })
            requireDocumentAmounts(items, "unit_price", montantPaye, gross)
            val applied = requireRemise(remise, gross, maximum = db.businessSettingsDao().remiseMaxPct())
            val total = Remise.net(gross, applied)

            // عكس تأثير العناصر القديمة على المخزون — removing the sale's movements puts their
            // quantities back, so the camion check below sees the stock as it was before this sale.
            db.stockMovementDao().deleteBySource("vente", id)
            // ── تحقق مسبق: فقط للبيع من الشاحنة (Tournée) ──
            if (existing.source == "camion") requireCamionStock(items)
            // A product already on the sale keeps the cost it was sold at, estimated or not; only a
            // product added by this edit takes today's purchase price.
            val keptCosts = db.venteDao().getItemsForVente(id).associateBy { it.product_id }
            db.venteDao().deleteItemsForVente(id)

            val now = java.time.Instant.now().toString()
            val clientName = clientDao.getClientById(clientId)?.name ?: "Client inconnu"
            // An edit keeps who recorded the sale (created_by and rep_id are never written here); with a role, its
            // name too, so « Effectué par » stays its author's.
            val keptName = if (pilot().hasRole) existing.user_name else userName
            val movementEntities = mutableListOf<StockMovementEntity>()

            val itemEntities = items.map { map ->
                val productId = (map["product_id"] as Number).toInt()
                val quantity = map.lineQuantity()
                val unitPrice = (map["unit_price"] as Number).toDouble()
                // The sale already names the product: it stays editable after the product went to the bin.
                val product = productDao.getProductByIdIncludingBin(productId)
                    ?: refuse(R.string.error_product_not_found, productId)
                requireFitsUnit(product.name, product.unit_type, quantity)

                movementEntities += StockMovementEntity(
                    product_id   = productId,
                    product_name = product.name,
                    type         = "vente",
                    direction    = "sortie",
                    quantity     = quantity,
                    emplacement  = existing.source,
                    source_label = clientName,
                    source_type  = "vente",
                    source_id    = id,
                    unit_price   = unitPrice,
                    total_value  = Amount.lineTotal(quantity, unitPrice),
                    user_name    = keptName,
                    note         = note,
                    created_at   = now
                )

                val kept = keptCosts[productId]
                VenteItemEntity(
                    vente_id = id, product_id = productId, product_name = product.name,
                    unit_type = product.unit_type, quantity = quantity,
                    unit_price = unitPrice, total_price = Amount.lineTotal(quantity, unitPrice),
                    purchase_price_snapshot = kept?.purchase_price_snapshot ?: product.purchase_price,
                    cost_estimated = kept?.cost_estimated ?: false
                )
            }
            db.venteDao().insertItems(itemEntities)
            db.stockMovementDao().insertAll(movementEntities)
            db.venteDao().updateVenteFields(id, note, Amount.normalize(montantPaye), total, keptName, applied.amount, applied.percent)
            clientDao.recomputeBalance(clientId)
            draftId?.let { db.venteDraftDao().deleteById(it) }
        }
        return mapOf("message" to "Vente mise à jour avec succès")
    }

    /** Takes back "Livré" — the undo of a delivery swiped by mistake. Only the status changes. */
    suspend fun undeliverVente(id: Int): Map<String, Any> {
        db.venteDao().updateVenteStatus(id, "pending")
        return mapOf("message" to "Vente remise en attente")
    }

    suspend fun deliverVente(id: Int): Map<String, Any> {
        db.venteDao().updateVenteStatus(id, "delivered")
        return mapOf("message" to "Vente marquée comme livrée")
    }

    suspend fun deleteVente(id: Int): Map<String, Any> {
        db.withTransaction {
            val existing = db.venteDao().getVenteById(id)
                ?: refuse(R.string.error_vente_not_found, id)
            requireUnlocked(existing.created_by)
            // A sale its client returned goods from keeps them: deleting the returns too would move stock and the
            // balance behind the user's back, as a tournée with sales is kept (DB-01)
            if (db.retourClientDao().countForVente(id) > 0) refuse(R.string.error_vente_has_returns)
            // Removing the sale's movements puts its quantities back in stock.
            db.stockMovementDao().deleteBySource("vente", id)
            db.venteDao().deleteItemsForVente(id)
            // A Brouillon editing it goes with it (DB-01; owner, 2026-11-13)
            db.venteDraftDao().deleteForVente(id)
            // Its stamp goes with it: unsent, the sale never happened as far as the server knows (P1.4)
            db.trustStampDao().deleteForSubject(existing.uuid)
            db.venteDao().deleteVenteById(id)
            clientDao.recomputeBalance(existing.client_id)
            // The sale was what made the client "visité" on its tournée: without it, and with no
            // other sale there, they are to visit again.
            existing.tournee_id?.let { db.tourneeClientDao().unvisitIfNoSale(it, existing.client_id) }
        }
        return mapOf("message" to "Vente supprimée avec succès")
    }

    // Supplier transactions
    // ── Supplier transactions (محلي بالكامل) ──

    /**
     * A supplier's detail-screen ledger: figures over all its purchase orders and payments, how many
     * entries there are, and only the [limit] latest.
     *
     * This replaces a function that loaded every purchase order in the database, filtered them down
     * to this supplier in Kotlin, added all its payments and sorted the lot, to show four rows and two
     * sums. The figures now come from COUNT/SUM queries and the rows from the first page of the
     * ledger's own queries. What the screen shows is unchanged: Total facturé is the orders' totals,
     * Total payé their amounts paid plus the payments; the count includes the "Solde initial" entry,
     * which the list always carried, even at 0; and the latest entries are ordered as before —
     * newest created first, orders, then payments, then the opening balance at the same instant.
     */
    suspend fun getSupplierLedgerPreview(id: Int, limit: Int): SupplierLedgerPreview = withContext(Dispatchers.Default) {
        val supplier = supplierDao.getSupplierById(id) ?: return@withContext SupplierLedgerPreview()
        val orders   = db.purchaseDao().getInvoiceTotalsForSupplier(id)
        val payments = db.supplierPaymentDao().getPaymentTotalsForSupplier(id)

        val factureTx = db.purchaseDao().pageOrdersForSupplier(id, null, null, "", "TOUTES", limit)
            .map { order ->
                SupplierTransaction(
                    type = "facture", id = order.id, amount = order.total,
                    montant_paye = order.montant_paye, status = order.status,
                    note = order.note, created_at = order.created_at, numero = order.numero, reste = order.reste
                )
            }

        val paiementTx = db.supplierPaymentDao().pagePaymentsForSupplier(id, null, null, "", limit)
            .map { payment ->
                SupplierTransaction(
                    type = "paiement", id = payment.id, amount = payment.amount,
                    montant_paye = null, status = null,
                    note = payment.note, created_at = payment.created_at
                )
            }

        val soldeInitialTx = listOf(
            SupplierTransaction(
                type = "solde_initial", id = supplier.id, amount = supplier.initial_balance,
                montant_paye = null, status = null, note = null, created_at = supplier.created_at
            )
        )

        SupplierLedgerPreview(
            totalFacture = orders.total,
            totalPaye    = orders.paid + payments.total,
            count        = orders.count + payments.count + 1,
            // Each part is newest first already, so the [limit] latest of the whole history are among them.
            latest       = (factureTx + paiementTx + soldeInitialTx).sortedByDescending { it.created_at }.take(limit)
        )
    }

    suspend fun countSupplierLedger(supplierId: Int, filter: AchatFilter, search: String): Int {
        val statusFilter = if (filter == AchatFilter.VERSEMENT) "TOUTES" else filter.name
        val ordersCount = if (filter != AchatFilter.VERSEMENT)
            db.purchaseDao().countOrdersForSupplier(supplierId, search, statusFilter) else 0
        val paiementsCount = if (filter == AchatFilter.TOUTES || filter == AchatFilter.VERSEMENT)
            db.supplierPaymentDao().countPaymentsForSupplier(supplierId, search) else 0
        val soldeInitialCount = if (filter == AchatFilter.TOUTES && search.isBlank()) {
            val supplier = supplierDao.getSupplierById(supplierId)
            if (supplier != null && supplier.initial_balance != 0.0) 1 else 0
        } else 0
        return ordersCount + paiementsCount + soldeInitialCount
    }

    fun getSupplierLedgerPaged(
        supplierId: Int,
        filter: AchatFilter,
        search: String
    ): kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<SupplierTransaction>> =
        com.distrigo.app.core.paging.pagedFlow {
            com.distrigo.app.data.local.paging.SupplierLedgerPagingSource(
                db = db,
                purchaseDao = db.purchaseDao(),
                paymentDao = db.supplierPaymentDao(),
                supplierDao = supplierDao,
                supplierId = supplierId,
                filter = filter,
                search = search
            )
        }


    suspend fun addSupplierPayment(id: Int, amount: Double, note: String?): Map<String, Any> {
        requirePayment(amount)
        db.withTransaction {
            db.supplierPaymentDao().insertPayment(
                SupplierPaymentEntity(
                    supplier_id = id, amount = Amount.normalize(amount), note = note,
                    created_at = java.time.Instant.now().toString()
                )
            )
            supplierDao.recomputeBalance(id)
        }
        return mapOf("message" to "Paiement enregistré")
    }

    suspend fun deleteSupplierPayment(supplierId: Int, paymentId: Int): Map<String, Any> {
        db.withTransaction {
            db.supplierPaymentDao().deletePaymentById(paymentId)
            supplierDao.recomputeBalance(supplierId)
        }
        return mapOf("message" to "Paiement supprimé")
    }

    suspend fun updateSupplierPayment(supplierId: Int, paymentId: Int, amount: Double): Map<String, Any> {
        requirePayment(amount)
        db.withTransaction {
            db.supplierPaymentDao().updatePaymentAmount(paymentId, Amount.normalize(amount))
            supplierDao.recomputeBalance(supplierId)
        }
        return mapOf("message" to "Paiement mis à jour")
    }

// ── Clients (محلي بالكامل للبيانات الأساسية) ──

    /** The wilaya to prefill when adding a client — see [ClientDao.getMostCommonWilaya]. */
    suspend fun getMostCommonClientWilaya(): String? = clientDao.getMostCommonWilaya()

    /** One client by id — what a sale opened on a known client needs, rather than the whole list. */
    suspend fun getClientById(id: Int): Client? = clientDao.getClientById(id)?.toClient()

    suspend fun getClients(): List<Client> {
        return clientDao.getAllClients().map { it.toClient() }
    }

    // Source of truth réactive : émet automatiquement à chaque écriture sur la table clients
    // (création, modification, recalcul de solde après vente/paiement…), quel que soit l'écran.
    // ── The client lists and pickers, searched and paged in SQL (PERF-01) ──
    // A sale rewrites its client's balance: these reload the page in view and recount, where the whole table was
    // read and mapped again by every screen holding it.

    fun pageClients(query: com.distrigo.app.data.local.paging.ClientListQuery): Flow<PagingData<Client>> =
        Pager(com.distrigo.app.data.local.paging.OffsetPagingSource.config) {
            com.distrigo.app.data.local.paging.OffsetPagingSource(
                db, arrayOf("clients"),
                count = { clientDao.countClients(com.distrigo.app.data.local.paging.ClientListSql.count(query)) },
                rows  = { offset, limit -> clientDao.pageClients(com.distrigo.app.data.local.paging.ClientListSql.page(query, offset, limit)).map { it.toClient() } },
            )
        }.flow

    fun observeClientCount(query: com.distrigo.app.data.local.paging.ClientListQuery): Flow<Int> =
        clientDao.observeClientCount(com.distrigo.app.data.local.paging.ClientListSql.count(query))

    fun observeSecteurCounts(query: com.distrigo.app.data.local.paging.ClientListQuery): Flow<List<com.distrigo.app.data.local.paging.SecteurCount>> =
        clientDao.observeSecteurCounts(com.distrigo.app.data.local.paging.ClientListSql.secteurCounts(query))

    fun observeClientSummary(query: com.distrigo.app.data.local.paging.ClientListQuery): Flow<com.distrigo.app.data.local.paging.PartySummary> =
        clientDao.observeSummary(com.distrigo.app.data.local.paging.ClientListSql.summary(query))

    /** The places the clients have, for the filter sheet: [column] is wilaya_name, commune_name or secteur_name. */
    suspend fun clientPlaces(query: com.distrigo.app.data.local.paging.ClientListQuery, column: String, inWilaya: String? = null): List<String?> =
        clientDao.clientPlaces(com.distrigo.app.data.local.paging.ClientListSql.places(query, column, inWilaya))

    fun observeClient(id: Int): Flow<Client?> = clientDao.observeClient(id).map { it?.toClient() }

    suspend fun clientIdsInSecteur(query: com.distrigo.app.data.local.paging.ClientListQuery, secteur: String?): List<Int> =
        clientDao.clientIds(com.distrigo.app.data.local.paging.ClientListSql.idsInSecteur(query, secteur))

    suspend fun getClient(id: Int): Client? = clientDao.getClientById(id)?.toClient()

    suspend fun addClient(client: Map<String, Any?>): Map<String, Any> = db.withTransaction {
        val secteurId = (client["secteur_id"] as? Number)?.toInt()
        // A client created from a quartier: the quartier must still be there, in the client's secteur; its name is read here
        val quartierId = (client["quartier_id"] as? Number)?.toInt()
        val quartierName = quartierId?.let { quartierName(it, secteurId) }
        val entity = ClientEntity(
            name = client["name"] as? String ?: "",
            phone = client["phone"] as? String,
            wilaya_name = client["wilaya_name"] as? String,
            commune_name = client["commune_name"] as? String,
            secteur_id = secteurId,
            secteur_name = client["secteur_name"] as? String,
            address = client["address"] as? String,
            note = client["note"] as? String,
            balance = (client["balance"] as? Number)?.toDouble() ?: 0.0,
            customer_type = client["customer_type"] as? String ?: "retail",
            image_uri = client["image_uri"] as? String,
            latitude = (client["latitude"] as? Number)?.toDouble(),
            longitude = (client["longitude"] as? Number)?.toDouble(),
            quartier_id = quartierId,
            quartier_name = quartierName,
        )
        val newId = clientDao.insertClient(entity)
        mapOf("id" to newId.toDouble(), "message" to "Client added successfully")
    }

    suspend fun updateClient(id: Int, client: Map<String, Any?>): Map<String, Any> = db.withTransaction {
        val existing = clientDao.getClientById(id) ?: return@withTransaction mapOf("error" to "Client not found")
        val secteurId = if (client.containsKey("secteur_id")) (client["secteur_id"] as? Number)?.toInt() else existing.secteur_id
        // A quartier is inside its secteur: another secteur (or none) takes the client out of it, unless the
        // form says which quartier of the new one — then that quartier must be there, in that secteur
        val keepsQuartier = secteurId == existing.secteur_id
        val quartierId = if (client.containsKey("quartier_id")) (client["quartier_id"] as? Number)?.toInt()
            else if (keepsQuartier) existing.quartier_id else null
        val quartierName = when {
            quartierId == null -> null
            !client.containsKey("quartier_id") -> existing.quartier_name
            else -> quartierName(quartierId, secteurId)
        }
        val updatedEntity = existing.copy(
            quartier_id = quartierId,
            quartier_name = quartierName,
            name = client["name"] as? String ?: existing.name,
            phone = if (client.containsKey("phone")) client["phone"] as? String else existing.phone,
            wilaya_name = if (client.containsKey("wilaya_name")) client["wilaya_name"] as? String else existing.wilaya_name,
            commune_name = if (client.containsKey("commune_name")) client["commune_name"] as? String else existing.commune_name,
            secteur_id = if (client.containsKey("secteur_id")) (client["secteur_id"] as? Number)?.toInt() else existing.secteur_id,
            secteur_name = if (client.containsKey("secteur_name")) client["secteur_name"] as? String else existing.secteur_name,
            address = if (client.containsKey("address")) client["address"] as? String else existing.address,
            note = if (client.containsKey("note")) client["note"] as? String else existing.note,
            customer_type = client["customer_type"] as? String ?: existing.customer_type,
            image_uri = if (client.containsKey("image_uri")) client["image_uri"] as? String else existing.image_uri,
            latitude = if (client.containsKey("latitude")) (client["latitude"] as? Number)?.toDouble() else existing.latitude,
            longitude = if (client.containsKey("longitude")) (client["longitude"] as? Number)?.toDouble() else existing.longitude
        )
        clientDao.updateClient(updatedEntity)
        mapOf("message" to "Client updated successfully")
    }

    /** Quartier [quartierId]'s name, refused unless it is still there in secteur [secteurId]. Inside a transaction. */
    private fun quartierName(quartierId: Int, secteurId: Int?): String =
        db.query(SimpleSQLiteQuery("SELECT nom FROM quartiers WHERE id = ? AND secteur_id IS ?", arrayOf<Any?>(quartierId, secteurId)))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: refuse(R.string.error_quartier_gone)

    /** A client goes to the bin only once its account is settled: a hidden debt or advance is not one. */
    suspend fun deleteClient(id: Int): Map<String, Any> {
        db.withTransaction {
            val client = clientDao.getClientById(id) ?: return@withTransaction
            requireSettled(client.balance)
            clientDao.softDeleteClientById(id)
        }
        return mapOf("message" to "Client deleted successfully")
    }

// ── Chargements (محلي بالكامل عبر Room) ──



    /**
     * @param draftId a `chargement_drafts` row to delete on success — either a listed Brouillon or
     *   the single-product card's private editing state, since both live in that table and both
     *   are finalised the same way.
     */
    suspend fun createChargement(
        note: String?,
        items: List<Map<String, Any?>>,
        userName: String? = null,
        draftId: Int? = null
    ): Map<String, Any> {
        // Unloading only (every line toward the dépôt) is allowed even when the license is read-only; loading is
        // not (D4, docs/license_l5_enforcement.md §3).
        val unloading = items.isNotEmpty() && items.all { it["direction"] == "vers_depot" }
        LicenseWriteGate.allowing(db, LicenseWriteGate.Allowance.TRUCK_UNLOAD.takeIf { unloading }) {
            depotGuard.guard(productIdsOf(items)) {
                val today = java.time.LocalDate.now().toString()
                val now   = java.time.Instant.now().toString()

                val sessionId = db.chargementDao().getSessionByDate(today)?.id
                    ?: db.chargementDao().insertSession(
                        ChargementSessionEntity(session_date = today, note = null, created_at = now)
                    ).toInt()

                val who = Authorship.ofChargement(pilot(), userName)
                val chargementId = db.chargementDao().insertChargement(
                    ChargementEntity(
                        session_id = sessionId, note = note, created_at = now,
                        created_by = who.createdBy, rep_id = who.repId,
                    )
                ).toInt()
                val itemEntities = mutableListOf<ChargementItemEntity>()

                for (map in items) {
                    val productId = map["product_id"] as Int
                    val quantity  = map.lineQuantity()
                    val direction = map["direction"] as String

                    val product = productDao.getProductById(productId)
                        ?: refuse(R.string.error_product_not_found, productId)

                    requireFitsUnit(product.name, product.unit_type, quantity)

                    // Chargement = transfert interne pur (dépôt ↔ camion) : ne touche jamais au total (stock)
                    // Ne génère volontairement aucun StockMovementEntity : ce n'est pas un mouvement
                    // du stock global, seulement une répartition interne dépôt ↔ camion.
                    // The line itself is the transfer's record: inserting it moves `camion_stock`
                    // (see StockLedger.kt).
                    itemEntities.add(
                        ChargementItemEntity(
                            chargement_id = chargementId,
                            product_id    = productId,
                            quantity      = quantity,
                            direction     = direction,
                            product_name  = product.name,
                            unit_type     = product.unit_type
                        )
                    )
                }
                db.chargementDao().insertItems(itemEntities)
                // Last, and inside the transaction: if anything above throws, the whole thing rolls
                // back and the draft is still there to resume.
                draftId?.let { db.chargementDraftDao().deleteById(it) }
            }
        }
        return mapOf("message" to "Chargement créé avec succès")
    }
    suspend fun deleteChargement(id: Int): Map<String, Any> {
        // Undoing a transfer back to the dépôt puts that stock in the camion again.
        val productIds = db.chargementDao().getItemsForChargement(id).map { it.product_id }
        depotGuard.guard(productIds) {
            // عكس التأثير: removing the transfer lines returns their quantities to where they came from.
            db.chargementDao().deleteItemsForChargement(id)
            db.chargementDao().deleteChargementById(id)
        }
        return mapOf("message" to "Chargement supprimé avec succès")
    }




    // ── Mouvements de stock (lecture) ──
    private fun StockMovementEntity.toStockMovement() = StockMovement(
        id = this.id, product_id = this.product_id, product_name = this.product_name,
        type = this.type, direction = this.direction, quantity = this.quantity,
        emplacement = this.emplacement, source_label = this.source_label,
        source_type = this.source_type, source_id = this.source_id,
        unit_price = this.unit_price, total_value = this.total_value,
        user_name = this.user_name, note = this.note, created_at = this.created_at
    )

    /**
     * A product's latest [limit] movements, for the detail screen's short list. It used to read the
     * product's whole history - over 3,000 rows for a best-seller on the test data - and keep four.
     */
    suspend fun getRecentMovementsForProduct(productId: Int, limit: Int): List<StockMovement> =
        db.stockMovementDao().getRecentMovementsForProduct(productId, limit).map { it.toStockMovement() }

    /** A Mouvements list, paged - see [MovementPagingSource]. */
    fun pageMovements(query: MovementListQuery): Flow<PagingData<StockMovement>> =
        Pager(PagingDefaults.config) { MovementPagingSource(db, query) { it.toStockMovement() } }.flow

    /** The list's three figures - count, entrées, sorties - for [query], summed in SQL, live. */
    fun observeMovementTotals(query: MovementListQuery): Flow<MovementTotals> =
        db.stockMovementDao().observeMovementTotals(MovementListSql.totals(query))

    /** How many movements [query] matches, once. */
    suspend fun countMovements(query: MovementListQuery): Int =
        db.stockMovementDao().countMovements(MovementListSql.count(query))

    suspend fun getMovementById(id: Int): StockMovement? {
        return db.stockMovementDao().getMovementById(id)?.toStockMovement()
    }

    /**
     * A product's movements, narrowed as the Mouvements sheet asks — see MovementFilters.
     *
     * The picked days are local and both included: from the first moment of [dateFrom] to the first
     * moment after [dateTo]. Compared as strings with `created_at`, the days themselves used to leave
     * out the whole last day, and read the others in UTC.
     */
    suspend fun getFilteredMovements(
        productId   : Int? = null,
        dateFrom    : String? = null,
        dateTo      : String? = null,
        direction   : String? = null,
        emplacement : String? = null,
        types       : List<String> = emptyList(),
        party       : String? = null,
        partyId     : Int? = null,
    ): List<StockMovement> =
        db.stockMovementDao()
            .pageMovements(MovementListSql.all(movementQuery(productId, dateFrom, dateTo, direction, emplacement, types, party, partyId)))
            .map { it.toStockMovement() }

    /**
     * The filter sheet's values as a [MovementListQuery]. The picked days are local and both included:
     * from the first moment of [dateFrom] to the first moment after [dateTo].
     */
    fun movementQuery(
        productId   : Int?,
        dateFrom    : String?,
        dateTo      : String?,
        direction   : String?,
        emplacement : String?,
        types       : List<String>,
        party       : String?,
        partyId     : Int?,
    ): MovementListQuery {
        val (start, end) = BusinessDates.dayRangeBounds(dateFrom, dateTo)
        return MovementListQuery(productId, start, end, direction, emplacement, types, party, partyId)
    }

    /** The clients this product's movements name, for the filter's own list. */
    suspend fun clientsForProductMovements(productId: Int): List<PartyRow> =
        db.stockMovementDao().clientsForProduct(productId)

    /** The suppliers this product's movements name. */
    suspend fun suppliersForProductMovements(productId: Int): List<PartyRow> =
        db.stockMovementDao().suppliersForProduct(productId)






// ── Client transactions (محلي بالكامل) ──

    /**
     * A client's detail-screen ledger: figures over all its sales and payments, how many there are,
     * and only the [limit] latest entries.
     *
     * This replaces a function that loaded every sale and every payment the client ever had, merged
     * and sorted them, to show four rows and two sums. The figures now come from COUNT/SUM queries and
     * the rows from the first page of the ledger's own queries. What the screen shows is unchanged:
     * Total facturé is the sales' totals, Total payé their amounts paid plus the payments, and the
     * latest entries are ordered as before — newest created first, sales before payments at the same
     * instant.
     */
    suspend fun getClientLedgerPreview(id: Int, limit: Int): ClientLedgerPreview = withContext(Dispatchers.Default) {
        val ventes   = db.venteDao().getInvoiceTotalsForClient(id)
        val payments = db.clientPaymentDao().getPaymentTotalsForClient(id)

        val venteTx = db.venteDao().pageVentesForClient(id, null, null, "", "TOUTES", limit).map { vente ->
            ClientTransaction(
                type = "vente", id = vente.id, amount = null,
                total = vente.total, montant_paye = vente.montant_paye,
                status = vente.status, note = vente.note, created_at = vente.created_at,
                numero = vente.numero, reste = vente.reste
            )
        }

        val paiementTx = db.clientPaymentDao().pagePaymentsForClient(id, null, null, "", limit).map { payment ->
            ClientTransaction(
                type = "paiement", id = payment.id, amount = payment.amount,
                total = null, montant_paye = null, status = null,
                note = payment.note, created_at = payment.created_at
            )
        }

        ClientLedgerPreview(
            totalFacture = ventes.total,
            totalPaye    = ventes.paid + payments.total,
            count        = ventes.count + payments.count,
            // Each part is newest first already, so the [limit] latest of the whole history are among them.
            latest       = (venteTx + paiementTx).sortedByDescending { it.created_at }.take(limit)
        )
    }

    suspend fun countClientLedger(clientId: Int, filter: FactureFilter, search: String): Int {
        val statusFilter = if (filter == FactureFilter.VERSEMENT) "TOUTES" else filter.name
        val ventesCount = if (filter != FactureFilter.VERSEMENT)
            db.venteDao().countVentesForClient(clientId, search, statusFilter) else 0
        val paiementsCount = if (filter == FactureFilter.TOUTES || filter == FactureFilter.VERSEMENT)
            db.clientPaymentDao().countPaymentsForClient(clientId, search) else 0
        return ventesCount + paiementsCount
    }

    fun getClientLedgerPaged(
        clientId: Int,
        filter: FactureFilter,
        search: String
    ): kotlinx.coroutines.flow.Flow<androidx.paging.PagingData<ClientTransaction>> =
        com.distrigo.app.core.paging.pagedFlow {
            com.distrigo.app.data.local.paging.ClientLedgerPagingSource(
                db = db,
                venteDao = db.venteDao(),
                paymentDao = db.clientPaymentDao(),
                clientId = clientId,
                filter = filter,
                search = search
            )
        }

    /**
     * Emits at once, then each time a client's ledger may have changed — a sale or a payment written
     * anywhere — so its result count follows the list instead of only the filter.
     */
    fun clientLedgerChanges(): kotlinx.coroutines.flow.Flow<Set<String>> =
        db.invalidationTracker.createFlow("ventes", "client_payments")

    /** The supplier-side [clientLedgerChanges]: bons, payments and the opening balance. */
    fun supplierLedgerChanges(): kotlinx.coroutines.flow.Flow<Set<String>> =
        db.invalidationTracker.createFlow("purchase_orders", "supplier_payments", "suppliers")

    suspend fun addClientPayment(id: Int, amount: Double, note: String?): Map<String, Any> {
        requirePayment(amount)
        val who = Authorship.of(pilot(), forCamion = true)
        val time = stampTime()
        db.withTransaction {
            val paymentUuid = newRowUuid()
            db.clientPaymentDao().insertPayment(
                ClientPaymentEntity(
                    uuid = paymentUuid,
                    client_id = id, amount = Amount.normalize(amount), note = note,
                    created_at = java.time.Instant.now().toString(),
                    created_by = who.createdBy, rep_id = who.repId,
                )
            )
            stamp(time, TrustStampKind.ENCAISSEMENT, paymentUuid)
            clientDao.recomputeBalance(id)
        }
        return mapOf("message" to "Paiement enregistré")
    }

    suspend fun deleteClientPayment(clientId: Int, paymentId: Int): Map<String, Any> {
        db.withTransaction {
            db.clientPaymentDao().getPaymentById(paymentId)?.let { requireUnlocked(it.created_by) }
            db.trustStampDao().deleteForPayment(paymentId)
            db.clientPaymentDao().deletePaymentById(paymentId)
            clientDao.recomputeBalance(clientId)
        }
        return mapOf("message" to "Paiement supprimé")
    }

    suspend fun updateClientPayment(clientId: Int, paymentId: Int, amount: Double): Map<String, Any> {
        requirePayment(amount)
        db.withTransaction {
            db.clientPaymentDao().getPaymentById(paymentId)?.let { requireUnlocked(it.created_by) }
            db.clientPaymentDao().updatePaymentAmount(paymentId, Amount.normalize(amount))
            clientDao.recomputeBalance(clientId)
        }
        return mapOf("message" to "Paiement mis à jour")
    }

    // ── Tournées (محلي بالكامل) ──

    // Two queries for the whole list, however many tournées and sales there are: one aggregate for
    // the counters every card shows, one for all their secteurs. No sales are loaded — nothing that
    // shows the list reads them. Only getTournee, behind the detail screen, does.
    suspend fun getTournees(): List<Tournee> {
        val secteurs = db.tourneeSecteurDao().getAll().groupBy { it.tournee_id }
        return db.tourneeDao().getAllTourneeSummaries()
            .map { it.toTournee(secteurs[it.tournee.id].orEmpty()) }
    }

    // The detail screen is the one reader of a tournée's sales, so this is the one path that loads
    // them — in a single query that also brings each sale's live client name and item count. The
    // counters come from those same rows, computed exactly as they were before.
    suspend fun getTournee(id: Int): Tournee {
        val entity = db.tourneeDao().getTourneeById(id)
            ?: refuse(R.string.error_tournee_not_found, id)
        val rows = db.venteDao().getVentesWithDetailsForTournee(id)
        val planned = db.tourneeClientDao().getForTournee(id)
        return entity.toTournee(
            secteurs     = db.tourneeSecteurDao().getForTournee(id),
            clientsCount = com.distrigo.app.data.local.dao.TourneeVisits.count(
                visitedOnList = planned.filter { it.status == "visite" }.map { it.client_id },
                buyers        = rows.map { it.vente.client_id },
            ),
            clientsTotal = com.distrigo.app.data.local.dao.TourneeVisits.total(
                onList = planned.map { it.client_id },
                buyers = rows.map { it.vente.client_id },
            ),
            ventesCount  = rows.size,
            totalVentes  = rows.sumOf { it.vente.total },
            resteTotal   = rows.sumOf { it.vente.total - it.vente.montant_paye },
            ventes       = rows.map {
                it.vente.toVenteWith(clientName = it.live_client_name ?: "", itemsCount = it.items_count, items = null)
            }
        )
    }

    // The banner shows the open tournée's name and nothing else. Same selection as before — the
    // existing getOpenTournee query — then its counters, without its sales.
    /** The clients who bought on tournée [id]: the Dashboard's « Avec achat ». */
    suspend fun clientIdsWithSaleOnTournee(id: Int): Set<Int> =
        db.venteDao().getVentesForTournee(id).map { it.client_id }.toSet()

    suspend fun getOpenTournee(): Tournee? {
        val open = openTourneeIn(OpenTourneeScope.mine(pilot())) ?: return null
        val summary = db.tourneeDao().getTourneeSummary(open.id) ?: return null
        return summary.toTournee(db.tourneeSecteurDao().getForTournee(open.id))
    }

    suspend fun createTournee(
        nom: String, wilayaName: String?, communeName: String?, note: String?,
        secteurs: List<TourneeSecteur> = emptyList()
    ): Map<String, Any> {
        val now = java.time.Instant.now().toString()
        val who = Authorship.ofTournee(pilot())
        val time = stampTime()
        db.withTransaction {
            requireNoOtherOpenTournee(OpenTourneeScope.mine(pilot()), except = null)
            val tourneeUuid = newRowUuid()
            val newId = db.tourneeDao().insertTournee(
                TourneeEntity(
                    uuid = tourneeUuid,
                    status = "ouverte", date_debut = now, date_fin = null, note = note,
                    nom = nom, wilaya_name = wilayaName, commune_name = communeName, created_at = now,
                    created_by = who.createdBy, rep_id = who.repId,
                )
            ).toInt()
            stamp(time, TrustStampKind.TOURNEE_START, tourneeUuid)
            replaceTourneeSecteurs(newId, secteurs)
        }
        return mapOf("message" to "Tournée créée avec succès")
    }

    /**
     * The camion is one: its stock is a single figure, loaded by chargements that name no tournée. Two open
     * tournées would sell from the same load without either knowing, so only one is open at a time. In the Business
     * pilot each rep has a camion, so the rule holds per rep ([OpenTourneeScope]).
     */
    private suspend fun requireNoOtherOpenTournee(scope: OpenTourneeScope, except: Int?) {
        val open = openTourneeIn(scope) ?: return
        if (open.id == except) return
        refuse(R.string.error_tournee_already_open, open.nom)
    }

    /** The first open tournée in [scope]; with no role, the query as it always was. */
    private suspend fun openTourneeIn(scope: OpenTourneeScope): TourneeEntity? =
        if (scope.all) db.tourneeDao().getOpenTournee()
        else db.tourneeDao().getOpenTourneeOf(scope.repId, scope.unassigned)

    /** Allowed even when the license is read-only (D4, docs/license_l5_enforcement.md §3). */
    suspend fun closeTournee(id: Int): Map<String, Any> {
        val time = stampTime()
        // Its stamp too, inside the same allowance: « Consultation seule » still closes a tournée (P1.4)
        LicenseWriteGate.allowing(db, LicenseWriteGate.Allowance.TOURNEE_CLOSE) {
            requireTourneeUnlocked(id)
            db.tourneeDao().updateTourneeStatus(id, "fermée", java.time.Instant.now().toString())
            if (time != null) db.tourneeDao().getTourneeById(id)?.let { stamp(time, TrustStampKind.TOURNEE_CLOSE, it.uuid) }
        }
        return mapOf("message" to "Tournée fermée avec succès")
    }

    suspend fun reopenTournee(id: Int): Map<String, Any> {
        db.withTransaction {
            requireTourneeUnlocked(id)
            val rep = db.tourneeDao().getTourneeById(id)?.rep_id
            requireNoOtherOpenTournee(OpenTourneeScope.withTourneeOf(pilot(), rep), except = id)
            db.tourneeDao().updateTourneeStatus(id, "ouverte", null)
        }
        return mapOf("message" to "Tournée rouverte avec succès")
    }

    suspend fun updateTournee(
        id: Int, nom: String, wilayaName: String?, communeName: String?, note: String?,
        secteurs: List<TourneeSecteur> = emptyList()
    ): Map<String, Any> {
        db.withTransaction {
            requireTourneeUnlocked(id)
            db.tourneeDao().updateTourneeFields(id, nom, wilayaName, communeName, note)
            replaceTourneeSecteurs(id, secteurs)
        }
        return mapOf("message" to "Tournée mise à jour avec succès")
    }

    /**
     * The tournée's secteurs are edited as a set, not one at a time, so the whole list is rewritten
     * rather than diffed — the rows carry no state of their own that a delete could lose, and the
     * rewrite is what keeps `order_index` equal to the order shown in the form.
     */
    private suspend fun replaceTourneeSecteurs(tourneeId: Int, secteurs: List<TourneeSecteur>) {
        db.tourneeSecteurDao().deleteForTournee(tourneeId)
        if (secteurs.isEmpty()) return
        db.tourneeSecteurDao().insertAll(
            secteurs.mapIndexed { index, secteur ->
                TourneeSecteurEntity(
                    tournee_id   = tourneeId,
                    secteur_id   = secteur.secteurId,
                    secteur_name = secteur.nom,
                    order_index  = index
                )
            }
        )
    }

    /**
     * Deletes a tournée with no sale, and everything that is only its own: its secteurs, its client plan and its
     * unfinished sales (drafts). The check and the deletes in one transaction, so no sale can attach in between — and a
     * tournée refused for its sales keeps its drafts (DATA-02, audit 2026-11-09: they used to be deleted before it).
     */
    suspend fun deleteTournee(id: Int): Map<String, Any> {
        val linked = db.withTransaction {
            requireTourneeUnlocked(id)
            val linkedVentes = db.venteDao().getVentesForTournee(id)
            if (linkedVentes.isNotEmpty()) return@withTransaction true
            // No foreign key cascades: nothing else would ever reach these rows again
            db.tourneeVenteDraftDao().deleteForTournee(id)
            db.tourneeClientDao().deleteForTournee(id)
            db.tourneeSecteurDao().deleteForTournee(id)
            db.tourneeDao().getTourneeById(id)?.let { db.trustStampDao().deleteForSubject(it.uuid) }
            db.tourneeDao().deleteTourneeById(id)
            false
        }
        if (linked) return mapOf("error" to com.distrigo.app.core.text.appText(R.string.error_tournee_has_sales))
        return mapOf("message" to "Tournée supprimée avec succès")
    }

    suspend fun getSecteursForCommune(communeName: String): List<Secteur> =
        db.secteurDao().getSecteursForCommune(communeName).map { it.toSecteur() }

    suspend fun createSecteur(nom: String, communeName: String, wilayaName: String?): Secteur {
        val now = java.time.Instant.now().toString()
        val entity = SecteurEntity(
            nom = nom, commune_name = communeName, wilaya_name = wilayaName, created_at = now
        )
        val newId = db.secteurDao().insertSecteur(entity)
        return entity.copy(id = newId.toInt()).toSecteur()
    }

    private fun SecteurEntity.toSecteur() = Secteur(
        id = this.id, nom = this.nom, communeName = this.commune_name, wilayaName = this.wilaya_name
    )

    /**
     * Detaches a client from a tournée's plan.
     *
     * The client record and any ventes already made to them are untouched: this removes a planned
     * visit, not history. A vente made to this client stays on the tournée and keeps counting
     * towards its total, which is why nothing else needs reversing here.
     */
    suspend fun removeClientFromTournee(tourneeId: Int, clientId: Int): Map<String, Any> {
        db.withTransaction {
            requireTourneeUnlocked(tourneeId)
            db.tourneeClientDao().remove(tourneeId, clientId)
        }
        return mapOf("message" to "Client retiré de la tournée")
    }

    /**
     * Adds clients to a tournée's plan, skipping any already on it — and any repeated in [clientIds].
     *
     * The read of who is already planned and the insert are one transaction, so two calls cannot both
     * decide a client is missing. The unique index on (tournee_id, client_id) is what guarantees a
     * client appears once; this keeps a repeat from reaching it as a constraint error.
     */
    suspend fun addClientsToTournee(tourneeId: Int, clientIds: List<Int>): Map<String, Any> {
        db.withTransaction {
            requireTourneeUnlocked(tourneeId)
            val existing = db.tourneeClientDao().getClientIdsForTournee(tourneeId).toSet()
            val toAdd = clientIds.distinct().filter { it !in existing }
            val startIndex = existing.size
            val entities = toAdd.mapIndexed { i, clientId ->
                TourneeClientEntity(
                    tournee_id = tourneeId, client_id = clientId,
                    status = "a_visiter", order_index = startIndex + i, visited_at = null
                )
            }
            if (entities.isNotEmpty()) db.tourneeClientDao().insertAll(entities)
        }
        return mapOf("message" to "Clients ajoutés avec succès")
    }

    suspend fun setCurrentTourneeClient(tourneeId: Int, clientId: Int): Map<String, Any> {
        db.withTransaction {
            requireTourneeUnlocked(tourneeId)
            db.tourneeClientDao().clearCurrent(tourneeId)
            db.tourneeClientDao().updateStatus(tourneeId, clientId, "en_cours", null)
        }
        return mapOf("message" to "Client courant défini")
    }

    suspend fun markTourneeClientVisited(tourneeId: Int, clientId: Int): Map<String, Any> {
        val time = stampTime()
        db.withTransaction {
            requireTourneeUnlocked(tourneeId)
            db.tourneeClientDao().updateStatus(
                tourneeId, clientId, "visite", java.time.Instant.now().toString()
            )
            if (time != null) clientDao.getClientById(clientId)?.let { stamp(time, TrustStampKind.VISIT, it.uuid) }
        }
        return mapOf("message" to "Client marqué comme visité")
    }

    suspend fun getTourneeClientsWithDetails(tourneeId: Int): List<TourneeClientInfo> {
        return db.tourneeClientDao().getForTournee(tourneeId).mapNotNull { tc ->
            clientDao.getClientById(tc.client_id)?.let { entity ->
                TourneeClientInfo(client = entity.toClient(), status = tc.status, visitedAt = tc.visited_at)
            }
        }
    }
}

/** Slack for sums of decimals, so a quantity typed as 0.3 is not refused against a stock summed as 0.30000000000000004. */
private const val AMOUNT_EPSILON = 1e-6

/** The most values put in one SQL `IN (…)`: under the 999 older Android builds of SQLite accept. */
private const val IN_LIST_CHUNK = 900

/** Below half a centime, two costs are the same: what a receipt counts as no change, and its undo as untouched. */
private const val COST_EPSILON = 0.005
