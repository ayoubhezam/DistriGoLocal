package com.distrigo.app.ui.common

import com.distrigo.app.data.model.Quantity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import java.util.Locale
import com.distrigo.app.ui.format.LocalMoneyFormatter
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
/**
 * Shared "Ma sélection" cart-item card, used identically by Achat, Vente (Dépôt)
 * and Vente (Tournée). See docs/design/distrigo_ma_selection_unifiee.html for the
 * approved visual/interaction reference this file implements.
 */

@Composable
fun SelectionCartCard(
    avatarIcon: ImageVector,
    title: String,
    metaLine: String,
    totalPriceLabel: String,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    isDanger: Boolean = false,
    /** The line total's colour when nothing is wrong; the purchase workflow gives it the navy. */
    priceColor: Color = DsColors.Primary,
    /** The product's photo, shown in the tile when it has one; the icon otherwise. */
    imageRef: String? = null,
    /** A gray tile and icon, as the product lists draw them, instead of the blue ones. */
    neutralAvatar: Boolean = false,
    statusLine: @Composable () -> Unit,
    expandedContent: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = when {
        isDanger   -> DsColors.Danger
        isExpanded -> DsColors.Primary
        else       -> DsColors.Border
    }
    val containerColor = if (isDanger) DsColors.DangerLight else DsColors.Surface
    val avatarBg        = when {
        isDanger      -> DsColors.DangerSoft
        neutralAvatar -> DsColors.SurfaceSunken
        else          -> DsColors.PrimaryLight
    }
    val avatarTint       = when {
        isDanger      -> DsColors.Danger
        neutralAvatar -> DsColors.TextSecondary
        else          -> DsColors.Primary
    }
    val lineColor        = if (isDanger) DsColors.Danger else priceColor
    val chevronRotation by animateFloatAsState(if (isExpanded) 180f else 0f, label = "chevronRotation")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(DsShapes.large)
            .background(containerColor)
            .border(1.5.dp, borderColor, DsShapes.large)
    ) {
        // ── Header (always visible, whole row tappable) ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier         = Modifier.size(38.dp).clip(DsShapes.medium).background(avatarBg),
                contentAlignment = Alignment.Center
            ) {
                EntityImage(ref = imageRef, contentDescription = null, modifier = Modifier.fillMaxSize()) {
                    Icon(avatarIcon, contentDescription = null, tint = avatarTint, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(DsSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontSize   = DsTextSize.body,
                    fontWeight = FontWeight.SemiBold,
                    color      = DsColors.TextPrimary,
                    maxLines   = 1,
                    overflow   = TextOverflow.Ellipsis
                )
                Text(
                    metaLine,
                    fontSize = DsTextSize.caption,
                    color    = DsColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(DsSpacing.sm))
            Text(totalPriceLabel, fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = lineColor)
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint     = DsColors.TextSecondary,
                modifier = Modifier.size(20.dp).rotate(chevronRotation)
            )
        }

        // ── Status line — always visible, even collapsed ──
        statusLine()

        // ── Expanded content ──
        AnimatedVisibility(
            visible = isExpanded,
            enter   = expandVertically() + fadeIn(),
            exit    = shrinkVertically() + fadeOut()
        ) {
            Column {
                HorizontalDivider(color = DsColors.Border)
                Column(modifier = Modifier.padding(DsSpacing.md)) {
                    expandedContent()
                }
            }
        }
    }
}

enum class CartStatusTone { OK, WARNING, DANGER, NEUTRAL }

