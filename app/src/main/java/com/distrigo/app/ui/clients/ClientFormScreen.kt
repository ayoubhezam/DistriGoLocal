package com.distrigo.app.ui.clients

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.distrigo.app.ui.common.shownName
import com.distrigo.app.ui.designsystem.LocalLicense

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.lists.ClientPlacement
import com.distrigo.app.data.model.Client
import com.distrigo.app.ui.common.ImageCapture
import com.distrigo.app.ui.common.numberFieldInput
import kotlinx.coroutines.launch
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Map
import com.distrigo.app.data.geo.GeoRepository
import com.distrigo.app.ui.common.DsSelectorField
import com.distrigo.app.ui.common.SearchableSelectSheet
import com.distrigo.app.ui.common.QuartierPickerSheet
import com.distrigo.app.ui.common.SecteurPickerSheet
import com.distrigo.app.ui.common.EntityImage
import androidx.compose.foundation.border
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import androidx.compose.material3.LocalTextStyle
import com.distrigo.app.ui.common.phoneTextStyle
import com.distrigo.app.ui.common.fieldTouchBounds
/**
 * A new client's form, or an existing one's. Opened from a quartier, [placement] fills the wilaya, commune, secteur and
 * quartier and locks them (owner's prototype v5, 2026-10-24), and a banner says so.
 */
