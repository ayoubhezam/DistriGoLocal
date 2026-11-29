package com.distrigo.app.ui.settings.incentive

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.data.local.entity.incentive.CalculationSource
import com.distrigo.app.data.local.entity.incentive.IncentiveType
import com.distrigo.app.data.local.entity.incentive.PeriodType
import com.distrigo.app.data.local.entity.incentive.PolicyTierEntity
import com.distrigo.app.data.local.entity.incentive.TargetPolicyEntity
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import java.time.Instant
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import androidx.lifecycle.viewmodel.compose.viewModel
import com.distrigo.app.data.model.Product
import com.distrigo.app.ui.products.ProductViewModel
import com.distrigo.app.ui.common.DsCompactSearchField
import com.distrigo.app.ui.common.numberFieldInput
import androidx.compose.foundation.border
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.format.AmountInputDisplay
import com.distrigo.app.ui.format.AmountVisualTransformation
import com.distrigo.app.data.model.Amount
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.res.stringResource
import com.distrigo.app.R
import com.distrigo.app.ui.settings.settingsText
import com.distrigo.app.ui.common.fieldTouchBounds

/** شريحة تحرير محلية للـ UI فقط — تُحوَّل إلى PolicyTierEntity عند الحفظ */
private data class TierDraft(
    val id: Long = System.nanoTime(),
    var minThreshold: String = "",
    var rewardRate: String = "",
    var fixedBonus: String = ""
)