@Composable
fun CartStatusLine(
    icon: ImageVector,
    text: String,
    tone: CartStatusTone,
    progressFraction: Float? = null,
    // One line suits a stock reading ("Reste 5 carton"). It does not suit an instruction:
    // "Produit supprimé — retirez cette ligne pour continuer" was being cut at "pour co…",
    // losing exactly the half that tells the user what to do about it.
    maxLines: Int = 1,
    modifier: Modifier = Modifier
) {
    val (bg, content) = when (tone) {
        CartStatusTone.OK      -> DsColors.SuccessLight to DsColors.Success
        CartStatusTone.WARNING -> DsColors.WarningLight to DsColors.Warning
        CartStatusTone.DANGER  -> DsColors.DangerLight to DsColors.Danger
        CartStatusTone.NEUTRAL -> DsColors.SurfaceMuted to DsColors.TextSecondary
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DsSpacing.md)
            .padding(bottom = DsSpacing.md)
            .clip(DsShapes.small)
            .background(bg)
            .padding(horizontal = DsSpacing.md, vertical = 7.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(13.dp))
        Text(
            text,
            fontSize   = DsTextSize.caption,
            fontWeight = FontWeight.SemiBold,
            color      = content,
            maxLines   = maxLines,
            overflow   = TextOverflow.Ellipsis,
            modifier   = Modifier.weight(1f)
        )
        if (progressFraction != null) {
            Box(
                modifier = Modifier
                    .width(40.dp)
                    .height(4.dp)
                    .clip(DsShapes.pill)
                    .background(DsColors.Border)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .clip(DsShapes.pill)
                        .background(content)
                )
            }
        }
    }
}

/**
 * The docked reason a save is blocked or has just failed.
 *
 * Docked, not the last item of the scrolling form: that is where the Dépôt Vente save error used
 * to live, and on a full validation screen it sat below the fold *behind* the pinned confirm
 * button — a save could fail with nothing visible changing at all. Here it is pressed against the
 * control it explains, so it cannot be scrolled away from it.
 *
 * [actionLabel]/[onAction] are what make it actionable rather than merely informative: a blocked
 * save can offer the step that clears it, instead of leaving the user to guess which one that is.
 */
@Composable
fun CartBlockingBanner(
    text        : String,
    modifier    : Modifier = Modifier,
    actionLabel : String? = null,
    onAction    : (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DsSpacing.lg)
            .padding(top = DsSpacing.md)
            .clip(DsShapes.medium)
            .background(DsColors.DangerLight)
            .padding(start = DsSpacing.md, end = if (actionLabel == null) DsSpacing.md else DsSpacing.xs)
            .padding(vertical = if (actionLabel == null) DsSpacing.md else DsSpacing.xs),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
    ) {
        Icon(
            Icons.Default.Warning,
            contentDescription = null,
            tint     = DsColors.Danger,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text,
            fontSize   = DsTextSize.bodySmall,
            fontWeight = FontWeight.Medium,
            color      = DsColors.Danger,
            modifier   = Modifier.weight(1f)
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(
                    actionLabel,
                    fontSize   = DsTextSize.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color      = DsColors.Danger
                )
            }
        }
    }
}

/**
 * A quantity: "−" and "+" step by one, and the field takes a typed quantity.
 *
 * [allowFractions] follows the product's unit (Quantity.allowsFractions): a carton product takes decimals
 * — typed with ',' or '.', up to 3 of them — and a pièce product whole units only. The value never leaves
 * [min]..[max]: "−" is off when one less would go below [min], rather than jumping to it, and a typed
 * value outside the range is brought back to it when the field is left.
 */