@Composable
fun ClientFormScreen(
    client       : Client? = null,
    placement    : ClientPlacement? = null,
    onBack       : () -> Unit,
    onSaved      : (Int) -> Unit,
    /** A new client saved, with its name; when set, instead of [onSaved]. */
    onAdded      : ((Int, String) -> Unit)? = null,
    viewModel    : ClientViewModel  = hiltViewModel()
) {
    val isEdit = client != null
    val context = LocalContext.current
    val imageScope = rememberCoroutineScope()

    var name         by remember { mutableStateOf(client?.name ?: "") }
    var phone        by remember { mutableStateOf(client?.phone ?: "") }
    var wilayaName   by remember { mutableStateOf(placement?.wilaya ?: client?.wilaya_name ?: "") }
    var communeName  by remember { mutableStateOf(placement?.commune ?: client?.commune_name ?: "") }
    var selectedWilayaCode by remember(wilayaName) {
        mutableStateOf(GeoRepository.findWilayaByFrName(wilayaName)?.wilayaCode)
    }
    var secteurId    by remember { mutableStateOf(placement?.secteurId?.toInt() ?: client?.secteur_id) }
    var secteurName  by remember { mutableStateOf(placement?.secteurName ?: client?.secteur_name ?: "") }
    var quartierId   by remember { mutableStateOf(placement?.quartierId ?: client?.quartier_id?.toLong()) }
    var quartierName by remember { mutableStateOf(placement?.quartierName ?: client?.quartier_name ?: "") }
    val locked = placement != null

    var showWilayaSheet  by remember { mutableStateOf(false) }
    var showCommuneSheet by remember { mutableStateOf(false) }
    var showSecteurSheet by remember { mutableStateOf(false) }
    var showQuartierSheet by remember { mutableStateOf(false) }

    val secteurs by viewModel.secteurs.collectAsStateWithLifecycle()
    val quartiers by viewModel.quartiers.collectAsStateWithLifecycle()
    LaunchedEffect(secteurId) { viewModel.loadQuartiers(secteurId) }
    // A quartier is inside its secteur: another place empties it
    val clearQuartier = { quartierId = null; quartierName = "" }

    LaunchedEffect(communeName) {
        if (communeName.isNotBlank()) viewModel.loadSecteurs(communeName)
    }

    LaunchedEffect(Unit) {
        if (!isEdit && !locked && wilayaName.isBlank()) {
            viewModel.getDefaultWilaya()?.let { defaultWilaya ->
                wilayaName         = defaultWilaya
                selectedWilayaCode = GeoRepository.findWilayaByFrName(defaultWilaya)?.wilayaCode
            }
        }
    }
    var address      by remember { mutableStateOf(client?.address ?: "") }
    var note         by remember { mutableStateOf(client?.note ?: "") }
    var customerType by remember { mutableStateOf(client?.customer_type ?: "retail") }
    var imageBase64  by remember { mutableStateOf<String?>(client?.image_uri) }
    var latitudeStr  by remember { mutableStateOf(client?.latitude?.toString() ?: "") }
    var longitudeStr by remember { mutableStateOf(client?.longitude?.toString() ?: "") }
    var isLocating by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf("") }
    var nameError by remember { mutableStateOf("") }
    var isSaving  by remember { mutableStateOf(false) }
    var showLocationPicker by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            imageScope.launch {
                val encoded = ImageCapture.captureToStore(context, it)
                if (encoded != null) imageBase64 = encoded
                else Toast.makeText(context, context.getString(R.string.common_photo_unreadable), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val fusedLocationClient = remember { LocationServices.getFusedLocationProviderClient(context) }




    // A blocked write explains itself instead (docs/license_l5_enforcement.md §2)
    val license = LocalLicense.current

    fun save() {
        if (name.isBlank()) {
            nameError = context.getString(R.string.products_form_name_required)
            return
        }
        nameError = ""
        isSaving  = true

        val data = mapOf(
            "name"          to name.trim(),
            "phone"         to phone.trim().ifEmpty { null },
            "wilaya_name"   to wilayaName.trim().ifEmpty { null },
            "commune_name"  to communeName.trim().ifEmpty { null },
            "secteur_id"    to secteurId,
            "secteur_name"  to secteurName.trim().ifEmpty { null },
            "address"       to address.trim().ifEmpty { null },
            "note"          to note.trim().ifEmpty { null },
            "customer_type" to customerType,
            "image_uri"     to imageBase64,
            "latitude"      to latitudeStr.trim().toDoubleOrNull(),
            "longitude"     to longitudeStr.trim().toDoubleOrNull(),
            // Read back from the quartier itself on save; null takes the client out of any
            "quartier_id"   to quartierId
        )
        val failed: (String) -> Unit = { message ->
            isSaving = false
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }

        if (isEdit) {
            viewModel.updateClient(
                id        = client!!.id,
                client    = data,
                onSuccess = { onSaved(client.id) },
                onError   = failed
            )
        } else {
            viewModel.addClient(
                client    = data,
                onSuccess = { result ->
                    val newId = (result["id"] as? Double)?.toInt() ?: 0
                    onAdded?.invoke(newId, name.trim()) ?: onSaved(newId)
                },
                onError   = failed
            )
        }
    }

    BackHandler { onBack() }

    //اضافة جديدة
    if (showLocationPicker) {
        ClientLocationPickerScreen(
            initialLatitude  = latitudeStr.toDoubleOrNull(),
            initialLongitude = longitudeStr.toDoubleOrNull(),
            onBack = { showLocationPicker = false },
            onLocationSelected = { lat, lng ->
                latitudeStr  = lat.toString()
                longitudeStr = lng.toString()
                showLocationPicker = false
            }
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        DsTopAppBar(
            title   = stringResource(if (isEdit) R.string.clients_edit else R.string.common_new_client),
            leading = DsTopBarLeading.Back(onBack)
        )

        // The screen-wide inset moved off the root so the bar can run edge to edge; the
        // scrolling body carries it instead.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(DsSpacing.lg)
        ) {

            Spacer(Modifier.height(DsSpacing.md))

            placement?.let {
                PlacementBanner(it.quartierName)
                Spacer(Modifier.height(DsSpacing.md))
            }

            // ── Photo ──
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(DsShapes.large)
                    .background(DsColors.Surface)
                    .border(1.dp, DsColors.Border, DsShapes.large)
                    .clickable { imagePicker.launch("image/*") },
                contentAlignment = Alignment.Center
            ) {
                EntityImage(
                    ref                = imageBase64,
                    contentDescription = null,
                    modifier           = Modifier.fillMaxSize()
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint     = DsColors.Primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.height(DsSpacing.xs))
                        Text(stringResource(R.string.common_photo_add), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(DsSpacing.md))

            // ── Type de client ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DsShapes.medium)
                    .background(DsColors.SurfaceSunken)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                listOf(
                    "retail"     to stringResource(R.string.common_client_type_retail),
                    "wholesale"  to stringResource(R.string.common_client_type_wholesale),
                    "business"   to stringResource(R.string.common_client_type_business)
                ).forEach { (value, label) ->
                    val active = customerType == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(DsShapes.small)
                            .background(if (active) DsColors.PrimaryDark else Color.Transparent)
                            .clickable { customerType = value }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize   = DsTextSize.bodySmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color      = if (active) Color.White else DsColors.TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(DsSpacing.md))

            // ── Nom ──
            DsFormField(
                label         = stringResource(R.string.clients_form_name),
                value         = name,
                onValueChange = { name = it; nameError = "" },
                error         = nameError,
                placeholder   = stringResource(R.string.clients_form_name_example)
            )

            Spacer(Modifier.height(DsSpacing.md))

            // ── Téléphone ──
            DsFormField(
                label         = stringResource(R.string.common_label_phone),
                value         = phone,
                onValueChange = { phone = it },
                placeholder   = "0555 12 34 56",
                keyboardType  = KeyboardType.Phone
            )

            Spacer(Modifier.height(DsSpacing.md))

    // ── Wilaya + Commune ──
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                Box(modifier = Modifier.weight(1f)) {
                    DsSelectorField(
                        label       = stringResource(R.string.common_label_wilaya),
                        value       = com.distrigo.app.ui.common.wilayaShownName(wilayaName).orEmpty(),
                        placeholder = stringResource(if (locked) R.string.clients_not_set_f else R.string.common_select_wilaya),
                        locked      = locked,
                        onClick     = { showWilayaSheet = true }
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    DsSelectorField(
                        label       = stringResource(R.string.common_label_commune),
                        value       = com.distrigo.app.ui.common.communeShownName(wilayaName, communeName).orEmpty(),
                        placeholder = stringResource(R.string.common_select_commune),
                        locked      = locked,
                        onClick     = { if (selectedWilayaCode != null) showCommuneSheet = true }
                    )
                }
            }

            Spacer(Modifier.height(DsSpacing.md))

            // ── Secteur (optionnel) ──
            Column {
                Text(
                    stringResource(R.string.clients_form_secteur_optional),
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.TextPrimary
                )
                Spacer(Modifier.height(2.dp))
                DsSelectorField(
                    label       = null,
                    value       = secteurName,
                    placeholder = stringResource(R.string.clients_form_select_secteur),
                    locked      = locked,
                    onClick     = { if (communeName.isNotBlank()) showSecteurSheet = true }
                )
            }

            // ── Quartier (optionnel): once a secteur is chosen; filled and locked from a quartier ──
            if (secteurId != null) {
                Spacer(Modifier.height(DsSpacing.md))
                Column {
                    Text(
                        stringResource(R.string.clients_form_quartier_optional),
                        fontSize   = DsTextSize.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color      = DsColors.TextPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    DsSelectorField(
                        label       = null,
                        value       = quartierName,
                        placeholder = stringResource(R.string.clients_form_select_quartier),
                        locked      = locked,
                        onClick     = { showQuartierSheet = true }
                    )
                }
            }

            Spacer(Modifier.height(DsSpacing.md))
            // ── Adresse ──
            DsFormField(
                label         = stringResource(R.string.clients_address),
                value         = address,
                onValueChange = { address = it },
                placeholder   = stringResource(R.string.clients_form_address_full),
                minLines      = 2,
                maxLines      = 2
            )

            Spacer(Modifier.height(DsSpacing.md))

            // ── Localisation (pour navigation GPS) ──
            Text(
                stringResource(R.string.clients_form_location_optional),
                fontSize   = DsTextSize.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color      = DsColors.TextSecondary
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                Box(modifier = Modifier.weight(1f)) {
                    DsFormField(
                        label         = stringResource(R.string.clients_form_latitude),
                        value         = latitudeStr,
                        onValueChange = { latitudeStr = it.filter { c -> c.isDigit() || c == '.' || c == '-' } },
                        placeholder   = stringResource(R.string.clients_form_example, "36.7538"),
                        keyboardType  = KeyboardType.Number
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    DsFormField(
                        label         = stringResource(R.string.clients_form_longitude),
                        value         = longitudeStr,
                        onValueChange = { longitudeStr = it.filter { c -> c.isDigit() || c == '.' || c == '-' } },
                        placeholder   = stringResource(R.string.clients_form_example, "3.0588"),
                        keyboardType  = KeyboardType.Number
                    )
                }
            }
            Spacer(Modifier.height(DsSpacing.sm))


            Spacer(Modifier.height(DsSpacing.xs))

            OutlinedButton(
                onClick  = { showLocationPicker = true },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape    = DsShapes.medium
            ) {
                Icon(Icons.Default.Map, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.common_pick_on_map), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.Primary)
            }

            if (locationError.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(locationError, fontSize = DsTextSize.caption, color = DsColors.Danger)
            }



            // ── Note ──
            DsFormField(
                label         = stringResource(R.string.common_label_note_optional),
                value         = note,
                onValueChange = { note = it },
                placeholder   = stringResource(R.string.clients_form_note_hint),
                minLines      = 2,
                maxLines      = 3,
                imeAction     = ImeAction.Done
            )

            Spacer(Modifier.height(DsSpacing.xxl))

            // ── Enregistrer ──
            Button(
                onClick  = { license.runOrExplain { save() } },
                enabled  = !isSaving,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape    = DsShapes.medium,
                colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
            ) {
                if (isSaving) {
                    CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
                } else {
                    Text(
                        stringResource(if (isEdit) R.string.products_form_save else R.string.clients_form_add),
                        fontSize   = DsTextSize.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color      = Color.White
                    )
                }
            }

            Spacer(Modifier.height(DsSpacing.lg))
        }

        //ayoub
        if (showWilayaSheet) {
            SearchableSelectSheet(
                title      = stringResource(R.string.common_select_wilaya),
                items      = GeoRepository.getWilayas(),
                itemLabel  = { "${it.wilayaCode}-${it.shownName()}" },
                onDismiss  = { showWilayaSheet = false },
                onSelect   = { wilaya ->
                    wilayaName         = wilaya.nameFr
                    selectedWilayaCode = wilaya.wilayaCode
                    communeName        = ""
                    secteurId          = null
                    secteurName        = ""
                    clearQuartier()
                }
            )
        }

        if (showCommuneSheet && selectedWilayaCode != null) {
            val sortedCommunes = remember(selectedWilayaCode) {
                GeoRepository.getCommunes(selectedWilayaCode!!).sortedBy { it.id }
            }
            SearchableSelectSheet(
                title      = stringResource(R.string.common_select_commune),
                items      = sortedCommunes.mapIndexed { index, commune -> (index + 1) to commune },
                itemLabel  = { (num, commune) -> "${num.toString().padStart(2, '0')}-${commune.shownName()}" },
                onDismiss  = { showCommuneSheet = false },
                onSelect   = { (_, commune) ->
                    communeName = commune.nameFr
                    secteurId   = null
                    secteurName = ""
                    clearQuartier()
                }
            )
        }

        if (showQuartierSheet) {
            QuartierPickerSheet(
                quartiers  = quartiers,
                selectedId = quartierId,
                onDismiss  = { showQuartierSheet = false },
                onSelect   = { quartier ->
                    quartierId   = quartier?.id
                    quartierName = quartier?.name.orEmpty()
                }
            )
        }

        if (showSecteurSheet) {
            SecteurPickerSheet(
                communeName = communeName,
                wilayaName  = wilayaName,
                secteurs    = secteurs,
                onDismiss   = { showSecteurSheet = false },
                onSelect    = { secteur ->
                    if (secteur.id != secteurId) clearQuartier()
                    secteurId   = secteur.id
                    secteurName = secteur.nom
                },
                onAddNew    = { nom ->
                    viewModel.createSecteur(
                        nom         = nom,
                        communeName = communeName,
                        wilayaName  = wilayaName.ifEmpty { null },
                        onSuccess   = { secteur ->
                            clearQuartier()
                            secteurId   = secteur.id
                            secteurName = secteur.nom
                        },
                        onError     = { }
                    )
                }
            )
        }
    }
}

/** « Secteur et quartier présélectionnés depuis « X ». », in the info blue of the prototype. */
@Composable
private fun PlacementBanner(quartierName: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(DsColors.PrimaryLight)
            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(DsSpacing.sm))
        Text(
            stringResource(R.string.clients_form_preselected, quartierName),
            fontSize = DsTextSize.body,
            color    = DsColors.PrimaryDark
        )
    }
}

