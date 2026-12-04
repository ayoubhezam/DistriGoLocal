package com.distrigo.app.ui.ventes

import com.distrigo.app.data.model.Quantity
import com.distrigo.app.ui.common.formatQty
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.distrigo.app.data.model.Client
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.common.CartBlockingBanner
import com.distrigo.app.ui.common.CartStatusLine
import com.distrigo.app.ui.common.CartStatusTone
import com.distrigo.app.ui.common.PriceFieldWithHistory
import com.distrigo.app.ui.common.isBelowCost
import com.distrigo.app.ui.common.QuantityStepper
import com.distrigo.app.ui.common.SelectionCartCard
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import com.distrigo.app.ui.common.EntityImage
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.data.model.Amount
import com.distrigo.app.ui.designsystem.DsStepBadge
import androidx.compose.ui.res.stringResource
import com.distrigo.app.ui.common.asString
import com.distrigo.app.ui.common.quantityText
import com.distrigo.app.R
import androidx.compose.ui.res.pluralStringResource
import com.distrigo.app.ui.common.fieldTouchBounds

data class VenteCartItem(
    val product   : Product,
    val quantity  : Double = 1.0,
    val unitPrice : Double,
    // Edit mode only: this line's quantity as saved in the DB, captured once at edit-load.
    // The live products flow already includes this sale's own stock deduction, so EVERY
    // resync — not just the first load — must re-add this amount onto the fresh snapshot
    // before display; otherwise a later resync would replace the restored baseline with the
    // raw depleted value and resurface the false "Reste négatif on a valid sale" bug.
    // Null for lines added fresh in this session (nothing to restore). Not dead code while
    // "Modifier la vente" is WIP — it ships with that feature.
    val originalReservedQty : Double? = null
)