@Composable
fun QuantityStepper(
    label: String,
    value: Double,
    onValueChange: (Double) -> Unit,
    min: Double = 1.0,
    max: Double? = null,
    formatValue: (Double) -> String,
    modifier: Modifier = Modifier,
    allowFractions: Boolean = true
) {
    // A max below min (a cap of zero) cannot hold the value; min wins, and the caller marks the line.
    val ceiling = max?.coerceAtLeast(min)
    val canDecrement = !Quantity.isBelow(value - 1.0, min)
    val canIncrement = ceiling == null || Quantity.isBelow(value, ceiling)
    val focusManager = LocalFocusManager.current

    var text by remember(value) { mutableStateOf(formatValue(value)) }

    fun inRange(v: Double): Double = Quantity.normalize(if (ceiling != null) v.coerceIn(min, ceiling) else v.coerceAtLeast(min))

    fun commit() {
        // Nothing readable keeps the value; anything else is brought into range (a min of 0 — a camion
        // emptied by a chargement — takes 0).
        val next = Quantity.parse(text)?.let(::inRange) ?: value
        text = formatValue(next)
        if (next != value) onValueChange(next)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(label, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment     = Alignment.CenterVertically
        ) {
            IconButton(
                onClick  = { onValueChange(inRange(value - 1.0)) },
                enabled  = canDecrement,
                modifier = Modifier.size(44.dp).alpha(if (canDecrement) 1f else 0.4f).clip(DsShapes.medium).background(DsColors.SurfaceSunken)
            ) {
                Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.common_cd_decrease), tint = DsColors.TextPrimary, modifier = Modifier.size(18.dp))
            }

            OutlinedTextField(
                value           = text,
                onValueChange   = { raw ->
                    text = Quantity.sanitizeInput(raw, allowFractions)
                    // نُحدّث البطاقة فوراً بمجرد أن يصبح النص رقماً كاملاً وصالحاً ضمن الحدود —
                    // الحالات غير المكتملة ("0"، "0.") تُترك محلياً بلا تحديث، وهذا وحده يكفي لتفادي الخلل القديم
                    val parsed = Quantity.parse(text)
                    if (parsed != null && !Quantity.isBelow(parsed, min) && (ceiling == null || !Quantity.exceeds(parsed, ceiling))) {
                        onValueChange(parsed)
                    }
                },
                modifier        = Modifier
                    .widthIn(min = 72.dp)
                    .padding(horizontal = DsSpacing.sm)
                    .onFocusChanged { if (!it.isFocused) commit() }.fieldTouchBounds(),
                singleLine      = true,
                shape           = DsShapes.medium,
                textStyle       = LocalTextStyle.current.copy(
                    fontSize   = DsTextSize.headline,
                    fontWeight = FontWeight.Medium,
                    color      = DsColors.Primary,
                    textAlign  = TextAlign.Center
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (allowFractions) KeyboardType.Decimal else KeyboardType.Number,
                    imeAction    = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { commit(); focusManager.clearFocus() }),
                colors          = dsTextFieldColors(
                    unfocusedBorderColor = DsColors.Border,
                    focusedBorderColor   = DsColors.Primary
                )
            )

            IconButton(
                onClick  = { onValueChange(inRange(value + 1.0)) },
                enabled  = canIncrement,
                modifier = Modifier.size(44.dp).alpha(if (canIncrement) 1f else 0.4f).clip(DsShapes.medium).background(DsColors.SurfaceSunken)
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.common_cd_increase), tint = DsColors.TextPrimary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * [QuantityStepper] for a line in a list: "−", a small typed field, "+", on one row.
 *
 * "−" below the unit's smallest quantity takes the line away ([onRemove]), as the return carts always
 * did. The field takes decimals for a carton product ([allowFractions]), ',' or '.', and keeps the value
 * within the smallest quantity and [max] when it is left.
 */
@Composable
fun CompactQuantityStepper(
    value          : Double,
    onValueChange  : (Double) -> Unit,
    onRemove       : () -> Unit,
    allowFractions : Boolean,
    max            : Double? = null,
    tint           : Color = DsColors.Success
) {
    val min = if (allowFractions) Quantity.STEP else 1.0
    val ceiling = max?.coerceAtLeast(min)
    val atMax = ceiling != null && !Quantity.isBelow(value, ceiling)
    val focusManager = LocalFocusManager.current
    var text by remember(value) { mutableStateOf(formatQty(value)) }

    fun inRange(v: Double) = Quantity.normalize(if (ceiling != null) v.coerceIn(min, ceiling) else v.coerceAtLeast(min))
    fun commit() {
        val next = Quantity.parse(text)?.let(::inRange) ?: value
        text = formatQty(next)
        if (next != value) onValueChange(next)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick  = { if (Quantity.isBelow(value - 1.0, min)) onRemove() else onValueChange(inRange(value - 1.0)) },
            modifier = Modifier.size(32.dp).clip(DsShapes.pill).background(DsColors.SurfaceMuted)
        ) { Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.common_cd_decrease), tint = tint, modifier = Modifier.size(15.dp)) }
        BasicTextField(
            value         = text,
            onValueChange = { raw ->
                text = Quantity.sanitizeInput(raw, allowFractions)
                Quantity.parse(text)?.takeIf { !Quantity.isBelow(it, min) && (ceiling == null || !Quantity.exceeds(it, ceiling)) }
                    ?.let(onValueChange)
            },
            singleLine      = true,
            textStyle       = LocalTextStyle.current.copy(
                fontSize   = DsTextSize.body,
                fontWeight = FontWeight.Bold,
                color      = tint,
                textAlign  = TextAlign.Center
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (allowFractions) KeyboardType.Decimal else KeyboardType.Number,
                imeAction    = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { commit(); focusManager.clearFocus() }),
            modifier        = Modifier
                .width(56.dp)
                .onFocusChanged { if (!it.isFocused) commit() }.fieldTouchBounds(above = 0.dp)
        )
        IconButton(
            onClick  = { onValueChange(inRange(value + 1.0)) },
            enabled  = !atMax,
            modifier = Modifier.size(32.dp).alpha(if (atMax) 0.4f else 1f).clip(DsShapes.pill).background(DsColors.SurfaceMuted)
        ) { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.common_cd_increase), tint = tint, modifier = Modifier.size(15.dp)) }
    }
}

