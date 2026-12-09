package com.distrigo.app.ui.settings

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LocalOffer
import com.distrigo.app.ui.common.fieldTouchBounds
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Percent
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import com.distrigo.app.BuildConfig
import com.distrigo.app.R
import com.distrigo.app.core.locale.AppLanguage
import com.distrigo.app.ui.account.findActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.distrigo.app.core.format.MoneyFormat
import com.distrigo.app.core.format.MoneyFormatter
import com.distrigo.app.data.model.CostMethod
import com.distrigo.app.data.model.Quantity
import com.distrigo.app.ui.common.FittedText
import com.distrigo.app.ui.format.LocalMoneyFormatter
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.DsTopAppBar
import com.distrigo.app.ui.designsystem.DsTopBarLeading
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.distrigo.app.data.display.ProductView

/**
 * Paramètres, in sections (the owner's design, 2026-10-21): the account, the business's own rules and lists, the
 * display preferences, the data, and help. The preferences not built yet are shown, faded, « Bientôt disponible ».
 */
@Composable
fun ParametresScreen(
    onBack: () -> Unit,
    onAccount: () -> Unit,
    onLists: () -> Unit,
    onReceipt: () -> Unit,
    onCommission: () -> Unit,
    onExport: () -> Unit,
    onData: () -> Unit,
    onTrash: () -> Unit,
    onDiagnostics: () -> Unit,
) {
    BackHandler { onBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DsColors.SurfaceMuted)
    ) {
        DsTopAppBar(
            title   = stringResource(R.string.settings_title),
            leading = DsTopBarLeading.Back(onBack)
        )

        // Scrolls: the debug cards below the last entry used to fall off the bottom of the screen.
        Column(
            modifier            = Modifier.verticalScroll(rememberScrollState()).padding(DsSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.xl)
        ) {
            SettingsSection(stringResource(R.string.settings_section_account)) {
                SettingsRow(Icons.Outlined.Person, DsColors.Primary, stringResource(R.string.settings_account), stringResource(R.string.settings_account_sub), onClick = onAccount)
            }

            SettingsSection(stringResource(R.string.settings_section_activity)) {
                SettingsRow(
                    Icons.Outlined.Folder, DsColors.AccentViolet, stringResource(R.string.settings_lists),
                    stringResource(R.string.settings_lists_sub), onClick = onLists,
                )
                SettingsDivider()
                SettingsRow(
                    Icons.Outlined.Percent, DsColors.Primary, stringResource(R.string.settings_commission),
                    stringResource(R.string.settings_commission_sub), onClick = onCommission,
                )
                SettingsDivider()
                SettingsRow(Icons.Outlined.Receipt, DsColors.Success, stringResource(R.string.settings_receipts), stringResource(R.string.settings_receipts_sub), onClick = onReceipt)
                SettingsDivider()
                NegativeStockRow()
                SettingsDivider()
                CostMethodRow()
                SettingsDivider()
                RemiseMaxRow()
            }

            SettingsSection(stringResource(R.string.settings_section_preferences)) {
                MoneyFormatRow()
                SettingsDivider()
                LanguageRow()
                SettingsDivider()
                ProductViewRow()
                SettingsDivider()
                SettingsRow(Icons.Outlined.MonetizationOn, DsColors.Success, stringResource(R.string.settings_currency), enabled = false)
                SettingsDivider()
                SettingsRow(Icons.Outlined.Contrast, DsColors.Warning, stringResource(R.string.settings_theme), enabled = false)
                SettingsDivider()
                SettingsRow(Icons.Outlined.CalendarMonth, DsColors.Primary, stringResource(R.string.settings_date_format), enabled = false)
                SettingsDivider()
                SettingsRow(Icons.Outlined.Notifications, DsColors.AccentViolet, stringResource(R.string.settings_notifications), enabled = false)
            }

            SettingsSection(stringResource(R.string.settings_section_data)) {
                SettingsRow(Icons.Outlined.FileUpload, DsColors.Primary, stringResource(R.string.settings_export), stringResource(R.string.settings_export_sub), onClick = onExport)
                SettingsDivider()
                SettingsRow(
                    Icons.Outlined.CloudUpload, DsColors.Warning, stringResource(R.string.settings_backup),
                    stringResource(R.string.settings_backup_sub), onClick = onData,
                )
                SettingsDivider()
                SettingsRow(
                    Icons.Outlined.DeleteOutline, DsColors.Danger, stringResource(R.string.settings_trash),
                    stringResource(R.string.settings_trash_sub), onClick = onTrash,
                )
            }

            SettingsSection(stringResource(R.string.settings_section_support)) {
                SettingsRow(Icons.Outlined.BugReport, DsColors.TextSecondary, stringResource(R.string.settings_diagnostics), stringResource(R.string.settings_diagnostics_sub), onClick = onDiagnostics)
            }

            // Absent from release builds: BuildConfig.DEBUG is a compile-time false there.
            if (BuildConfig.DEBUG) {
                StressDataCard()
                Spacer(Modifier.height(DsSpacing.sm))
                PilotDebugCard()
            }
        }
    }
}