@Composable
private fun DsFormField(
    label         : String,
    value         : String,
    onValueChange : (String) -> Unit,
    error         : String = "",
    placeholder   : String = "",
    keyboardType  : KeyboardType = KeyboardType.Text,
    minLines      : Int = 1,
    maxLines      : Int = 1,
    imeAction     : ImeAction = ImeAction.Next
) {
    Column {
        Text(
            label,
            fontSize = DsTextSize.bodySmall,
            color    = DsColors.TextSecondary,
            modifier = Modifier.padding(bottom = DsSpacing.xs)
        )
        OutlinedTextField(
            value           = value,
            onValueChange   = { onValueChange(numberFieldInput(it, keyboardType)) },
            placeholder     = {
                if (keyboardType == KeyboardType.Phone) Text(placeholder, style = phoneTextStyle(), fontSize = DsTextSize.body, modifier = Modifier.fillMaxWidth())
                else Text(placeholder, fontSize = DsTextSize.body)
            },
            textStyle       = if (keyboardType == KeyboardType.Phone) phoneTextStyle() else LocalTextStyle.current,
            singleLine      = minLines == 1 && maxLines == 1,
            minLines        = minLines,
            maxLines        = maxLines,
            isError         = error.isNotEmpty(),
            modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
            shape           = DsShapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            colors = dsTextFieldColors(
                unfocusedBorderColor = DsColors.Border,
                focusedBorderColor   = DsColors.Primary,
                errorBorderColor     = DsColors.Danger
            )
        )
        if (error.isNotEmpty()) {
            Text(
                error,
                fontSize = DsTextSize.caption,
                color    = DsColors.Danger,
                modifier = Modifier.padding(start = DsSpacing.xs, top = 2.dp)
            )
        }
    }
}