/**
 * True when a sale's [price] is below the product's [cost] — its purchase price, the cost the sale will
 * record. A cost of zero is a product with no purchase price entered: nothing to compare with.
 */
fun isBelowCost(price: Double, cost: Double): Boolean = cost > 0 && price < cost - 0.005

/** The text a price field shows for [price] when it is set from outside: 2 decimals, digits and one '.'. */
private fun priceText(price: Double): String = String.format(Locale.ROOT, "%.2f", price)

/**
 * What a price field shows once its line's price is [price]: [typed] while it already reads as that price — blank as 0,
 * as « Montant payé » takes it since FIN-01 — and the price written afresh otherwise, when it was set from outside (a
 * past price picked, another line opened).
 *
 * Keyed on the price, the field used to be written afresh at each keystroke that moved it: « 700.00 » deleted from the
 * end went « 70.00 », then « 0.00 », with the caret at the start, and 800 typed then read 8000.00.
 */
internal fun priceFieldText(typed: String, price: Double): String {
    val reads = if (typed.isBlank()) 0.0 else com.distrigo.app.data.model.Amount.parse(typed)
    return if (reads != null && kotlin.math.abs(reads - price) < 0.005) typed else priceText(price)
}

/**
 * [floorPrice] is the product's purchase price on a sale's line: a price below it is still accepted —
 * clearing stock, a promotion — but said, in the line itself, so a typing slip such as 1 000 for
 * 1 735,20 is seen before the sale is saved, not later in the margin. Null on a purchase.
 */