/**
 * "Autoriser le stock négatif": on, the dépôt may go below zero and the forms only warn; off (strict
 * stock), nothing can take the dépôt below zero — sales, chargements, pertes, supplier returns,
 * inventories, or undoing a document that brought stock in.
 */
@Composable
private fun NegativeStockRow(viewModel: StockSettingsViewModel = hiltViewModel()) {
    val allowNegative by viewModel.allowNegative.collectAsStateWithLifecycle()
    val pendingStrict by viewModel.pendingStrict.collectAsStateWithLifecycle()

    SettingsRow(
        icon     = Icons.Outlined.Inventory2,
        tint     = DsColors.Primary,
        title    = stringResource(R.string.settings_allow_negative),
        subtitle = stringResource(if (allowNegative == false) R.string.settings_allow_negative_off else R.string.settings_allow_negative_on),
        trailing = {
            Switch(
                checked         = allowNegative ?: true,
                enabled         = allowNegative != null,
                onCheckedChange = { viewModel.setAllowNegative(it) }
            )
        }
    )

    pendingStrict?.let { count ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelStrict() },
            title = { Text(stringResource(R.string.settings_strict_title)) },
            text  = {
                Text(
                    pluralStringResource(R.plurals.settings_strict_body, count, count)
                )
            },
            confirmButton = { TextButton(onClick = { viewModel.confirmStrict() }) { Text(stringResource(R.string.settings_disable)) } },
            dismissButton = { TextButton(onClick = { viewModel.cancelStrict() }) { Text(stringResource(R.string.common_action_cancel)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/** The title of each way a product's cost follows the bons received. */
private val CostMethod.title: Int get() = when (this) {
    CostMethod.WEIGHTED_AVERAGE -> R.string.settings_cost_cmup
    CostMethod.LAST_PURCHASE    -> R.string.settings_cost_last
}

/**
 * « Coût des produits » (FIN-04): weighted average or last purchase price. Each choice shows what it does to the
 * same example — 100 held at 50, 100 received at 60 — worked out by [CostMethod.costAfter] itself, in the user's money
 * format. A choice applies from the next receipt.
 */
@Composable
private fun CostMethodRow(viewModel: CostMethodSettingsViewModel = hiltViewModel()) {
    val current by viewModel.method.collectAsStateWithLifecycle()
    val money = LocalMoneyFormatter.current
    var choosing by remember { mutableStateOf(false) }

    SettingsRow(
        icon     = Icons.Outlined.Calculate,
        tint     = DsColors.Success,
        title    = stringResource(R.string.settings_cost_method),
        subtitle = current?.let { stringResource(it.title) } ?: "",
        onClick  = { if (current != null) choosing = true },
    )

    val selected = current
    if (choosing && selected != null) {
        val held = stringResource(R.string.settings_cost_lot, Quantity.format(COST_SAMPLE_QTY), money.da(COST_SAMPLE_HELD))
        val received = stringResource(R.string.settings_cost_lot, Quantity.format(COST_SAMPLE_QTY), money.da(COST_SAMPLE_RECEIVED))
        val examples = CostMethod.entries.associateWith { method ->
            val cost = money.da(method.costAfter(COST_SAMPLE_QTY, COST_SAMPLE_HELD, COST_SAMPLE_QTY, COST_SAMPLE_RECEIVED))
            stringResource(R.string.settings_cost_example, held, received, cost)
        }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.settings_cost_method)) },
            text  = {
                Column {
                    Text(stringResource(R.string.settings_cost_method_body), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    Spacer(Modifier.height(DsSpacing.sm))
                    CostMethod.entries.forEach { method ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .clickable {
                                    viewModel.choose(method)
                                    choosing = false
                                }
                                .padding(vertical = DsSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = method == selected, onClick = null)
                            Spacer(Modifier.width(DsSpacing.sm))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(method.title),
                                    fontSize   = DsTextSize.body,
                                    fontWeight = if (method == selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color      = DsColors.TextPrimary
                                )
                                // One line each, all three at the same size
                                FittedText(
                                    text = examples.getValue(method), fitTo = examples.values.toList(),
                                    fontSize = DsTextSize.caption, modifier = Modifier.fillMaxWidth(), color = DsColors.TextSecondary,
                                    fontWeight = null, textAlign = null, minScale = 0.6f, tabular = false,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.common_action_close)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/**
 * « Remise maximale » (docs/remise_plan.md, D4): the largest remise a sale may carry, in % of its lines, or no limit.
 * The sale forms say so on the remise field and the repository refuses past it; a sale already saved keeps its remise.
 * For everyone for now: reps will have their own switch with roles.
 */
@Composable
private fun RemiseMaxRow(viewModel: RemiseSettingsViewModel = hiltViewModel()) {
    val current by viewModel.maximum.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }

    SettingsRow(
        icon     = Icons.Outlined.LocalOffer,
        tint     = DsColors.AccentTeal,
        title    = stringResource(R.string.settings_remise_max),
        subtitle = current?.let { max ->
            max.percent?.let { stringResource(R.string.settings_remise_max_value, com.distrigo.app.core.format.percentText(com.distrigo.app.data.model.Remise.percentFigure(it))) }
                ?: stringResource(R.string.settings_remise_max_none)
        } ?: "",
        onClick  = { if (current != null) editing = true },
    )

    val shown = current
    if (editing && shown != null) {
        var text by remember { mutableStateOf(shown.percent?.let(com.distrigo.app.data.model.Amount::inputText).orEmpty()) }
        // Blank is « Sans limite »; otherwise a percentage from 0 (no remise at all) to 100
        val typed = com.distrigo.app.data.model.Amount.parse(text)
        val valid = text.isBlank() || (typed != null && typed <= 100.0)
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.settings_remise_max)) },
            text  = {
                Column {
                    Text(stringResource(R.string.settings_remise_max_body), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    Spacer(Modifier.height(DsSpacing.sm))
                    androidx.compose.material3.OutlinedTextField(
                        value           = text,
                        onValueChange   = { text = com.distrigo.app.data.model.Amount.sanitizeInput(it) },
                        label           = { Text(stringResource(R.string.settings_remise_max_field)) },
                        placeholder     = { Text(stringResource(R.string.settings_remise_max_none)) },
                        singleLine      = true,
                        isError         = !valid,
                        supportingText  = if (!valid) { { Text(stringResource(R.string.settings_remise_max_invalid)) } } else null,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        modifier        = Modifier.fillMaxWidth().fieldTouchBounds(),
                        colors          = com.distrigo.app.ui.designsystem.dsTextFieldColors(unfocusedBorderColor = DsColors.Border, focusedBorderColor = DsColors.Primary)
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    viewModel.set(if (text.isBlank()) null else typed)
                    editing = false
                }) { Text(stringResource(R.string.common_action_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.common_action_cancel)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/** The example every cost method is shown on: 100 held at 50, 100 received at 60. */
private const val COST_SAMPLE_QTY = 100.0
private const val COST_SAMPLE_HELD = 50.0
private const val COST_SAMPLE_RECEIVED = 60.0

/** The amount every format is shown with, so the three can be told apart at a glance. */
private const val MONEY_FORMAT_SAMPLE = 1_236_790.5

/**
 * "Format des montants": spaces, commas or dots between the thousands. The row shows the current
 * format on a sample amount; the dialog shows each choice the same way, and applies it on tap.
 */
@Composable
private fun MoneyFormatRow(viewModel: MoneyFormatSettingsViewModel = hiltViewModel()) {
    val current by viewModel.format.collectAsStateWithLifecycle()
    var choosing by remember { mutableStateOf(false) }

    SettingsRow(
        icon     = Icons.Outlined.Payments,
        tint     = DsColors.Primary,
        title    = stringResource(R.string.settings_money_format),
        subtitle = current?.let { MoneyFormatter.of(it).da(MONEY_FORMAT_SAMPLE) } ?: "",
        onClick  = { if (current != null) choosing = true },
    )

    val selected = current
    if (choosing && selected != null) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.settings_money_format)) },
            text  = {
                Column {
                    Text(
                        stringResource(R.string.settings_money_format_body),
                        fontSize = DsTextSize.caption,
                        color    = DsColors.TextSecondary
                    )
                    Spacer(Modifier.height(DsSpacing.sm))
                    MoneyFormat.entries.forEach { format ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .clickable {
                                    viewModel.choose(format)
                                    choosing = false
                                }
                                .padding(vertical = DsSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = format == selected, onClick = null)
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(
                                MoneyFormatter.of(format).da(MONEY_FORMAT_SAMPLE),
                                fontSize   = DsTextSize.body,
                                fontWeight = if (format == selected) FontWeight.SemiBold else FontWeight.Normal,
                                color      = DsColors.TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.common_action_close)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/**
 * « Langue »: French or Arabic on this phone (AppLanguage). Choosing one rebuilds the screens in it; each language is
 * named in itself, so it reads whatever the app is in.
 */
@Composable
private fun LanguageRow() {
    val context = LocalContext.current
    val current = remember { AppLanguage.current(context) }
    var choosing by remember { mutableStateOf(false) }

    SettingsRow(
        icon     = Icons.Outlined.Language,
        tint     = DsColors.AccentSky,
        title    = stringResource(R.string.settings_language_title),
        subtitle = current.endonym,
        onClick  = { choosing = true },
    )

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.settings_language_dialog_title)) },
            text  = {
                Column {
                    Text(stringResource(R.string.settings_language_dialog_note), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    Spacer(Modifier.height(DsSpacing.sm))
                    AppLanguage.entries.forEach { language ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .clickable {
                                    choosing = false
                                    if (language != current) context.findActivity()?.let { AppLanguage.set(it, language) }
                                }
                                .padding(vertical = DsSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = language == current, onClick = null)
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(
                                language.endonym,
                                fontSize   = DsTextSize.body,
                                fontWeight = if (language == current) FontWeight.SemiBold else FontWeight.Normal,
                                color      = DsColors.TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.common_action_close)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/**
 * « Vue par défaut des produits » (docs/product_grid_plan.md): Liste or Grille, the view Produits, Stock Camion and the
 * form pickers open in. This phone's, as « Langue » is (G-D2); applied on tap, as the choices above are.
 */
@Composable
private fun ProductViewRow(viewModel: ProductViewSettingsViewModel = hiltViewModel()) {
    val current by viewModel.view.collectAsStateWithLifecycle()
    ProductViewSetting(current = current, onChoose = viewModel::choose)
}

/** The row and its dialog, apart from where the choice is kept — so ProductViewScreenshots draws them as they are. */
@Composable
internal fun ProductViewSetting(current: ProductView, onChoose: (ProductView) -> Unit) {
    var choosing by remember { mutableStateOf(false) }

    SettingsRow(
        icon     = Icons.Outlined.GridView,
        tint     = DsColors.AccentViolet,
        title    = stringResource(R.string.settings_product_view),
        subtitle = stringResource(current.labelRes),
        onClick  = { choosing = true },
    )

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.settings_product_view)) },
            text  = {
                Column {
                    Text(stringResource(R.string.settings_product_view_note), fontSize = DsTextSize.caption, color = DsColors.TextSecondary)
                    Spacer(Modifier.height(DsSpacing.sm))
                    ProductView.entries.forEach { view ->
                        val chosen = view == current
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(DsShapes.medium)
                                .clickable {
                                    onChoose(view)
                                    choosing = false
                                }
                                .padding(vertical = DsSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = chosen, onClick = null)
                            Spacer(Modifier.width(DsSpacing.sm))
                            Icon(view.icon, contentDescription = null, tint = if (chosen) DsColors.PrimaryDark else DsColors.TextSecondary, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(DsSpacing.sm))
                            Text(
                                stringResource(view.labelRes),
                                fontSize   = DsTextSize.body,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                color      = DsColors.TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.common_action_close)) } },
            containerColor    = DsColors.Surface,
            titleContentColor = DsColors.TextPrimary,
            textContentColor  = DsColors.TextSecondary
        )
    }
}

/** « Liste » / « Grille »: the words the list / grid switch says, so the setting and the switch read alike. */
private val ProductView.labelRes: Int
    get() = when (this) {
        ProductView.LIST -> R.string.products_cd_view_list
        ProductView.GRID -> R.string.products_cd_view_grid
    }

private val ProductView.icon: ImageVector
    get() = when (this) {
        ProductView.LIST -> Icons.AutoMirrored.Outlined.ViewList
        ProductView.GRID -> Icons.Outlined.GridView
    }
