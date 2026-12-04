package com.distrigo.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.distrigo.app.R
import com.distrigo.app.core.format.MoneyFormatter
import com.distrigo.app.core.format.percentText
import com.distrigo.app.data.model.Amount
import com.distrigo.app.data.model.Remise
import com.distrigo.app.ui.designsystem.BrandChips
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.ui.designsystem.DsShapes
import com.distrigo.app.ui.designsystem.DsSpacing
import com.distrigo.app.ui.designsystem.DsTextSize
import com.distrigo.app.ui.designsystem.dsTextFieldColors
import com.distrigo.app.ui.format.LocalMoneyFormatter

/**
 * A bon's totals under its lines, above « Montant payé » (docs/remise_plan.md, D3).
 *
 * No remise: the single « Total » row, as before, with the remise field under it. With one: « Total » (the lines'),
 * « − Remise » (with its percentage when typed as one) and « Net à payer », what the payment, the reste and
 * « Confirmer » count on. A Timbre would add « Total après remise » and its own line between the remise and « Net à
 * payer »; it is not built.
 *
 * [remise] is the form's ([Remise.entry]); [maximumPercent] only words the field's error, the entry already holds it.
 */
@Composable
fun DocumentTotals(
    remise: Remise.Entry,
    maximumPercent: Double?,
    onRemiseInputChange: (String) -> Unit,
    onRemiseIsPercentChange: (Boolean) -> Unit,
) {
    val money = LocalMoneyFormatter.current
    val taken = remise.applied.amount > 0
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (taken) {
            LineRow(stringResource(R.string.common_label_total), money.da(remise.gross))
        } else {
            TotalRow(stringResource(R.string.common_label_total), money.da(remise.gross))
        }
        RemiseField(remise, maximumPercent, onRemiseInputChange, onRemiseIsPercentChange)
        if (taken) {
            val percent = remise.applied.percent
            LineRow(
                label = if (percent != null) stringResource(R.string.common_remise_line_percent, percentText(Remise.percentFigure(percent)))
                        else stringResource(R.string.common_remise_line),
                value = stringResource(R.string.common_remise_minus_amount, money.da(remise.applied.amount)),
                valueColor = DsColors.Success,
            )
            TotalRow(stringResource(R.string.common_net_to_pay), money.da(remise.net))
        }
    }
}

/** « Remise », its field and DA | %, and what is wrong with it, if anything. */
@Composable
private fun RemiseField(
    remise: Remise.Entry,
    maximumPercent: Double?,
    onInputChange: (String) -> Unit,
    onIsPercentChange: (Boolean) -> Unit,
) {
    val error = remiseError(remise, maximumPercent)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = DsSpacing.xs)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.common_remise),
                fontSize   = DsTextSize.body,
                fontWeight = FontWeight.Medium,
                color      = DsColors.TextPrimary,
                modifier   = Modifier.weight(1f)
            )
            OutlinedTextField(
                value           = remise.input,
                // As « Montant payé »: ',' or '.', two decimals, in DA and in % alike
                onValueChange   = { raw -> onInputChange(Amount.sanitizeInput(raw)) },
                placeholder     = { Text("0", fontSize = DsTextSize.body, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) },
                modifier        = Modifier.width(120.dp).fieldTouchBounds(),
                shape           = DsShapes.small,
                singleLine      = true,
                isError         = error != null,
                textStyle       = androidx.compose.material3.LocalTextStyle.current.copy(textAlign = TextAlign.End),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                colors          = dsTextFieldColors(unfocusedBorderColor = DsColors.Border, focusedBorderColor = DsColors.Primary)
            )
            Spacer(Modifier.width(DsSpacing.sm))
            BrandChips(
                options  = listOf(false to MoneyFormatter.CURRENCY, true to "%"),
                selected = remise.isPercent,
                onSelect = onIsPercentChange
            )
        }
        if (error != null) {
            Text(error, fontSize = DsTextSize.caption, color = DsColors.Danger, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** What the field says is wrong; null when it may be saved. The repository refuses the same on save. */
@Composable
private fun remiseError(remise: Remise.Entry, maximumPercent: Double?): String? = when {
    remise.unreadable -> stringResource(R.string.common_remise_invalid)
    else -> when (remise.problem) {
        null -> null
        Remise.Problem.NEGATIVE -> stringResource(R.string.error_remise_negative)
        Remise.Problem.PERCENT_OVER_100 -> stringResource(R.string.error_remise_percent_over_100, percentText("100"))
        Remise.Problem.OVER_TOTAL -> stringResource(R.string.error_remise_over_total)
        Remise.Problem.OVER_MAXIMUM -> stringResource(R.string.error_remise_over_maximum, percentText(Remise.percentFigure(maximumPercent ?: 0.0)))
    }
}

/** The amount everything after it counts on: the bon's « Total », or « Net à payer » once a remise is taken off. */
@Composable
private fun TotalRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DsShapes.medium)
            .background(DsColors.PrimaryLight)
            .padding(horizontal = DsSpacing.lg, vertical = DsSpacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment     = Alignment.CenterVertically
    ) {
        Text(label, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.Bold, color = DsColors.PrimaryDark)
        Text(value, fontSize = DsTextSize.headline, fontWeight = FontWeight.ExtraBold, color = DsColors.PrimaryDark)
    }
}

/** A step on the way to « Net à payer »: the lines' total, then what the remise takes off. */
@Composable
private fun LineRow(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color = DsColors.TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = DsSpacing.lg, vertical = DsSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment     = Alignment.CenterVertically
    ) {
        Text(label, fontSize = DsTextSize.body, color = DsColors.TextSecondary)
        Text(value, fontSize = DsTextSize.bodyLarge, fontWeight = FontWeight.SemiBold, color = valueColor)
    }
}