@Composable
fun CommissionPolicyScreen(
    onBack: () -> Unit,
    viewModel: IncentiveViewModel = hiltViewModel(),
    productViewModel: ProductViewModel = hiltViewModel()   // ← جديد

) {
    BackHandler { onBack() }

    val activePolicy by viewModel.activePolicy.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()

    var incentiveType by remember { mutableStateOf(IncentiveType.FIXED_RATE) }
    var periodType by remember { mutableStateOf(PeriodType.MONTHLY) }
    var calculationSource by remember { mutableStateOf(CalculationSource.INVOICED_SALES) }
    var targetValue by remember { mutableStateOf("") }
    var rewardRate by remember { mutableStateOf("") }
    var fixedBonusAmount by remember { mutableStateOf("") }
    var freeGoodQuantity by remember { mutableStateOf("") }
    var tiers by remember { mutableStateOf(listOf(TierDraft())) }
    var showReward by remember { mutableStateOf(true) }
    var saveError by remember { mutableStateOf("") }
    var freeGoodProductId by remember { mutableStateOf<Int?>(null) }
    var freeGoodProductName by remember { mutableStateOf("") }
    var productSearchQuery by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    if (showScanner) {
        BackHandler { showScanner = false }
        com.distrigo.app.ui.scanner.BarcodeScannerScreen(
            onBarcodeScanned = { code -> productSearchQuery = code; showScanner = false },
            onClose = { showScanner = false }
        )
        return
    }

    // ── تعبئة النموذج من السياسة الحالية عند فتح الشاشة (إن وُجدت) ──
    LaunchedEffect(activePolicy) {
        activePolicy?.let { pwt ->
            incentiveType = pwt.policy.incentive_type
            periodType = pwt.policy.period_type
            calculationSource = pwt.policy.calculation_source
            targetValue = Amount.inputText(pwt.policy.target_value)
            rewardRate = pwt.policy.reward_rate?.let(Amount::inputText) ?: ""
            fixedBonusAmount = pwt.policy.fixed_bonus_amount?.let(Amount::inputText) ?: ""
            freeGoodQuantity = pwt.policy.free_good_quantity?.toString() ?: ""
            freeGoodProductId = pwt.policy.free_good_product_id
            showReward = pwt.policy.show_reward
            freeGoodProductName = pwt.policy.free_good_product_id?.let { productViewModel.liveProduct(it)?.name } ?: ""
            if (pwt.tiers.isNotEmpty()) {
                tiers = pwt.tiers.sortedBy { it.tier_order }.map {
                    TierDraft(
                        minThreshold = Amount.inputText(it.min_threshold),
                        rewardRate = it.reward_rate?.let(Amount::inputText) ?: "",
                        fixedBonus = it.fixed_bonus?.let(Amount::inputText) ?: ""
                    )
                }
            }
        }
    }

    fun save() {
        // In « Paliers » the objective is the first tier's threshold (D13, 2026-10-17): the tiers are kept by
        // threshold, each needs a rate or a fixed bonus, and a tier left without a threshold is dropped.
        val target: Double
        val tierEntities: List<PolicyTierEntity>
        if (incentiveType == IncentiveType.PROGRESSIVE_TIERS) {
            val parsed = tiers
                .mapNotNull { draft -> draft.minThreshold.toDoubleOrNull()?.takeIf { it > 0 }?.let { it to draft } }
                .sortedBy { it.first }
            when {
                parsed.isEmpty() -> { saveError = settingsText(R.string.settings_tier_needed); return }
                parsed.any { (_, d) -> d.rewardRate.toDoubleOrNull() == null && d.fixedBonus.toDoubleOrNull() == null } -> {
                    saveError = settingsText(R.string.settings_tier_reward_needed); return
                }
                parsed.map { it.first }.distinct().size != parsed.size -> { saveError = settingsText(R.string.settings_tier_duplicate); return }
            }
            target = parsed.first().first
            tierEntities = parsed.mapIndexed { index, (min, draft) ->
                PolicyTierEntity(
                    policy_id = 0, // يُستبدل في savePolicy بعد insertPolicy
                    min_threshold = min,
                    max_threshold = null,
                    reward_rate = draft.rewardRate.toDoubleOrNull(),
                    fixed_bonus = draft.fixedBonus.toDoubleOrNull(),
                    tier_order = index
                )
            }
        } else {
            target = targetValue.toDoubleOrNull()?.takeIf { it > 0 } ?: run {
                saveError = settingsText(R.string.settings_target_invalid)
                return
            }
            tierEntities = emptyList()
        }
        saveError = ""

        val policy = TargetPolicyEntity(
            nom = "Politique ${periodType.name}",
            incentive_type = incentiveType,
            period_type = periodType,
            calculation_source = calculationSource,
            target_value = target,
            reward_rate = rewardRate.toDoubleOrNull(),
            fixed_bonus_amount = fixedBonusAmount.toDoubleOrNull(),
            free_good_product_id = freeGoodProductId,
            free_good_quantity = freeGoodQuantity.toIntOrNull(),
            is_active = true,
            distributor_id = null,
            created_at = Instant.now().toString(),
            show_reward = showReward
        )

        viewModel.savePolicy(
            policy = policy,
            tiers = tierEntities,
            onSuccess = onBack,
            onError = { saveError = it }
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(DsColors.SurfaceMuted)) {
        DsTopAppBar(
            title   = stringResource(R.string.settings_commission),
            leading = DsTopBarLeading.Back(onBack)
        )

        Spacer(Modifier.height(DsSpacing.md))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DsSpacing.lg)
        ) {
            SectionLabel(stringResource(R.string.settings_calc_type))
            SegmentedSelector(
                options = IncentiveType.entries,
                selected = incentiveType,
                onSelected = { incentiveType = it },
                labelFor = {
                    when (it) {
                        IncentiveType.FIXED_RATE -> settingsText(R.string.settings_type_fixed_rate)
                        IncentiveType.PROGRESSIVE_TIERS -> settingsText(R.string.settings_type_tiers)
                        IncentiveType.FIXED_BONUS -> settingsText(R.string.settings_type_fixed_bonus)
                        IncentiveType.FREE_GOODS -> settingsText(R.string.settings_type_free_goods)
                    }
                }
            )

            Spacer(Modifier.height(DsSpacing.lg))
            SectionLabel(stringResource(R.string.common_label_period))
            SegmentedSelector(
                options = PeriodType.entries,
                selected = periodType,
                onSelected = { periodType = it },
                labelFor = {
                    when (it) {
                        PeriodType.MONTHLY -> settingsText(R.string.settings_period_monthly)
                        PeriodType.QUARTERLY -> settingsText(R.string.settings_period_quarterly)
                        PeriodType.YEARLY -> settingsText(R.string.settings_period_yearly)
                    }
                }
            )

            Spacer(Modifier.height(DsSpacing.lg))
            SectionLabel(stringResource(R.string.settings_based_on))
            SegmentedSelector(
                options = CalculationSource.entries,
                selected = calculationSource,
                onSelected = { calculationSource = it },
                labelFor = {
                    when (it) {
                        CalculationSource.INVOICED_SALES -> settingsText(R.string.settings_source_invoiced)
                        CalculationSource.COLLECTED_CASH -> settingsText(R.string.settings_source_collected)
                    }
                }
            )

            Spacer(Modifier.height(DsSpacing.lg))
            // In « Paliers » the objective is the first tier's threshold, so it has no field of its own
            if (incentiveType != IncentiveType.PROGRESSIVE_TIERS) {
                DsFormField(
                    label = stringResource(R.string.settings_target_da),
                    value = targetValue,
                    onValueChange = { targetValue = it },
                    error = saveError,
                    placeholder = stringResource(R.string.settings_example, "500000"),
                    keyboardType = KeyboardType.Decimal,
                    amount = true
                )

                Spacer(Modifier.height(DsSpacing.lg))
            }

            // ── حقول متغيّرة حسب النوع ──
            when (incentiveType) {
                IncentiveType.FIXED_RATE -> {
                    DsFormField(
                        label = stringResource(R.string.settings_commission_rate),
                        value = rewardRate,
                        onValueChange = { rewardRate = it },
                        placeholder = stringResource(R.string.settings_example, "2.5"),
                        keyboardType = KeyboardType.Decimal,
                        amount = true
                    )
                }
                IncentiveType.FIXED_BONUS -> {
                    DsFormField(
                        label = stringResource(R.string.settings_fixed_bonus_da),
                        value = fixedBonusAmount,
                        onValueChange = { fixedBonusAmount = it },
                        placeholder = stringResource(R.string.settings_example, "15000"),
                        keyboardType = KeyboardType.Decimal,
                        amount = true
                    )
                }
                IncentiveType.FREE_GOODS -> {
                    Text(stringResource(R.string.settings_free_product), fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))

                    if (freeGoodProductId != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DsColors.PrimaryLight, DsShapes.medium)
                                .padding(DsSpacing.md),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(18.dp))
                            Text(
                                freeGoodProductName,
                                fontSize = DsTextSize.body,
                                fontWeight = FontWeight.SemiBold,
                                color = DsColors.TextPrimary,
                                modifier = Modifier.weight(1f).padding(start = DsSpacing.sm)
                            )
                            Text(stringResource(R.string.common_action_change),
                                fontSize = DsTextSize.caption,
                                color = DsColors.Primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    freeGoodProductId = null
                                    freeGoodProductName = ""
                                }
                            )
                        }
                    } else {
                        DsCompactSearchField(
                            value         = productSearchQuery,
                            onValueChange = { productSearchQuery = it },
                            placeholder   = stringResource(R.string.common_search_product),
                            modifier      = Modifier
                        ) {
                            com.distrigo.app.ui.common.DsCompactSearchAction(
                                icon = androidx.compose.material.icons.Icons.Default.QrCodeScanner,
                                contentDescription = stringResource(R.string.common_cd_scan_barcode),
                                tint = DsColors.PrimaryDark, onClick = { showScanner = true }
                            )
                        }

                        // The first five matches, asked of the database as the query changes.
                        val filtered by produceState(emptyList<com.distrigo.app.data.model.Product>(), productSearchQuery) {
                            value = if (productSearchQuery.isBlank()) emptyList()
                            else productViewModel.searchProducts(productSearchQuery, limit = 5)
                        }
                        if (productSearchQuery.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = DsSpacing.xs)
                                    .background(DsColors.Surface, DsShapes.medium)
                            ) {
                                filtered.forEach { product ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                freeGoodProductId = product.id
                                                freeGoodProductName = product.name
                                                productSearchQuery = ""
                                            }
                                            .padding(horizontal = DsSpacing.md, vertical = DsSpacing.sm),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = DsColors.TextTertiary, modifier = Modifier.size(16.dp))
                                        Text(product.name, fontSize = DsTextSize.bodySmall, color = DsColors.TextPrimary, modifier = Modifier.padding(start = DsSpacing.sm))
                                    }
                                }
                                if (filtered.isEmpty()) {
                                    Text(
                                        stringResource(R.string.settings_no_product_found),
                                        fontSize = DsTextSize.caption,
                                        color = DsColors.TextTertiary,
                                        modifier = Modifier.padding(DsSpacing.md)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(DsSpacing.md))
                    DsFormField(
                        label = stringResource(R.string.settings_free_quantity),
                        value = freeGoodQuantity,
                        onValueChange = { freeGoodQuantity = it.filter { c -> c.isDigit() } },
                        placeholder = stringResource(R.string.settings_example, "10"),
                        keyboardType = KeyboardType.Number
                    )
                }
                IncentiveType.PROGRESSIVE_TIERS -> {
                    TiersEditor(
                        tiers = tiers,
                        onTiersChange = { tiers = it }
                    )
                    if (saveError.isNotEmpty()) {
                        Text(saveError, fontSize = DsTextSize.caption, color = DsColors.Danger, modifier = Modifier.padding(start = DsSpacing.xs, top = DsSpacing.xs))
                    }
                }
            }

            Spacer(Modifier.height(DsSpacing.lg))
            ShowRewardSwitch(checked = showReward, onCheckedChange = { showReward = it })

            Spacer(Modifier.height(DsSpacing.xxxl))
        }

        Button(
            onClick = { save() },
            enabled = !isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .padding(DsSpacing.lg)
                .height(52.dp),
            shape = DsShapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = DsColors.PrimaryDark)
        ) {
            if (isSaving) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp))
            } else {
                Text(stringResource(R.string.settings_save_policy), fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
    }
}


