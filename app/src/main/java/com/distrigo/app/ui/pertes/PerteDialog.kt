package com.distrigo.app.ui.pertes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.border
import com.distrigo.app.data.model.PerteType
import com.distrigo.app.data.model.Quantity
import com.distrigo.app.ui.common.formatQty
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.BuiltInNames
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import com.distrigo.app.core.text.UiText
import com.distrigo.app.ui.common.fieldTouchBounds

/**
 * Why a quantity cannot be recorded as lost, or null when it can: nothing, or more than [cap] — the
 * dépôt stock under strict stock ("Autoriser le stock négatif" off), or what the camion holds. A null [cap] is no limit.
 */
fun perteQuantityError(quantity: Double?, cap: Double?, unit: String, source: String = PerteSource.DEPOT): String? = when {
    quantity == null || quantity <= 0 -> com.distrigo.app.core.text.AppStrings.write(UiText.Res(R.string.common_invalid_quantity))
    cap != null && Quantity.exceeds(quantity, cap) -> com.distrigo.app.core.text.AppStrings.write(
        UiText.Res(
            if (source == PerteSource.CAMION) R.string.pertes_stock_short_camion else R.string.pertes_stock_short,
            com.distrigo.app.core.text.AppStrings.write(quantityText(cap, unit))
        )
    )
    else -> null
}

/**
 * A product's loss, in a dialog centred on the screen: the type of perte, where it was lost — the dépôt or the camion
 * (STK-03) — the stock it is taken from there (read-only), and the quantity lost. [capFor] is the most it may take at a
 * place — the dépôt stock when negative stock is not allowed, what the camion holds — and "Enregistrer" stays off past
 * it, saying why. The place starts at the dépôt, or [initialSource]; picking [transportTypeId] moves it to the camion.
 */
