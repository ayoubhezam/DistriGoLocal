package com.distrigo.app.ui.products

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.designsystem.LocalLicense

import com.distrigo.app.data.model.ProductUnit
import com.distrigo.app.core.format.westernDigits
import com.distrigo.app.core.format.westernNumber
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.data.model.Quantity
import com.distrigo.app.data.repository.ProductDuplicate
import com.distrigo.app.data.local.entity.MAX_BARCODES_PER_PRODUCT
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.scanner.BarcodeScannerScreen
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.shadow
import kotlin.math.roundToInt
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.common.rememberPhotoPicker
import com.distrigo.app.data.model.Amount
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import com.distrigo.app.ui.common.fieldTouchBounds

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProductFormScreen(
    product   : Product? = null,
    onBack    : () -> Unit,
    onSaved   : (Int) -> Unit,
    viewModel : ProductViewModel = hiltViewModel()
) {
    val isEdit = product != null

    val context  = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var name          by remember { mutableStateOf(product?.name ?: "") }
    var barcode       by remember { mutableStateOf(product?.barcode ?: "") }
    // The product's other codes; [barcode] above is the primary one. Saved together, primary first.
    var extraBarcodes     by remember { mutableStateOf(product?.barcodes?.drop(1) ?: emptyList()) }
    var newExtraBarcode   by remember { mutableStateOf("") }
    var extraBarcodeError by remember { mutableStateOf("") }
    // Which field a scan fills: the primary code, or a new one in the list.
    var scanForExtra      by remember { mutableStateOf(false) }
    var sellingPrice  by remember { mutableStateOf(if (isEdit) product!!.selling_price.toString() else "") }
    var purchasePrice by remember { mutableStateOf(if (isEdit) product!!.purchase_price.toString() else "") }
    val money = LocalMoneyFormatter.current
    var packages      by remember { mutableStateOf(if (isEdit) product!!.packages.toString() else "") }
    var packSize      by remember { mutableStateOf(if (isEdit) product!!.pack_size.toString() else "") }
    var minStock      by remember { mutableStateOf(if (isEdit) formatQty(product!!.min_stock) else "0") }
    var unitType      by remember { mutableStateOf(if (isEdit) product!!.unit_type else "carton") }
    var hasExpiry     by remember { mutableStateOf(if (isEdit) product!!.has_expiry == 1 else false) }
    var expiryDate    by remember { mutableStateOf(if (isEdit) product?.expiry_date ?: "" else "") }
    var imageBase64   by remember { mutableStateOf<String?>(if (isEdit) product!!.image_uri else null) }
    var imageRotation by remember { mutableStateOf(0f) }

    val categories            by viewModel.categories.collectAsStateWithLifecycle()
    var selectedCategoryId    by remember { mutableStateOf<Int?>(if (isEdit) product!!.category_id else null) }
    var categoryExpanded      by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var newCategoryName       by remember { mutableStateOf("") }

    val sousCategories              by viewModel.sousCategories.collectAsStateWithLifecycle()
    var selectedSousCategorieId     by remember { mutableStateOf<Int?>(if (isEdit) product?.sous_categorie_id else null) }
    var sousCategorieExpanded       by remember { mutableStateOf(false) }
    var showAddSousCategorieDialog  by remember { mutableStateOf(false) }
    var newSousCategorieName        by remember { mutableStateOf("") }
    var isInitialCategoryEffect     by remember { mutableStateOf(true) }

    LaunchedEffect(selectedCategoryId) {
        if (isInitialCategoryEffect) {
            isInitialCategoryEffect = false
        } else {
            selectedSousCategorieId = null
        }
    }

    val marques             by viewModel.marques.collectAsStateWithLifecycle()
    var selectedMarqueId    by remember { mutableStateOf<Int?>(if (isEdit) product?.marque_id else null) }
    var marqueExpanded      by remember { mutableStateOf(false) }
    var showAddMarqueDialog by remember { mutableStateOf(false) }
    var newMarqueName       by remember { mutableStateOf("") }

    val suppliers             by viewModel.suppliers.collectAsStateWithLifecycle()
    var selectedSupplierId by remember { mutableStateOf<Int?>(if (isEdit) product?.supplier_id else null) }
    var supplierExpanded      by remember { mutableStateOf(false) }
    var showAddSupplierDialog by remember { mutableStateOf(false) }
    var showAddProductDialog by remember { mutableStateOf(false) }
    var newProductName        by remember { mutableStateOf("") }
    var newProductUnitType    by remember { mutableStateOf("pièce") }
    var newProductPurchasePrice by remember { mutableStateOf("") }
    var newProductSellingPrice  by remember { mutableStateOf("") }
    var newSupplierName       by remember { mutableStateOf("") }
    var newSupplierPhone      by remember { mutableStateOf("") }

    var nameError          by remember { mutableStateOf("") }
    var barcodeError       by remember { mutableStateOf("") }
    var sellingPriceError  by remember { mutableStateOf("") }
    var purchasePriceError by remember { mutableStateOf("") }
    var showMarginWarn     by remember { mutableStateOf(false) }
    var isSaving           by remember { mutableStateOf(false) }
    val datePickerState    = rememberDatePickerState()
    var showDatePicker     by remember { mutableStateOf(false) }
    var showScanner        by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(pageCount = { 2 })
    val tabItems = listOf(
        Triple(stringResource(R.string.products_form_tab_essential), Icons.Default.Inventory2, 0),
        Triple(stringResource(R.string.products_form_tab_options), Icons.Default.AutoAwesome, 1)
    )
    // The form's words, fetched here: its checks below are plain functions
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    val nameTaken = stringResource(R.string.error_product_name_taken)
    val tooManyBarcodes = stringResource(R.string.error_too_many_barcodes, MAX_BARCODES_PER_PRODUCT)

    // Camera or gallery, the choice offered on the photo itself — see PhotoPicker.
    val photoPicker = rememberPhotoPicker(
        onPicked = { ref -> imageBase64 = ref },
        onError  = { message -> android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show() }
    )

    val computedStock = if (unitType == "pièce")
        (packages.toIntOrNull() ?: 0) * (packSize.toIntOrNull() ?: 0)
    else
        packages.toIntOrNull() ?: 0

    /** Every code the product will have, the primary first. */
    fun allBarcodes(): List<String> =
        (listOf(barcode) + extraBarcodes).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Adds [code] to the other codes, or says why not. A code already on the form is refused here; one
     * another product has is refused against the database when saving.
     */
    fun addExtraBarcode(code: String): Boolean {
        val trimmed = code.trim()
        extraBarcodeError = when {
            trimmed.isEmpty() -> res.getString(R.string.products_form_barcode_enter)
            trimmed == barcode.trim() || trimmed in extraBarcodes -> res.getString(R.string.products_form_barcode_in_list)
            allBarcodes().size >= MAX_BARCODES_PER_PRODUCT -> tooManyBarcodes
            else -> ""
        }
        if (extraBarcodeError.isNotEmpty()) return false
        extraBarcodes = extraBarcodes + trimmed
        return true
    }

    fun validate(): Boolean {
        var valid = true
        nameError = ""; barcodeError = ""; extraBarcodeError = ""; sellingPriceError = ""; purchasePriceError = ""
        if (name.isBlank()) {
            nameError = res.getString(R.string.products_form_name_required)
            valid = false
        }
        if (barcode.isBlank()) {
            barcodeError = res.getString(R.string.products_form_barcode_required)
            valid = false
        } else if (barcode.trim() in extraBarcodes) {
            barcodeError = res.getString(R.string.products_form_barcode_also_other)
            valid = false
        }
        if (sellingPrice.toDoubleOrNull() == null || sellingPrice.toDouble() <= 0)
            { sellingPriceError = res.getString(R.string.common_required); valid = false }
        if (purchasePrice.toDoubleOrNull() == null || purchasePrice.toDouble() <= 0)
            { purchasePriceError = res.getString(R.string.common_required); valid = false }
        return valid
    }

    /**
     * A refused save: a duplicate goes on its field, anything else is logged, as before. Told apart by what they name,
     * not by their words, which follow the app's language: a code goes on the field that holds it.
     */
    fun showSaveError(what: String, error: String) {
        android.util.Log.e("DISTRIGO", "$what error: $error")
        isSaving = false
        when {
            error == nameTaken -> nameError = error
            error == tooManyBarcodes -> extraBarcodeError = error
            barcode.isNotBlank() && error.contains(barcode.trim()) -> barcodeError = error
            extraBarcodes.any { it.isNotBlank() && error.contains(it.trim()) } -> extraBarcodeError = error
        }
        if (pagerState.currentPage != 0) coroutineScope.launch { pagerState.animateScrollToPage(0) }
    }

    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current

    fun submit(sp: Double, pp: Double) {
        isSaving = true
        val data = if (isEdit) {
            mapOf(
                "name"           to name.trim(),
                "barcodes"       to allBarcodes(),
                "selling_price"  to sp,
                "purchase_price" to pp,
                "min_stock"      to (Quantity.parse(minStock) ?: 0.0),
                "packages"       to 0,
                // `packages` stays 0 — stock is moved by chargements and purchases, never typed
                // here. `pack_size` is different: it describes the packaging, not the stock level,
                // and nothing else in the app can supply it. Saved as 0 for a carton product, where
                // the field is not shown and the value would be meaningless.
                "pack_size"      to if (unitType == "pièce") (packSize.toIntOrNull() ?: 0) else 0,
                "unit_type"      to unitType,
                "has_expiry"     to if (hasExpiry) 1 else 0,
                "expiry_date"    to if (hasExpiry) expiryDate else null,
                "image_uri"      to imageBase64,
                "category_id"    to selectedCategoryId,
                "sous_categorie_id" to selectedSousCategorieId,
                "marque_id"      to selectedMarqueId
            )
        } else {
            mapOf(
                "name"           to name.trim(),
                "barcodes"       to allBarcodes(),
                "selling_price"  to sp,
                "purchase_price" to pp,
                "stock"          to 0,
                "min_stock"      to (Quantity.parse(minStock) ?: 0.0),
                "packages"       to 0,
                "pack_size"      to if (unitType == "pièce") (packSize.toIntOrNull() ?: 0) else 0,
                "unit_type"      to unitType,
                "has_expiry"     to if (hasExpiry) 1 else 0,
                "expiry_date"    to if (hasExpiry) expiryDate else null,
                "image_uri"      to imageBase64,
                "category_id"    to selectedCategoryId,
                "sous_categorie_id" to selectedSousCategorieId,
                "marque_id"      to selectedMarqueId
            )
        }
        if (isEdit) {
            viewModel.updateProduct(
                id        = product!!.id,
                product   = data,
                onSuccess = {
                    val originalSupplierId = product?.supplier_id
                    when {
                        selectedSupplierId != null && selectedSupplierId != originalSupplierId -> {
                            viewModel.unlinkProductFromAllSuppliers(
                                productId = product.id,
                                onSuccess = {
                                    viewModel.linkProductToSupplier(
                                        supplierId    = selectedSupplierId!!,
                                        productId     = product.id,
                                        purchasePrice = pp,
                                        onSuccess     = { onSaved(product.id) },
                                        onError       = { onSaved(product.id) }
                                    )
                                },
                                onError = { onSaved(product.id) }
                            )
                        }
                        selectedSupplierId == null && originalSupplierId != null -> {
                            viewModel.unlinkProductFromAllSuppliers(
                                productId = product.id,
                                onSuccess = { onSaved(product.id) },
                                onError   = { onSaved(product.id) }
                            )
                        }
                        else -> onSaved(product.id)
                    }
                },
                onError = { error -> showSaveError("Update", error) }
            )
        } else {
            viewModel.addProduct(
                product   = data,
                onSuccess = { result ->
                    val newProductId = (result["id"] as? Double)?.toInt() ?: 0
                    if (selectedSupplierId != null && newProductId > 0) {
                        viewModel.linkProductToSupplier(
                            supplierId    = selectedSupplierId!!,
                            productId     = newProductId,
                            purchasePrice = pp,
                            onSuccess     = { onSaved(newProductId) },
                            onError       = { onSaved(newProductId) }
                        )
                    } else {
                        onSaved(newProductId)
                    }
                },
                onError = { error -> showSaveError("Add", error) }
            )
        }
    }

    fun save(forceSubmit: Boolean = false) {
        if (!validate()) {
            if (pagerState.currentPage != 0) {
                coroutineScope.launch { pagerState.animateScrollToPage(0) }
            }
            return
        }
        val sp = sellingPrice.toDouble()
        val pp = purchasePrice.toDouble()
        if (pp >= sp && !forceSubmit) { showMarginWarn = true; return }
        coroutineScope.launch {
            // Against the database, not the list on screen, which may be stale or still loading.
            val codes = allBarcodes()
            val duplicate = viewModel.duplicateOf(name.trim(), codes, product?.id ?: -1)
            when (duplicate) {
                ProductDuplicate.NAME -> nameError = nameTaken
                ProductDuplicate.BARCODE -> {
                    // Named, since the one taken may be any code in the list.
                    val taken = viewModel.takenBarcode(codes, product?.id ?: -1)
                    val message = res.getString(R.string.error_barcode_taken, taken)
                    if (taken == barcode.trim()) barcodeError = message else extraBarcodeError = message
                }
                null -> license.runOrExplain { submit(sp, pp) }
            }
            if (duplicate != null && pagerState.currentPage != 0) pagerState.animateScrollToPage(0)
        }
    }

    BackHandler { onBack() }

    if (showScanner) {
        BackHandler { showScanner = false }
        BarcodeScannerScreen(
            onBarcodeScanned = { code ->
                if (scanForExtra) {
                    if (addExtraBarcode(code)) newExtraBarcode = ""
                } else {
                    barcode = code
                    barcodeError = ""
                }
                showScanner = false
            },
            onClose = { showScanner = false }
        )
        return
    }

    // ── Date Picker Dialog ──
    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        // Locale.ROOT: the stored date is always yyyy-MM-dd in 0–9, whatever the phone's language
                        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                        expiryDate = sdf.format(java.util.Date(millis))
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.common_action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.common_action_cancel)) }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    // ── Margin Warning Dialog ──
    if (showMarginWarn) {
        AlertDialog(
            onDismissRequest = { showMarginWarn = false },
            title = { Text(stringResource(R.string.products_form_margin_title)) },
            text  = {
                Column {
                    Text(stringResource(R.string.products_form_margin_sale, Amount.parse(sellingPrice)?.let(money::da) ?: "$sellingPrice DA"))
                    Text(stringResource(R.string.products_form_margin_purchase, Amount.parse(purchasePrice)?.let(money::da) ?: "$purchasePrice DA"), color = DsColors.Danger)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.products_form_margin_question), fontSize = DsTextSize.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showMarginWarn = false; save(forceSubmit = true) }) {
                    Text(stringResource(R.string.common_action_continue), color = DsColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showMarginWarn = false }) { Text(stringResource(R.string.common_action_fix)) }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Add Supplier Dialog ──
    if (showAddSupplierDialog) {
        AlertDialog(
            onDismissRequest = { showAddSupplierDialog = false; newSupplierName = ""; newSupplierPhone = "" },
            title = { Text(stringResource(R.string.products_form_new_supplier)) },
            text  = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value         = newSupplierName,
                        onValueChange = { newSupplierName = it },
                        placeholder   = { Text(stringResource(R.string.products_form_supplier_name)) },
                        singleLine    = true,
                        shape         = DsShapes.medium,
                        modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                        colors        = dsTextFieldColors(
                            focusedBorderColor   = DsColors.Primary,
                            unfocusedBorderColor = DsColors.Border
                        )
                    )
                    OutlinedTextField(
                        value         = newSupplierPhone,
                        onValueChange = { newSupplierPhone = westernDigits(it) },
                        placeholder   = { Text(stringResource(R.string.common_label_phone)) },
                        singleLine    = true,
                        shape         = DsShapes.medium,
                        modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                        colors        = dsTextFieldColors(
                            focusedBorderColor   = DsColors.Primary,
                            unfocusedBorderColor = DsColors.Border
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newSupplierName.isNotBlank()) {
                        viewModel.addSupplierAndRefresh(
                            name      = newSupplierName.trim(),
                            phone     = newSupplierPhone.trim().ifEmpty { null },
                            onSuccess = { id ->
                                selectedSupplierId    = id
                                showAddSupplierDialog = false
                                newSupplierName       = ""
                                newSupplierPhone      = ""
                            }
                        )
                    }
                }) { Text(stringResource(R.string.common_action_add), color = DsColors.Primary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddSupplierDialog = false
                    newSupplierName  = ""
                    newSupplierPhone = ""
                }) { Text(stringResource(R.string.common_action_cancel)) }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }


    // ── Add Category Dialog ──
    if (showAddCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showAddCategoryDialog = false; newCategoryName = "" },
            title = { Text(stringResource(R.string.products_form_new_category)) },
            text  = {
                OutlinedTextField(
                    value         = newCategoryName,
                    onValueChange = { newCategoryName = it },
                    placeholder   = { Text(stringResource(R.string.products_form_category_example)) },
                    singleLine    = true,
                    shape         = DsShapes.medium,
                    modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                    colors        = dsTextFieldColors(
                        focusedBorderColor   = DsColors.Primary,
                        unfocusedBorderColor = DsColors.Border
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newCategoryName.isNotBlank()) {
                        viewModel.addCategoryAndRefresh(
                            name      = newCategoryName.trim(),
                            onSuccess = { id: Int ->
                                selectedCategoryId    = id
                                showAddCategoryDialog = false
                                newCategoryName       = ""
                            }
                        )
                    }
                }) { Text(stringResource(R.string.common_action_add), color = DsColors.Primary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddCategoryDialog = false; newCategoryName = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Add Sous-catégorie Dialog ──
    if (showAddSousCategorieDialog && selectedCategoryId != null) {
        AlertDialog(
            onDismissRequest = { showAddSousCategorieDialog = false; newSousCategorieName = "" },
            title = { Text(stringResource(R.string.products_form_new_subcategory)) },
            text  = {
                OutlinedTextField(
                    value         = newSousCategorieName,
                    onValueChange = { newSousCategorieName = it },
                    placeholder   = { Text(stringResource(R.string.products_form_subcategory_example)) },
                    singleLine    = true,
                    shape         = DsShapes.medium,
                    modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                    colors        = dsTextFieldColors(
                        focusedBorderColor   = DsColors.Primary,
                        unfocusedBorderColor = DsColors.Border
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newSousCategorieName.isNotBlank()) {
                        viewModel.addSousCategorieAndRefresh(
                            name       = newSousCategorieName.trim(),
                            categoryId = selectedCategoryId!!,
                            onSuccess  = { id: Int ->
                                selectedSousCategorieId    = id
                                showAddSousCategorieDialog = false
                                newSousCategorieName       = ""
                            }
                        )
                    }
                }) { Text(stringResource(R.string.common_action_add), color = DsColors.Primary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddSousCategorieDialog = false; newSousCategorieName = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    // ── Add Marque Dialog ──
    if (showAddMarqueDialog) {
        AlertDialog(
            onDismissRequest = { showAddMarqueDialog = false; newMarqueName = "" },
            title = { Text(stringResource(R.string.products_form_new_brand)) },
            text  = {
                OutlinedTextField(
                    value         = newMarqueName,
                    onValueChange = { newMarqueName = it },
                    placeholder   = { Text(stringResource(R.string.products_form_brand_example)) },
                    singleLine    = true,
                    shape         = DsShapes.medium,
                    modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                    colors        = dsTextFieldColors(
                        focusedBorderColor   = DsColors.Primary,
                        unfocusedBorderColor = DsColors.Border
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newMarqueName.isNotBlank()) {
                        viewModel.addMarqueAndRefresh(
                            name      = newMarqueName.trim(),
                            onSuccess = { id: Int ->
                                selectedMarqueId    = id
                                showAddMarqueDialog = false
                                newMarqueName        = ""
                            }
                        )
                    }
                }) { Text(stringResource(R.string.common_action_add), color = DsColors.Primary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddMarqueDialog = false; newMarqueName = "" }) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        // ── Header ──
        DsTopAppBar(
            title    = stringResource(if (isEdit) R.string.products_form_edit_title else R.string.products_form_new_title),
            subtitle = stringResource(if (isEdit) R.string.products_form_edit_sub else R.string.products_form_new_sub),
            leading  = DsTopBarLeading.Back(onBack)
        )

// ── Tabs (pill segmented control, elastic indicator) ──
        val density      = LocalDensity.current
        val isRtl        = LocalLayoutDirection.current == LayoutDirection.Rtl
        val tabOffsetsPx = remember { mutableStateListOf(0f, 0f) }
        val tabWidthsPx  = remember { mutableStateListOf(0f, 0f) }
        var tabHeightPx  by remember { mutableStateOf(0f) }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(DsShapes.large)
                .background(DsColors.SurfaceSunken)
                .padding(4.dp)
        ) {
            val pageFraction = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (tabItems.size - 1).toFloat())

            // ── Floating elastic pill (behind the labels) ──
            if (tabWidthsPx[0] > 0f && tabWidthsPx[1] > 0f && tabHeightPx > 0f) {
                val leftIndex  = kotlin.math.floor(pageFraction).toInt().coerceIn(0, tabItems.size - 1)
                val rightIndex = kotlin.math.ceil(pageFraction).toInt().coerceIn(0, tabItems.size - 1)
                val localT     = pageFraction - leftIndex

                val indicatorLeftPx: Float
                val indicatorRightPx: Float
                if (leftIndex == rightIndex) {
                    indicatorLeftPx  = tabOffsetsPx[leftIndex]
                    indicatorRightPx = tabOffsetsPx[leftIndex] + tabWidthsPx[leftIndex]
                } else {
                    // حافة تتأخر ثم تلحق بسرعة (ease-in) وحافة تتقدم بسرعة ثم تتباطأ (ease-out) = تمدد مرن
                    val easeIn  = localT * localT
                    val easeOut = 1f - (1f - localT) * (1f - localT)
                    // The edge in the direction of travel leads: the right one in French, the left one in Arabic
                    indicatorLeftPx  = androidx.compose.ui.util.lerp(tabOffsetsPx[leftIndex], tabOffsetsPx[rightIndex], if (isRtl) easeOut else easeIn)
                    indicatorRightPx = androidx.compose.ui.util.lerp(
                        tabOffsetsPx[leftIndex] + tabWidthsPx[leftIndex],
                        tabOffsetsPx[rightIndex] + tabWidthsPx[rightIndex],
                        if (isRtl) easeIn else easeOut
                    )
                }

                Box(
                    modifier = Modifier
                        // positionInParent is measured from the left in either direction, so place it from the left
                        .align(AbsoluteAlignment.TopLeft)
                        .absoluteOffset { IntOffset(indicatorLeftPx.roundToInt(), 0) }
                        .width(with(density) { (indicatorRightPx - indicatorLeftPx).toDp() })
                        .height(with(density) { tabHeightPx.toDp() })
                        .shadow(2.dp, DsShapes.large)
                        .clip(DsShapes.large)
                        .background(DsColors.Surface)
                )
            }

            // ── Labels (on top، ألوان متدرّجة بسلاسة بدل القفز) ──
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tabItems.forEach { (title, icon, index) ->
                    val proximity = (1f - kotlin.math.abs(pageFraction - index)).coerceIn(0f, 1f)
                    val tint      = androidx.compose.ui.graphics.lerp(DsColors.TextSecondary, DsColors.Primary, proximity)

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .onGloballyPositioned {
                                tabOffsetsPx[index] = it.positionInParent().x
                                tabWidthsPx[index]  = it.size.width.toFloat()
                                tabHeightPx         = it.size.height.toFloat()
                            }
                            .clickable { coroutineScope.launch { pagerState.animateScrollToPage(index) } }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            title,
                            fontSize   = DsTextSize.bodySmall,
                            color      = tint,
                            fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // ── Pages ──
        HorizontalPager(
            state    = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { page ->
            val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            val absOffset  = pageOffset.coerceIn(-1f, 1f).let { if (it < 0f) -it else it }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        shadowElevation = lerp(0.dp, 16.dp, absOffset).toPx()
                        shape = RectangleShape
                        clip  = false
                        alpha = lerp(1f, 0.97f, absOffset)
                    }
                    .background(DsColors.SurfaceMuted)
            ) {
            when (page) {
                0 -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // ── Nom ──
                    FormField(
                        label         = stringResource(R.string.products_form_name),
                        value         = name,
                        onValueChange = { name = it; nameError = "" },
                        error         = nameError,
                        placeholder   = stringResource(R.string.products_form_name_example)
                    )
                    Spacer(Modifier.height(12.dp))

                    // ── Code-barres ──
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                        Column(modifier = Modifier.weight(1f)) {
                            FormField(
                                label         = stringResource(R.string.products_form_barcode),
                                value         = barcode,
                                onValueChange = { barcode = westernDigits(it); barcodeError = "" },
                                error         = barcodeError,
                                placeholder   = "EAN-13"
                            )
                        }
                        Button(
                            onClick        = { scanForExtra = false; showScanner = true },
                            modifier       = Modifier.height(56.dp),
                            shape          = DsShapes.medium,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors         = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryLight, contentColor = DsColors.Primary)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = stringResource(R.string.common_cd_scan_barcode), modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.products_form_scan), fontSize = DsTextSize.caption, color = DsColors.Primary)
                            }
                        }
                        Button(
                            onClick        = {
                                // The next product id, as 13 digits — asked of the database, not of a
                                // catalogue held in memory.
                                viewModel.generateBarcode { barcode = it }
                            },
                            modifier       = Modifier.height(56.dp),
                            shape          = DsShapes.medium,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors         = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryLight, contentColor = DsColors.Primary)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.products_form_cd_generate_barcode), modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.products_form_generate), fontSize = DsTextSize.caption, color = DsColors.Primary)
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Autres codes-barres ──
                    OtherBarcodesField(
                        primary       = barcode.trim(),
                        codes         = extraBarcodes,
                        newCode       = newExtraBarcode,
                        onNewCode     = { newExtraBarcode = it; extraBarcodeError = "" },
                        error         = extraBarcodeError,
                        onAdd         = { if (addExtraBarcode(newExtraBarcode)) newExtraBarcode = "" },
                        onScan        = { scanForExtra = true; showScanner = true },
                        onRemove      = { code -> extraBarcodes = extraBarcodes - code; extraBarcodeError = "" },
                        onMakePrimary = { code ->
                            // The chosen code takes the primary's place, and the old primary joins the list where it was.
                            val old = barcode.trim()
                            barcode = code
                            extraBarcodes = extraBarcodes.map { if (it == code) old else it }.filter { it.isNotEmpty() }
                            barcodeError = ""; extraBarcodeError = ""
                        }
                    )

                    Spacer(Modifier.height(12.dp))

                    // ── Fournisseur ──
                    Text(stringResource(R.string.common_label_supplier), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded         = supplierExpanded,
                            onExpandedChange = { supplierExpanded = it },
                            modifier         = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value         = suppliers.find { it.id == selectedSupplierId }?.name ?: stringResource(R.string.products_no_supplier),
                                onValueChange = {},
                                readOnly      = true,
                                trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = supplierExpanded) },
                                modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                                shape         = DsShapes.medium,
                                colors        = dsTextFieldColors(
                                    unfocusedBorderColor = DsColors.Border,
                                    focusedBorderColor   = DsColors.Primary
                                )
                            )
                            ExposedDropdownMenu(
                                expanded         = supplierExpanded,
                                onDismissRequest = { supplierExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.products_no_supplier), color = DsColors.TextSecondary) },
                                    onClick = { selectedSupplierId = null; supplierExpanded = false }
                                )
                                suppliers.forEach { supplier ->
                                    DropdownMenuItem(
                                        text    = { Text(supplier.name) },
                                        onClick = { selectedSupplierId = supplier.id; supplierExpanded = false }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick  = { showAddSupplierDialog = true },
                            modifier = Modifier.height(56.dp),
                            shape    = DsShapes.medium,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = androidx.compose.ui.graphics.Color.White)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Prix ──
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            FormField(
                                label         = stringResource(R.string.products_form_sale_price),
                                value         = sellingPrice,
                                onValueChange = { sellingPrice = it; sellingPriceError = "" },
                                error         = sellingPriceError,
                                placeholder   = "0.00",
                                isNumber      = true,
                                trailingText  = "DA"
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            FormField(
                                label         = stringResource(R.string.products_form_purchase_price),
                                value         = purchasePrice,
                                onValueChange = { purchasePrice = it; purchasePriceError = "" },
                                error         = purchasePriceError,
                                placeholder   = "0.00",
                                isNumber      = true,
                                trailingText  = "DA"
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Stock minimum ──
                    FormField(
                        label         = stringResource(R.string.products_label_min_stock),
                        value         = minStock,
                        // A threshold in the product's unit: half a carton or 1.250 kg, whole pieces.
                        // Read with ',' or '.'; anything else used to be dropped for a silent 10.
                        onValueChange = { minStock = Quantity.sanitizeInput(it, Quantity.allowsFractions(unitType)) },
                        placeholder   = "0",
                        isDecimal     = Quantity.allowsFractions(unitType),
                        isNumber      = true,
                        imeAction     = ImeAction.Done,
                    )
                    Spacer(Modifier.height(16.dp))

                    // ── Stock & conditionnement ──
                    Card(
                        modifier  = Modifier.fillMaxWidth(),
                        shape     = DsShapes.large,
                        colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
                        elevation = CardDefaults.cardElevation(0.dp),
                        border    = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.products_form_stock_packaging), fontWeight = FontWeight.SemiBold, fontSize = DsTextSize.body, color = DsColors.PrimaryDark)
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.products_form_storage_unit), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ProductUnit.ALL.forEach { unit ->
                                    val active = unitType == unit
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(DsShapes.medium)
                                            .background(if (active) DsColors.PrimaryDark else DsColors.Surface)
                                            .border(1.dp, if (active) DsColors.PrimaryDark else DsColors.Border, DsShapes.medium)
                                            .clickable { unitType = unit }
                                            .padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                if (unit == ProductUnit.KG) Icons.Default.Scale else Icons.Default.Inventory2,
                                                contentDescription = null,
                                                tint     = if (active) Color.White else DsColors.TextSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                ProductUnit.label(unit),
                                                fontSize   = DsTextSize.body,
                                                fontWeight = FontWeight.Medium,
                                                color      = if (active) Color.White else DsColors.TextPrimary
                                            )
                                        }
                                    }
                                }
                            }
                            // ── Unités par colis ──
                            //
                            // Only for `pièce` products, which is the only case where it means
                            // anything: a carton product is counted in cartons, so "how many units
                            // in one" has no bearing on how it is bought, stocked or sold. The
                            // purchase form draws the same conclusion — its "Nb colis × Unités/colis"
                            // editor appears for `pièce` only — and so does the receipt column.
                            if (unitType == "pièce") {
                                Spacer(Modifier.height(12.dp))
                                FormField(
                                    label         = stringResource(R.string.products_form_units_per_pack),
                                    value         = packSize,
                                    onValueChange = { raw -> packSize = raw.filter { it.isDigit() } },
                                    placeholder   = stringResource(R.string.products_form_pack_example),
                                    isNumber      = true,
                                    imeAction     = ImeAction.Done,
                                    trailingText  = stringResource(R.string.products_form_pieces)
                                )
                                Spacer(Modifier.height(6.dp))
                            }

                            if ((packages.toIntOrNull() ?: 0) > 0 && (packSize.toIntOrNull() ?: 0) > 0) {
                                Spacer(Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(DsShapes.medium)
                                        .background(DsColors.PrimaryLight)
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        modifier              = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment     = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            stringResource(if (unitType == "pièce") R.string.products_form_total_units else R.string.products_form_packs_in_stock),
                                            fontSize = DsTextSize.caption, color = DsColors.Primary
                                        )
                                        Text(
                                            quantityText(computedStock.toDouble(), unitType).asString(),
                                            fontSize = DsTextSize.headline, fontWeight = FontWeight.ExtraBold, color = DsColors.Primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }

                1 -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // ── Photo ──
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(DsShapes.large)
                            .background(DsColors.Surface)
                            .border(1.dp, DsColors.Border, DsShapes.large)
                            .clickable { photoPicker.choose() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (imageBase64 != null) {
                            EntityImage(
                                ref                = imageBase64,
                                contentDescription = null,
                                modifier           = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { rotationZ = imageRotation }
                            ) {}
                            Row(
                                modifier              = Modifier.align(Alignment.BottomEnd).padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(DsShapes.small)
                                        .background(Color.Black.copy(alpha = 0.5f))
                                        .clickable { imageRotation = (imageRotation + 90f) % 360f }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.RotateRight, contentDescription = null,
                                        tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(DsShapes.small)
                                        .background(Color.Black.copy(alpha = 0.5f))
                                        .clickable { photoPicker.choose() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text(stringResource(R.string.common_action_change), fontSize = DsTextSize.caption, color = Color.White) }
                            }
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(stringResource(R.string.common_photo_add), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // ── Catégorie ──
                    Text(stringResource(R.string.common_label_category), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded         = categoryExpanded,
                            onExpandedChange = { categoryExpanded = it },
                            modifier         = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value         = categories.find { it.id == selectedCategoryId }?.name ?: stringResource(R.string.products_no_category),
                                onValueChange = {},
                                readOnly      = true,
                                trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                                modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                                shape         = DsShapes.medium,
                                colors        = dsTextFieldColors(
                                    unfocusedBorderColor = DsColors.Border,
                                    focusedBorderColor   = DsColors.Primary
                                )
                            )
                            ExposedDropdownMenu(
                                expanded         = categoryExpanded,
                                onDismissRequest = { categoryExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.products_no_category), color = DsColors.TextSecondary) },
                                    onClick = { selectedCategoryId = null; categoryExpanded = false }
                                )
                                categories.forEach { category ->
                                    DropdownMenuItem(
                                        text    = { Text(category.name) },
                                        onClick = { selectedCategoryId = category.id; categoryExpanded = false }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick  = { showAddCategoryDialog = true },
                            modifier = Modifier.height(56.dp),
                            shape    = DsShapes.medium,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = androidx.compose.ui.graphics.Color.White)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Sous-catégorie ──
                    val sousCategorieEnabled = selectedCategoryId != null
                    Text(
                        stringResource(R.string.products_label_subcategory),
                        fontSize = DsTextSize.bodySmall,
                        color    = if (sousCategorieEnabled) DsColors.TextSecondary else DsColors.TextSecondary.copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded         = sousCategorieEnabled && sousCategorieExpanded,
                            onExpandedChange = { if (sousCategorieEnabled) sousCategorieExpanded = it },
                            modifier         = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value         = sousCategories.find { it.id == selectedSousCategorieId }?.name ?: stringResource(R.string.products_no_subcategory),
                                onValueChange = {},
                                readOnly      = true,
                                enabled       = sousCategorieEnabled,
                                trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = sousCategorieExpanded) },
                                modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                                shape         = DsShapes.medium,
                                colors        = dsTextFieldColors(
                                    unfocusedBorderColor = DsColors.Border,
                                    focusedBorderColor   = DsColors.Primary,
                                    disabledBorderColor  = DsColors.Border.copy(alpha = 0.5f),
                                    disabledTextColor    = DsColors.TextSecondary.copy(alpha = 0.5f)
                                )
                            )
                            ExposedDropdownMenu(
                                expanded         = sousCategorieExpanded,
                                onDismissRequest = { sousCategorieExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.products_no_subcategory), color = DsColors.TextSecondary) },
                                    onClick = { selectedSousCategorieId = null; sousCategorieExpanded = false }
                                )
                                sousCategories.filter { it.category_id == selectedCategoryId }.forEach { sousCategorie ->
                                    DropdownMenuItem(
                                        text    = { Text(sousCategorie.name) },
                                        onClick = { selectedSousCategorieId = sousCategorie.id; sousCategorieExpanded = false }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick  = { showAddSousCategorieDialog = true },
                            enabled  = sousCategorieEnabled,
                            modifier = Modifier.height(56.dp),
                            shape    = DsShapes.medium,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = androidx.compose.ui.graphics.Color.White)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Marque ──
                    Text(stringResource(R.string.common_label_brand), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        ExposedDropdownMenuBox(
                            expanded         = marqueExpanded,
                            onExpandedChange = { marqueExpanded = it },
                            modifier         = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value         = marques.find { it.id == selectedMarqueId }?.name ?: stringResource(R.string.products_no_brand),
                                onValueChange = {},
                                readOnly      = true,
                                trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = marqueExpanded) },
                                modifier      = Modifier.fillMaxWidth().menuAnchor().fieldTouchBounds(),
                                shape         = DsShapes.medium,
                                colors        = dsTextFieldColors(
                                    unfocusedBorderColor = DsColors.Border,
                                    focusedBorderColor   = DsColors.Primary
                                )
                            )
                            ExposedDropdownMenu(
                                expanded         = marqueExpanded,
                                onDismissRequest = { marqueExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text    = { Text(stringResource(R.string.products_no_brand), color = DsColors.TextSecondary) },
                                    onClick = { selectedMarqueId = null; marqueExpanded = false }
                                )
                                marques.forEach { marque ->
                                    DropdownMenuItem(
                                        text    = { Text(marque.name) },
                                        onClick = { selectedMarqueId = marque.id; marqueExpanded = false }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick  = { showAddMarqueDialog = true },
                            modifier = Modifier.height(56.dp),
                            shape    = DsShapes.medium,
                            colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark, contentColor = androidx.compose.ui.graphics.Color.White)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ── Date d'expiration ──
                    Card(
                        modifier  = Modifier.fillMaxWidth(),
                        shape     = DsShapes.large,
                        colors    = CardDefaults.cardColors(containerColor = DsColors.Surface),
                        elevation = CardDefaults.cardElevation(0.dp),
                        border    = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier              = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment     = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(stringResource(R.string.common_label_expiry_date), fontWeight = FontWeight.SemiBold, fontSize = DsTextSize.body, color = DsColors.PrimaryDark)
                                    Text(stringResource(R.string.products_form_has_expiry_hint), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                                }
                                Switch(
                                    checked         = hasExpiry,
                                    onCheckedChange = { hasExpiry = it },
                                    colors          = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DsColors.Primary)
                                )
                            }
                            if (hasExpiry) {
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick  = { showDatePicker = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape    = DsShapes.medium,
                                    colors   = ButtonDefaults.outlinedButtonColors(contentColor = DsColors.Primary),
                                    border   = androidx.compose.foundation.BorderStroke(1.dp, DsColors.Border)
                                ) {
                                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (expiryDate.isEmpty()) stringResource(R.string.common_choose_date) else com.distrigo.app.core.format.AppDates.shownIsoDay(expiryDate), fontSize = DsTextSize.body)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
            }
            }
        }

        // ── Save (persistent, visible on both tabs) ──
        Column(modifier = Modifier.padding(16.dp)) {
            Button(
                onClick  = { save() },
                enabled  = !isSaving,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape    = DsShapes.large,
                colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
            ) {
                if (isSaving) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Save, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (isEdit) R.string.products_form_save else R.string.products_form_add),
                        fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold, color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
fun FormField(
    label         : String,
    value         : String,
    onValueChange : (String) -> Unit,
    error         : String = "",
    placeholder   : String = "",
    isNumber      : Boolean = false,
    /** A quantity with decimals: the decimal keyboard, whose key types ',' in French. */
    isDecimal     : Boolean = false,
    imeAction     : ImeAction = ImeAction.Next,
    onNext        : (() -> Unit)? = null,
    leadingIcon   : androidx.compose.ui.graphics.vector.ImageVector? = null,
    trailingText  : String? = null,
) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Column {
        Text(label, fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = 4.dp))
        OutlinedTextField(
            value           = value,
            // A number field keeps 0–9, an Arabic keyboard's digits included (westernNumber)
            onValueChange   = { onValueChange(if (isNumber || isDecimal) westernNumber(it) else it) },
            placeholder     = { Text(placeholder, fontSize = DsTextSize.body) },
            singleLine      = true,
            isError         = error.isNotEmpty(),
            modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
            shape           = DsShapes.medium,
            leadingIcon     = leadingIcon?.let { icon ->
                { Icon(icon, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(18.dp)) }
            },
            trailingIcon    = trailingText?.let { txt ->
                { Text(txt, fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, fontWeight = FontWeight.Medium) }
            },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = when {
                    isDecimal -> androidx.compose.ui.text.input.KeyboardType.Decimal
                    isNumber  -> androidx.compose.ui.text.input.KeyboardType.Number
                    else      -> androidx.compose.ui.text.input.KeyboardType.Text
                },
                imeAction    = imeAction
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onNext = { onNext?.invoke() ?: focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) },
                onDone = { focusManager.clearFocus() }
            ),
            colors = dsTextFieldColors(
                unfocusedBorderColor = DsColors.Border,
                focusedBorderColor   = DsColors.Primary,
                errorBorderColor     = DsColors.Danger
            )
        )
        if (error.isNotEmpty()) {
            Text(error, fontSize = DsTextSize.caption, color = DsColors.Danger, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
        }
    }
}