/**
 * Whether the Dashboard's « Objectif » shows the bonus (D13). In Solo the person holding the phone may be the owner,
 * who pays it; off, the objective is shown without it.
 */
@Composable
private fun ShowRewardSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.medium)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = DsSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = DsSpacing.md)) {
            Text(stringResource(R.string.settings_show_bonus), fontSize = DsTextSize.body, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
            Text(
                stringResource(if (checked) R.string.settings_show_bonus_on else R.string.settings_show_bonus_off),
                fontSize = DsTextSize.caption,
                color = DsColors.TextSecondary
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = DsTextSize.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = DsColors.TextSecondary,
        modifier = Modifier.padding(bottom = DsSpacing.xs)
    )
}

@Composable
private fun <T> SegmentedSelector(
    options: List<T>,
    selected: T,
    onSelected: (T) -> Unit,
    labelFor: (T) -> String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(DsColors.SurfaceSunken, DsShapes.pill)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val active = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(DsShapes.pill)
                    .background(if (active) DsColors.PrimaryDark else Color.Transparent)
                    .clickable { onSelected(option) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    labelFor(option),
                    fontSize = DsTextSize.caption,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) Color.White else DsColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TiersEditor(
    tiers: List<TierDraft>,
    onTiersChange: (List<TierDraft>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.md)) {
        SectionLabel(stringResource(R.string.settings_tiers_title))
        Text(
            stringResource(R.string.settings_tiers_hint),
            fontSize = DsTextSize.caption,
            color = DsColors.TextSecondary
        )

        tiers.forEachIndexed { index, tier ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DsColors.Surface, DsShapes.medium)
                    .border(1.dp, DsColors.Border, DsShapes.medium)
                    .padding(DsSpacing.md),
                verticalArrangement = Arrangement.spacedBy(DsSpacing.sm)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.settings_tier_n, index + 1),
                        fontSize = DsTextSize.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = DsColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (tiers.size > 1) {
                        IconButton(onClick = { onTiersChange(tiers.filterNot { it.id == tier.id }) }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_action_delete), tint = DsColors.Danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                DsFormField(
                    label = stringResource(R.string.settings_min_threshold_da),
                    value = tier.minThreshold,
                    onValueChange = { newVal ->
                        onTiersChange(tiers.map { if (it.id == tier.id) it.copy(minThreshold = newVal) else it })
                    },
                    placeholder = stringResource(R.string.settings_example, "300000"),
                    keyboardType = KeyboardType.Decimal,
                    amount = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.sm)) {
                    Box(modifier = Modifier.weight(1f)) {
                        DsFormField(
                            label = stringResource(R.string.settings_rate_percent),
                            value = tier.rewardRate,
                            onValueChange = { newVal ->
                                onTiersChange(tiers.map { if (it.id == tier.id) it.copy(rewardRate = newVal) else it })
                            },
                            placeholder = stringResource(R.string.settings_example, "3"),
                            keyboardType = KeyboardType.Decimal,
                            amount = true
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        DsFormField(
                            label = stringResource(R.string.settings_or_fixed_bonus_da),
                            value = tier.fixedBonus,
                            onValueChange = { newVal ->
                                onTiersChange(tiers.map { if (it.id == tier.id) it.copy(fixedBonus = newVal) else it })
                            },
                            placeholder = stringResource(R.string.settings_example, "20000"),
                            keyboardType = KeyboardType.Decimal,
                            amount = true
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { onTiersChange(tiers + TierDraft()) },
            modifier = Modifier.fillMaxWidth().height(44.dp),
            shape = DsShapes.medium
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = DsColors.Primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.settings_add_tier), fontSize = DsTextSize.bodySmall, fontWeight = FontWeight.SemiBold, color = DsColors.Primary)
        }
    }
}

@Composable
private fun DsFormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String = "",
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    /**
     * An amount or a rate: keeps what Amount.sanitizeInput leaves (the French keyboard's ',' read as '.') and shows
     * it the business's way, « 10 000 000 », while the value stays plain digits.
     */
    amount: Boolean = false,
) {
    val format = LocalMoneyFormatter.current.format
    Column {
        Text(label, fontSize = DsTextSize.bodySmall, color = DsColors.TextSecondary, modifier = Modifier.padding(bottom = DsSpacing.xs))
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(if (amount) Amount.sanitizeInput(it) else numberFieldInput(it, keyboardType)) },
            // The example reads like what will be typed: « Ex: 20 000 », not « Ex: 20000 »
            placeholder = {
                Text(
                    if (amount) placeholder.replace(Regex("[0-9.]+")) { AmountInputDisplay.of(it.value, format).text } else placeholder,
                    fontSize = DsTextSize.body,
                )
            },
            visualTransformation = if (amount) AmountVisualTransformation(format) else VisualTransformation.None,
            singleLine = true,
            isError = error.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().fieldTouchBounds(),
            shape = DsShapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next),
            colors = dsTextFieldColors(
                unfocusedBorderColor = DsColors.Border,
                focusedBorderColor = DsColors.Primary,
                errorBorderColor = DsColors.Danger
            )
        )
        if (error.isNotEmpty()) {
            Text(error, fontSize = DsTextSize.caption, color = DsColors.Danger, modifier = Modifier.padding(start = DsSpacing.xs, top = 2.dp))
        }
    }
}