@Composable
fun PerteDialog(
    productName : String,
    unit        : String,
    depotStock  : Double,
    camionStock : Double,
    capFor      : (source: String) -> Double?,
    types       : List<PerteType>,
    initialType : Int?,
    initialQty  : Double?,
    initialMotif: String? = null,
    initialSource: String? = null,
    /** « Perdus pendant le transport »: chosen, the loss is in the camion. */
    transportTypeId: Int? = null,
    isSaving    : Boolean = false,
    error       : String = "",
    onSave      : (typeId: Int, quantity: Double, motif: String?, source: String) -> Unit,
    /** Creates a type named so; its callback gets the new type, or why not. */
    onAddType   : (name: String, onDone: (PerteType?, String?) -> Unit) -> Unit,
    onDismiss   : () -> Unit,
) {
    var typeId by remember { mutableStateOf(initialType ?: types.firstOrNull()?.id) }
    var source by remember { mutableStateOf(initialSource ?: if (initialType != null && initialType == transportTypeId) PerteSource.CAMION else PerteSource.DEPOT) }
    // A type picked: the transport one is a loss in the camion; the place stays the user's to change after
    val pickType = { id: Int -> typeId = id; if (id == transportTypeId) source = PerteSource.CAMION }
    var text by remember { mutableStateOf(initialQty?.let { formatQty(it) } ?: "") }
    var motif by remember { mutableStateOf(initialMotif ?: "") }
    var typeMenu by remember { mutableStateOf(false) }
    // "+ Nouveau type": the type field turns into a name field until it is added or cancelled.
    var newType by remember { mutableStateOf<String?>(null) }
    var newTypeError by remember { mutableStateOf("") }
    var addingType by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // A new line opens on the quantity, keyboard up. The dialog's window is not there on the first
    // frame — focus asked for then is taken without raising the keyboard — so wait for it.
    LaunchedEffect(Unit) {
        if (initialQty == null) {
            kotlinx.coroutines.delay(150)
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    val quantity = Quantity.parse(text)
    val stock = if (source == PerteSource.CAMION) camionStock else depotStock
    val problem = if (text.isBlank()) null else perteQuantityError(quantity, capFor(source), unit, source)
    val type = types.find { it.id == typeId }

    Dialog(onDismissRequest = { if (!isSaving) onDismiss() }) {
        Column(
            Modifier.fillMaxWidth().clip(DsShapes.large).background(DsColors.Surface).padding(DsSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(DsShapes.medium).background(DsColors.DangerLight),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.RemoveShoppingCart, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(DsSpacing.sm))
                Text(productName, fontSize = DsTextSize.title, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
            }

            // The type, as a dropdown — or, after "+ Nouveau type", the new type's name.
            val typing = newType
            if (typing != null) {
                OutlinedTextField(
                    value = typing,
                    onValueChange = { newType = it; newTypeError = "" },
                    label = { Text(stringResource(R.string.pertes_new_type_label)) },
                    singleLine = true,
                    isError = newTypeError.isNotEmpty(),
                    supportingText = if (newTypeError.isNotEmpty()) ({ Text(newTypeError) }) else null,
                    shape = DsShapes.medium,
                    colors = dsTextFieldColors(unfocusedBorderColor = DsColors.Border, focusedBorderColor = DsColors.Primary),
                    modifier = Modifier.fillMaxWidth().fieldTouchBounds()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    OutlinedButton(
                        onClick = { newType = null; newTypeError = "" }, enabled = !addingType,
                        modifier = Modifier.weight(1f), shape = DsShapes.medium
                    ) { Text(stringResource(R.string.common_action_cancel)) }
                    Button(
                        onClick = {
                            addingType = true
                            onAddType(typing) { created, failure ->
                                addingType = false
                                if (created != null) { pickType(created.id); newType = null } else newTypeError = failure ?: ""
                            }
                        },
                        enabled = !addingType && typing.isNotBlank(),
                        modifier = Modifier.weight(1f), shape = DsShapes.medium,
                        colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                    ) { Text(stringResource(R.string.pertes_add_type), fontWeight = FontWeight.SemiBold) }
                }
            } else Box {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.medium)
                        .border(1.dp, DsColors.Border, DsShapes.medium)
                        .clickable(role = Role.DropdownList) { typeMenu = true }
                        .padding(horizontal = DsSpacing.md, vertical = DsSpacing.sm)
                ) {
                    Text(stringResource(R.string.pertes_type), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(type?.name?.let { BuiltInNames.perteType(it) } ?: stringResource(R.string.pertes_choose), fontSize = DsTextSize.body, fontWeight = FontWeight.Medium,
                            color = if (type != null) DsColors.TextPrimary else DsColors.TextTertiary, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = DsColors.TextSecondary)
                    }
                }
                DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }, modifier = Modifier.background(DsColors.Surface)) {
                    types.forEach { t ->
                        DropdownMenuItem(
                            text = { Text(BuiltInNames.perteType(t.name), fontWeight = if (t.id == typeId) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (t.id == typeId) DsColors.Primary else DsColors.TextPrimary) },
                            onClick = { pickType(t.id); typeMenu = false }
                        )
                    }
                    HorizontalDivider(color = DsColors.Border)
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pertes_new_type), color = DsColors.Primary, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = DsColors.Primary) },
                        onClick = { typeMenu = false; newType = ""; newTypeError = "" }
                    )
                }
            }

            PertePlaceField(source = source, enabled = !isSaving, onChange = { source = it })

            Row(
                Modifier.fillMaxWidth().clip(DsShapes.medium).background(DsColors.SurfaceMuted).padding(DsSpacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(if (source == PerteSource.CAMION) R.string.pertes_qty_system_camion else R.string.pertes_qty_system_depot),
                    fontSize = DsTextSize.body, color = DsColors.TextSecondary, modifier = Modifier.weight(1f)
                )
                Text(quantityText(stock, unit).asString(), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold,
                    color = if (stock < 0) DsColors.Danger else DsColors.TextPrimary)
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = Quantity.sanitizeInput(it, Quantity.allowsFractions(unit)) },
                label = { Text(stringResource(R.string.pertes_qty_lost)) },
                suffix = { Text(com.distrigo.app.ui.common.unitWordText(1.0, unit).asString()) },
                singleLine = true,
                isError = problem != null || error.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = DsShapes.medium,
                colors = dsTextFieldColors(unfocusedBorderColor = DsColors.Border, focusedBorderColor = DsColors.Primary),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).fieldTouchBounds()
            )
            OutlinedTextField(
                value = motif,
                onValueChange = { motif = it },
                label = { Text(stringResource(R.string.pertes_motif_optional)) },
                singleLine = true,
                shape = DsShapes.medium,
                colors = dsTextFieldColors(unfocusedBorderColor = DsColors.Border, focusedBorderColor = DsColors.Primary),
                modifier = Modifier.fillMaxWidth().fieldTouchBounds()
            )
            val shown = problem ?: error
            if (shown.isNotEmpty()) Text(shown, fontSize = DsTextSize.bodySmall, color = DsColors.Danger)

            Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                OutlinedButton(onClick = onDismiss, enabled = !isSaving, modifier = Modifier.weight(1f).height(48.dp), shape = DsShapes.medium) {
                    Text(stringResource(R.string.common_action_cancel))
                }
                Button(
                    onClick = { val t = typeId; if (t != null && quantity != null) onSave(t, quantity, motif.trim().takeIf { it.isNotEmpty() }, source) },
                    enabled = !isSaving && newType == null && typeId != null && text.isNotBlank() && problem == null,
                    modifier = Modifier.weight(1f).height(48.dp), shape = DsShapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                ) {
                    if (isSaving) CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp))
                    else Text(stringResource(R.string.common_action_save), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Where the loss happened (STK-03): the dépôt or the camion, as two boxes side by side. */
@Composable
private fun PertePlaceField(source: String, enabled: Boolean, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.xs)) {
        Text(stringResource(R.string.pertes_place), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
            listOf(PerteSource.DEPOT to R.string.common_source_depot, PerteSource.CAMION to R.string.common_source_truck).forEach { (place, label) ->
                val chosen = place == source
                Box(
                    Modifier
                        .weight(1f)
                        .clip(DsShapes.medium)
                        .background(if (chosen) DsColors.PrimaryLight else DsColors.Surface)
                        .border(if (chosen) 1.5.dp else 1.dp, if (chosen) DsColors.Primary else DsColors.Border, DsShapes.medium)
                        .clickable(enabled = enabled, role = Role.RadioButton) { onChange(place) }
                        .padding(vertical = DsSpacing.sm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(label), fontSize = DsTextSize.body,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (chosen) DsColors.Primary else DsColors.TextPrimary
                    )
                }
            }
        }
    }
}