// ── Step 1 : Client ──────────────────────────────────────────────────────────
@Composable
internal fun Step1Client(
    selectedClient : Client?,
    onChooseClient : () -> Unit,
    onNext         : () -> Unit,
    onBack         : () -> Unit
) {
    val money = LocalMoneyFormatter.current
    Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
        // The flow's bar, as on its other steps and on Achats' step 1 (2026-10-19)
        DsTopAppBar(
            title         = stringResource(R.string.dashboard_sale_depot),
            subtitle      = selectedClient?.name ?: stringResource(R.string.common_choose_client),
            subtitleColor = if (selectedClient != null) DsColors.Primary else DsColors.TextSecondary,
            leading       = DsTopBarLeading.Back(onBack)
        ) {
            DsStepBadge(stringResource(R.string.common_label_client), 1, 3)
            Spacer(Modifier.width(DsSpacing.xs))
        }
        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DsSpacing.xl, vertical = DsSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(DsSpacing.xxl))

            Box(
                modifier         = Modifier.size(88.dp).clip(DsShapes.large).background(DsColors.PrimaryLight),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(44.dp))
            }

            Spacer(Modifier.height(DsSpacing.xl))

            Text(
                stringResource(R.string.common_choose_client),
                fontSize   = DsTextSize.headline,
                fontWeight = FontWeight.Bold,
                color      = DsColors.PrimaryDark,
                textAlign  = TextAlign.Center
            )

            Spacer(Modifier.height(DsSpacing.xs))

            Text(
                stringResource(R.string.ventes_choose_client_hint),
                fontSize  = DsTextSize.bodySmall,
                color     = DsColors.TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(DsSpacing.xxl))

            if (selectedClient == null) {
                Button(
                    onClick  = onChooseClient,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape    = DsShapes.medium,
                    colors   = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(DsSpacing.sm))
                    Text(stringResource(R.string.common_choose_client), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val typeColors = when (selectedClient.customer_type) {
                    "wholesale" -> DsColors.TagWholesale
                    "business"  -> DsColors.TagBusiness
                    else        -> DsColors.TagRetail
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.large)
                        .background(DsColors.Surface)
                        .border(1.dp, DsColors.Primary, DsShapes.large)
                        .padding(DsSpacing.lg)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val initials = selectedClient.name.split(" ").take(2)
                            .mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
                        Box(
                            modifier         = Modifier.size(46.dp).clip(DsShapes.medium).background(typeColors.second),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(initials, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = typeColors.first)
                        }
                        Spacer(Modifier.width(DsSpacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(selectedClient.name, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
                            Text(
                                stringResource(R.string.common_balance_value, money.da(selectedClient.balance)),
                                fontSize = DsTextSize.bodySmall,
                                color    = if (Amount.owing(selectedClient.balance)) DsColors.Danger else DsColors.TextSecondary
                            )
                        }
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DsColors.Success, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.height(DsSpacing.md))
                    OutlinedButton(
                        onClick  = onChooseClient,
                        modifier = Modifier.fillMaxWidth(),
                        shape    = DsShapes.medium
                    ) {
                        Text(stringResource(R.string.common_action_change), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        Button(
            onClick  = onNext,
            enabled  = selectedClient != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                .height(52.dp),
            shape  = DsShapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
        ) {
            Text(stringResource(R.string.common_action_next), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ── Step 3 : Validation ──────────────────────────────────────────────────────
@Composable
internal fun Step3Validation(
    /** The flow's title, as on its other steps: « Vente dépôt », or « Modifier V-… ». */
    title               : String,
    selectedClient      : Client?,
    cartItems           : List<VenteCartItem>,
    /** The lines' total and the remise as typed: its net is what the payment, the reste and « Confirmer » count on. */
    remise              : com.distrigo.app.data.model.Remise.Entry,
    /** The business's maximum remise, to word the field's error. */
    remiseMaxPct        : Double?,
    onRemiseInputChange : (String) -> Unit,
    onRemiseIsPctChange : (Boolean) -> Unit,
    montantPaye         : String,
    onMontantPayeChange : (String) -> Unit,
    note                : String,
    onNoteChange        : (String) -> Unit,
    isSaving            : Boolean,
    saveError           : String,
    /**
     * A restored draft may reference a product that has since been deleted. Saving would throw
     * "Produit introuvable" inside the commit transaction: it rolls back cleanly, so nothing is
     * corrupted, but the user is left pressing a button that silently does nothing. The button
     * goes dead until the offending line is removed — the cart step marks which one it is.
     */
    hasMissingProducts  : Boolean = false,
    /**
     * Strict stock: the name of a line's product the dépôt can no longer cover (the stock moved
     * after the line was added). Blocks the sale like a missing product, until the cart fixes it.
     */
    overStockProduct    : String? = null,
    onBack              : () -> Unit,
    /** Where "Corriger" goes. Here the cart is the previous destination, so it is [onBack]. */
    onFixMissing        : () -> Unit = onBack,
    onConfirm           : () -> Unit
)    {
    val money = LocalMoneyFormatter.current
    // What is left to pay: the lines' total less the remise
    val total = remise.net
    Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
        // One bar, the flow's, as on its other steps (2026-10-19)
        DsTopAppBar(
            title         = title,
            subtitle      = selectedClient?.name,
            subtitleColor = DsColors.Primary,
            leading       = DsTopBarLeading.Back(onBack)
        ) {
            DsStepBadge(stringResource(R.string.common_step_validation), 3, 3)
            Spacer(Modifier.width(DsSpacing.xs))
        }
        HorizontalDivider(color = DsColors.Border, thickness = 1.dp)

        LazyColumn(
            modifier            = Modifier.weight(1f).fillMaxWidth(),
            contentPadding      = PaddingValues(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.md)
        ) {
            // ── The sale in one frame: the client, its articles and the total, close together (as Achats,
            // 2026-10-19). « Montant payé » and the note keep frames of their own below.
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.large)
                        .background(DsColors.Surface)
                        .border(1.dp, DsColors.Border, DsShapes.large)
                        .padding(DsSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Client
                    Row(
                        modifier          = Modifier
                            .fillMaxWidth()
                            .clip(DsShapes.medium)
                            .background(DsColors.SurfaceMuted)
                            .padding(DsSpacing.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier         = Modifier.size(42.dp).clip(DsShapes.medium).background(DsColors.PrimaryLight),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(DsSpacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(selectedClient?.name ?: "—", fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.TextPrimary)
                            Text(
                                stringResource(R.string.common_client_balance_value, money.da(selectedClient?.balance ?: 0.0)),
                                fontSize = DsTextSize.bodySmall,
                                color    = if (Amount.owing(selectedClient?.balance ?: 0.0)) DsColors.Danger else DsColors.TextSecondary
                            )
                        }
                    }

                    Text(
                        pluralStringResource(R.plurals.common_items_count, cartItems.size, cartItems.size),
                        fontSize   = DsTextSize.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color      = DsColors.TextSecondary,
                        modifier   = Modifier.padding(start = DsSpacing.xs, top = 2.dp)
                    )

                    // Articles (read-only)
                    cartItems.forEach { item ->
                        Row(
                            modifier          = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .background(DsColors.SurfaceMuted)
                                .padding(DsSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier         = Modifier.size(38.dp).clip(DsShapes.medium).background(DsColors.SurfaceSunken),
                                contentAlignment = Alignment.Center
                            ) {
                                EntityImage(
                                    ref                = item.product.image_uri,
                                    contentDescription = null,
                                    modifier           = Modifier.fillMaxSize()
                                ) {
                                    Icon(Icons.Default.ShoppingCart, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.product.name, fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary, maxLines = 1)
                                Text(stringResource(R.string.common_qty_times_price, formatQty(item.quantity), money.da(item.unitPrice)), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                            }
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(
                                money.da(item.quantity * item.unitPrice),
                                fontSize   = DsTextSize.body,
                                fontWeight = FontWeight.Bold,
                                color      = DsColors.PrimaryDark
                            )
                        }
                    }

                    // Total, the remise and « Net à payer » (docs/remise_plan.md, D3)
                    com.distrigo.app.ui.common.DocumentTotals(
                        remise                  = remise,
                        maximumPercent          = remiseMaxPct,
                        onRemiseInputChange     = onRemiseInputChange,
                        onRemiseIsPercentChange = onRemiseIsPctChange
                    )
                }
            }

// ── Montant payé ──
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DsShapes.medium)
                        .background(DsColors.Surface)
                        .border(1.dp, DsColors.Border, DsShapes.medium)
                        .padding(DsSpacing.md)
                ) {
                    Row(
                        modifier              = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment     = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.common_amount_paid_da), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.Medium, color = DsColors.TextPrimary)
                        // Locale.ROOT: the field holds a '.' decimal separator, as Amount.sanitizeInput leaves it.
                        TextButton(onClick = { onMontantPayeChange(String.format(Locale.ROOT, "%.2f", total)) }) {
                            Text(stringResource(R.string.common_settled_all), fontSize = DsTextSize.caption, color = DsColors.Primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(Modifier.height(DsSpacing.xs))
                    // Read as the sale saves it (Amount.paidOrNull): null only for text a draft kept from before the
                    // field cleaned what was typed, which « Confirmer » refuses rather than saving 0.
                    val paidOrNull = Amount.paidOrNull(montantPaye)
                    OutlinedTextField(
                        value           = montantPaye,
                        // ',' or '.': the French keyboard's decimal key types ','. Dropping it used to turn
                        // « 1500,50 » into 150 050 DA paid (audit 2026-11-09, FIN-01).
                        onValueChange   = { raw -> onMontantPayeChange(Amount.sanitizeInput(raw)) },
                        placeholder     = { Text("0.00", fontSize = DsTextSize.body) },
                        modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
                        shape           = DsShapes.small,
                        singleLine      = true,
                        isError         = paidOrNull == null,
                        supportingText  = if (paidOrNull == null) { { Text(stringResource(R.string.common_payment_invalid_amount)) } } else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = dsTextFieldColors(
                            unfocusedBorderColor = DsColors.Border,
                            focusedBorderColor   = DsColors.Primary
                        )
                    )

                    val paye    = paidOrNull ?: 0.0
                    val reste   = total - paye
                    val advance = Amount.advanceOf(total, paye)
                    if (paye > 0 && Amount.owing(reste)) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment     = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.common_label_remaining), fontSize = DsTextSize.caption, color = DsColors.Danger)
                            Text(money.da(reste), fontSize = DsTextSize.body, fontWeight = FontWeight.Bold, color = DsColors.Danger)
                        }
                    } else if (advance != null) {
                        // Paid above the total: an advance, said as one, never « Réglé ✓ »
                        Spacer(Modifier.height(DsSpacing.sm))
                        com.distrigo.app.ui.common.PaidAdvanceRow(advance)
                    } else if (paye > 0 && total > 0) {
                        Spacer(Modifier.height(DsSpacing.sm))
                        Row(
                            modifier              = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment     = Alignment.CenterVertically
                        ) {
                            Text(stringResource(R.string.common_label_status), fontSize = DsTextSize.caption, color = DsColors.Success)
                            Box(
                                modifier = Modifier
                                    .clip(DsShapes.pill)
                                    .background(DsColors.SuccessLight)
                                    .padding(horizontal = DsSpacing.sm, vertical = 3.dp)
                            ) {
                                Text(stringResource(R.string.common_settled_check), fontSize = DsTextSize.caption, color = DsColors.Success, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            // ── Note ──
            item {
                OutlinedTextField(
                    value         = note,
                    onValueChange = onNoteChange,
                    placeholder   = { Text(stringResource(R.string.common_label_note_optional), fontSize = DsTextSize.body) },
                    modifier      = Modifier.fillMaxWidth().fieldTouchBounds(),
                    shape         = DsShapes.medium,
                    minLines      = 2,
                    maxLines      = 3,
                    colors = dsTextFieldColors(
                        unfocusedBorderColor = DsColors.Border,
                        focusedBorderColor   = DsColors.Primary
                    )
                )
            }

        }

        // Both reasons a save cannot proceed, docked against the button they concern. The save
        // error used to be the last item of the list above, which on a full validation screen
        // sits below the fold behind this button: a failed save changed nothing the user could
        // see. They are mutually exclusive — the gate below means a missing product can no
        // longer be the thing that produced an error.
        if (hasMissingProducts) {
            CartBlockingBanner(
                text        = stringResource(R.string.ventes_banner_missing_product),
                actionLabel = stringResource(R.string.common_action_fix),
                onAction    = onFixMissing
            )
        } else if (overStockProduct != null) {
            CartBlockingBanner(
                text        = stringResource(R.string.ventes_banner_over_stock, overStockProduct),
                actionLabel = stringResource(R.string.common_action_fix),
                onAction    = onFixMissing
            )
        } else if (saveError.isNotEmpty()) {
            CartBlockingBanner(text = saveError)
        }

        // ── Confirm button ──
        Button(
            onClick  = onConfirm,
            enabled  = !isSaving && !hasMissingProducts && overStockProduct == null && selectedClient != null && cartItems.isNotEmpty() && remise.valid,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md)
                .height(52.dp),
            shape  = DsShapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = DsColors.Success)
        ) {
            if (isSaving) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
            } else {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(DsSpacing.sm))
                Text(
                    stringResource(R.string.common_confirm_amount, money.da(total)),
                    fontSize   = DsTextSize.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ── Cart row (expandable, shared SelectionCartCard) ──────────────────────────
@Composable
internal fun VenteCartRow(
    item             : VenteCartItem,
    /** The catalogue no longer has this product; the line survives on the draft's own copy. */
    isMissingProduct : Boolean = false,
    /**
     * Strict stock: the most this line may take from the dépôt (StockPolicy.depotCap). Null when
     * negative stock is allowed, and the row warns about overselling instead of preventing it.
     */
    depotCap         : Double? = null,
    isExpanded       : Boolean,
    onToggleExpand   : () -> Unit,
    onQuantityChange : (Double) -> Unit,
    onPriceChange    : (Double) -> Unit,
    onRemove         : () -> Unit
) {
    val money = LocalMoneyFormatter.current
    val context = LocalContext.current

    val availableStock = item.product.stock - item.product.camion_stock   // dépôt uniquement (stock = total)
    val remainingAfter = availableStock - item.quantity
    val isNegative     = remainingAfter < 0
    val isLow          = !isNegative && remainingAfter <= item.product.min_stock

    // Strict stock. Reaching the cap is normal — the "+" simply stops there. A line above it can only
    // come from outside this form (stock that moved since the line was added, another draft that took
    // it, or a sale saved while negative stock was allowed), so it is marked and blocks the sale, but
    // nothing vibrates: the user did not cause it.
    val isStrict  = depotCap != null
    val overCap   = depotCap != null && item.quantity > depotCap + 1e-6
    val atCap     = depotCap != null && !overCap && item.quantity >= depotCap - 1e-6

    val progressFraction = if (availableStock > 0)
        (remainingAfter.toFloat() / availableStock.toFloat()).coerceIn(0f, 1f)
    else 0f

    LaunchedEffect(isNegative) {
        if (isNegative && !isStrict) {
            com.distrigo.app.ui.components.vibrateWarning(context)
        }
    }

    // A product that no longer exists is not a stock problem, and must not be reported as one.
    // Its placeholder carries stock 0, so the rupture branch fires and tells the user to restock
    // something the catalogue no longer holds — advice that cannot be followed. The missing
    // state takes precedence, in the wording Achats already uses for it.
    val isDanger = isMissingProduct || overCap || (isNegative && !isStrict)
    // Selling below the purchase price is said on the folded line too, where the "qty × price" line
    // is cut short; a stock problem, which must be dealt with first, keeps the line.
    val belowCost = !isDanger && isBelowCost(item.unitPrice, item.product.purchase_price)
    val tone = when {
        isDanger                   -> CartStatusTone.DANGER
        belowCost || atCap || isLow -> CartStatusTone.WARNING
        else                       -> CartStatusTone.OK
    }
    val unit = item.product.unit_type
    val statusText = when {
        isMissingProduct -> stringResource(R.string.common_cart_product_deleted)
        overCap          -> stringResource(R.string.common_cart_over_cap, quantityText(depotCap!!, unit).asString())
        isNegative       -> stringResource(R.string.common_cart_overdrawn, quantityText(kotlin.math.abs(remainingAfter), unit).asString())
        belowCost        -> stringResource(R.string.common_cart_below_cost_short, money.da(item.product.purchase_price))
        atCap            -> stringResource(R.string.ventes_cart_at_cap, quantityText(depotCap!!, unit).asString())
        else             -> stringResource(R.string.common_cart_remaining, quantityText(remainingAfter, unit).asString())
    }

    SelectionCartCard(
        avatarIcon      = Icons.Default.ShoppingCart,
        title           = item.product.name,
        metaLine        = stringResource(R.string.common_qty_times_price, quantityText(item.quantity, item.product.unit_type).asString(), money.da(item.unitPrice)),
        totalPriceLabel = money.da(item.quantity * item.unitPrice),
        priceColor      = DsColors.PrimaryDark,
        imageRef        = item.product.image_uri,
        neutralAvatar   = true,
        isExpanded      = isExpanded,
        onToggleExpand  = onToggleExpand,
        isDanger        = isDanger,
        statusLine = {
            CartStatusLine(
                icon             = if (isDanger || belowCost) Icons.Default.Warning else Icons.Default.Inventory2,
                text             = statusText,
                tone             = tone,
                // No stock bar for a product with no stock to report on, nor under a price warning.
                progressFraction = if (isMissingProduct || belowCost) null else progressFraction,
                maxLines         = if (isMissingProduct || overCap) 2 else 1
            )
        },
        expandedContent = {
            // With negative stock allowed there is no `max`: the stepper only soft-warns (color +
            // vibration) on overselling. Strict stock caps it at the dépôt stock, as the camion
            // sale's TourneeVenteCartRow caps at the camion's. The unit decides the step: a carton
            // product takes fractions, a pièce product whole units.
            QuantityStepper(
                label         = stringResource(R.string.common_label_quantity),
                value         = item.quantity,
                onValueChange = { newQty ->
                    if (!isStrict && availableStock - newQty < 0) com.distrigo.app.ui.components.vibrateWarning(context)
                    onQuantityChange(newQty)
                },
                formatValue   = ::formatQty,
                min            = Quantity.smallest(item.product.unit_type),
                max            = depotCap,
                allowFractions = Quantity.allowsFractions(item.product.unit_type)
            )

            Spacer(Modifier.height(DsSpacing.md))

            PriceFieldWithHistory(
                price         = item.unitPrice,
                onPriceChange = onPriceChange,
                floorPrice    = item.product.purchase_price
            )

            Spacer(Modifier.height(DsSpacing.xs))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.common_action_remove), color = DsColors.Danger, fontSize = DsTextSize.bodySmall)
                }
            }
        }
    )
}