@Composable
fun PriceFieldWithHistory(
    price: Double,
    onPriceChange: (Double) -> Unit,
    priceHistory: List<Double> = emptyList(),
    modifier: Modifier = Modifier,
    floorPrice: Double? = null
) {
    val money = LocalMoneyFormatter.current
    // Locale.ROOT: this seeds a field that holds what Amount.sanitizeInput leaves — digits and one '.' — so a
    // French-locale "120,00" is never put in it. What is typed stays as typed; see priceFieldText.
    var priceStr    by remember { mutableStateOf(priceText(price)) }
    LaunchedEffect(price) { priceStr = priceFieldText(priceStr, price) }
    var showHistory by remember { mutableStateOf(false) }
    val belowCost = floorPrice != null && isBelowCost(price, floorPrice)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(stringResource(R.string.common_label_unit_price_da), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier              = Modifier.fillMaxWidth(),
            verticalAlignment     = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)
        ) {
            OutlinedTextField(
                value         = priceStr,
                onValueChange = { raw ->
                    // ',' or '.', one of them, 2 decimals: the French keyboard's ',' used to be dropped, so once
                    // the « .00 » was erased « 120,5 » read as 1205 (audit 2026-11-09, FIN-01).
                    val filtered = com.distrigo.app.data.model.Amount.sanitizeInput(raw)
                    priceStr = filtered
                    // Emptied, the line's price is 0 and the field stays empty, for the new price to be typed
                    val parsed = if (filtered.isEmpty()) 0.0 else com.distrigo.app.data.model.Amount.parse(filtered)
                    if (parsed != null && parsed >= 0) onPriceChange(parsed)
                },
                modifier        = Modifier.weight(1f).fieldTouchBounds(),
                singleLine      = true,
                shape           = DsShapes.medium,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors          = dsTextFieldColors(
                    unfocusedBorderColor = if (belowCost) DsColors.Warning else DsColors.Border,
                    focusedBorderColor   = if (belowCost) DsColors.Warning else DsColors.Primary
                )
            )

            if (priceHistory.isNotEmpty()) {
                Box {
                    IconButton(
                        onClick  = { showHistory = true },
                        modifier = Modifier.size(44.dp).clip(DsShapes.medium).background(DsColors.PrimaryLight)
                    ) {
                        Icon(
                            Icons.Default.History,
                            contentDescription = stringResource(R.string.common_cd_price_history),
                            tint     = DsColors.Primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded         = showHistory,
                        onDismissRequest = { showHistory = false },
                        modifier         = Modifier.background(DsColors.Surface)
                    ) {
                        Text(
                            stringResource(R.string.common_cart_last_prices),
                            fontSize   = DsTextSize.caption,
                            fontWeight = FontWeight.Bold,
                            color      = DsColors.TextSecondary,
                            modifier   = Modifier.padding(horizontal = DsSpacing.md, vertical = 6.dp)
                        )
                        priceHistory.take(4).forEach { p ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        money.da(p),
                                        fontSize   = DsTextSize.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color      = DsColors.PrimaryDark
                                    )
                                },
                                onClick = {
                                    priceStr = priceText(p)
                                    onPriceChange(p)
                                    showHistory = false
                                }
                            )
                        }
                    }
                }
            }
        }
        if (belowCost) {
            Spacer(Modifier.height(DsSpacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = DsColors.Warning, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(DsSpacing.xs))
                Text(
                    stringResource(R.string.common_cart_below_cost, money.da(floorPrice!!)),
                    fontSize = DsTextSize.caption, fontWeight = FontWeight.SemiBold, color = DsColors.Warning
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryToggleField(
    hasExpiry: Boolean,
    expiryDate: String?,
    onHasExpiryChange: (Boolean) -> Unit,
    onExpiryDateChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showExpiryPicker by remember { mutableStateOf(false) }
    val expiryDateState = rememberDatePickerState(
        initialSelectedDateMillis = expiryDate?.let {
            runCatching {
                LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }.getOrNull()
        }
    )

    if (showExpiryPicker) {
        DatePickerDialog(
            onDismissRequest = { showExpiryPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    expiryDateState.selectedDateMillis?.let { millis ->
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onExpiryDateChange(date)
                    }
                    showExpiryPicker = false
                }) { Text(stringResource(R.string.common_action_ok)) }
            },
            dismissButton = { TextButton(onClick = { showExpiryPicker = false }) { Text(stringResource(R.string.common_action_cancel)) } }
        ) { DatePicker(state = expiryDateState) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(DsShapes.medium)
            .background(DsColors.SurfaceSunken)
            .padding(DsSpacing.md)
    ) {
        Row(
            modifier              = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment     = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.Info, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(14.dp))
                Column {
                    Text(stringResource(R.string.common_label_expiry_date), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Medium, color = DsColors.TextPrimary)
                    Text(stringResource(R.string.common_label_has_expiry), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                }
            }
            Switch(
                checked         = hasExpiry,
                onCheckedChange = onHasExpiryChange,
                colors          = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = DsColors.Primary)
            )
        }

        AnimatedVisibility(visible = hasExpiry) {
            Column(modifier = Modifier.padding(top = DsSpacing.sm)) {
                OutlinedTextField(
                    value         = expiryDate ?: "",
                    onValueChange = {},
                    readOnly      = true,
                    label         = { Text(stringResource(R.string.common_label_expiry_date), fontSize = DsTextSize.caption) },
                    trailingIcon  = { Icon(Icons.Default.CalendarMonth, contentDescription = null) },
                    modifier      = Modifier.fillMaxWidth().clickable { showExpiryPicker = true }.fieldTouchBounds(),
                    shape         = DsShapes.medium,
                    enabled       = false,
                    colors        = dsTextFieldColors(
                        disabledBorderColor      = DsColors.Border,
                        disabledTextColor        = DsColors.TextPrimary,
                        disabledLabelColor       = DsColors.TextSecondary,
                        disabledTrailingIconColor = DsColors.Primary
                    )
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════
// PREVIEW — one Achat-style card + one Vente Dépôt-style card (danger state)
// ═══════════════════════════════════════════════════════════

private fun formatPreviewQty(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString()
    else String.format(Locale.ROOT, "%.2f", v)

@Preview(showBackground = true, widthDp = 380, name = "Ma sélection — cartes unifiées")
@Composable
private fun SelectionCartCardsPreview() {
    val money = LocalMoneyFormatter.current
    var achatExpanded by remember { mutableStateOf(true) }
    var venteExpanded  by remember { mutableStateOf(true) }
    var achatQty   by remember { mutableStateOf(2.0) }
    var achatPrice by remember { mutableStateOf(120.0) }
    var venteQty   by remember { mutableStateOf(6.0) }
    var ventePrice by remember { mutableStateOf(30.0) }

    Column(
        modifier            = Modifier
            .fillMaxWidth()
            .background(DsColors.SurfaceSunken)
            .padding(DsSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
    ) {
        // ── Achat — carton stepper card, OK stock status ──
        SelectionCartCard(
            avatarIcon      = Icons.Default.Inventory2,
            title           = "COCCA 2L",
            metaLine        = "${formatPreviewQty(achatQty)} carton × ${money.da(achatPrice)}",
            totalPriceLabel = money.da(achatQty * achatPrice),
            isExpanded      = achatExpanded,
            onToggleExpand  = { achatExpanded = !achatExpanded },
            statusLine = {
                CartStatusLine(
                    icon  = Icons.Default.ArrowUpward,
                    text  = "Stock 10 → ${formatPreviewQty(10.0 + achatQty)} carton",
                    tone  = CartStatusTone.OK
                )
            },
            expandedContent = {
                QuantityStepper(
                    label         = "Nombre de cartons",
                    value         = achatQty,
                    onValueChange = { achatQty = it },
                    formatValue   = ::formatPreviewQty
                )
                Spacer(Modifier.height(DsSpacing.md))
                PriceFieldWithHistory(
                    price         = achatPrice,
                    onPriceChange = { achatPrice = it },
                    priceHistory  = listOf(120.0, 115.0, 120.0, 110.0)
                )
            }
        )

        // ── Vente Dépôt — danger state (rupture de stock) ──
        SelectionCartCard(
            avatarIcon      = Icons.Default.ShoppingCart,
            title           = "biscuit soummam",
            metaLine        = "${formatPreviewQty(venteQty)} pièce × ${money.da(ventePrice)}",
            totalPriceLabel = money.da(venteQty * ventePrice),
            isExpanded      = venteExpanded,
            onToggleExpand  = { venteExpanded = !venteExpanded },
            isDanger        = true,
            statusLine = {
                CartStatusLine(
                    icon             = Icons.Default.Warning,
                    text             = "Rupture — dépassement de 2 pièce",
                    tone             = CartStatusTone.DANGER,
                    progressFraction = 0f
                )
            },
            expandedContent = {
                QuantityStepper(
                    label         = "Quantité",
                    value         = venteQty,
                    onValueChange = { venteQty = it },
                    formatValue   = ::formatPreviewQty
                )
                Spacer(Modifier.height(DsSpacing.md))
                PriceFieldWithHistory(
                    price         = ventePrice,
                    onPriceChange = { ventePrice = it }
                )
            }
        )
    }
}