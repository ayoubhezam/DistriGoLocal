package com.distrigo.app.ui.components

import com.distrigo.app.R
import com.distrigo.app.ui.common.formatQty
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import com.distrigo.app.ui.designsystem.DsColors
import com.distrigo.app.data.model.Amount
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareOptionsSheet(
    receipt   : ReceiptData,
    onDismiss : () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var exportingPdf by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState       = sheetState,
        containerColor   = Color.White
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).padding(bottom = 24.dp)) {
            Text(
                androidx.compose.ui.res.stringResource(R.string.receipt_share),
                fontSize   = 15.sp,
                fontWeight = FontWeight.Bold,
                color      = DsColors.TextPrimary,
                modifier   = Modifier.padding(bottom = 12.dp)
            )

            ShareOptionRow(
                iconBg   = DsColors.WhatsApp,
                iconTint = Color.White,
                title    = "WhatsApp",
                subtitle = androidx.compose.ui.res.stringResource(R.string.receipt_share_whatsapp),
                icon     = { WhatsAppIcon(tint = Color.White) },
                onClick  = {
                    shareViaWhatsApp(context, receipt)
                    onDismiss()
                }
            )

            ShareOptionRow(
                iconBg   = DsColors.DangerLight,
                iconTint = DsColors.Danger,
                title    = androidx.compose.ui.res.stringResource(R.string.receipt_export_pdf),
                subtitle = androidx.compose.ui.res.stringResource(R.string.receipt_export_pdf_sub),
                icon     = { Icon(Icons.Default.Description, contentDescription = null, tint = DsColors.Danger, modifier = Modifier.size(20.dp)) },
                onClick  = {
                    // The PDF now takes a moment to generate off the main thread; a second tap in
                    // that moment would make a second file and open a second share. The sheet still
                    // closes only once the share has opened, as before.
                    if (!exportingPdf) {
                        exportingPdf = true
                        scope.launch {
                            sharePdfFile(context, receipt)
                            onDismiss()
                        }
                    }
                }
            )

            ShareOptionRow(
                iconBg   = DsColors.SurfaceSunken,
                iconTint = DsColors.TextSecondary,
                title    = androidx.compose.ui.res.stringResource(R.string.receipt_copy_text),
                subtitle = androidx.compose.ui.res.stringResource(R.string.receipt_copy_text_sub),
                icon     = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = DsColors.TextSecondary, modifier = Modifier.size(19.dp)) },
                onClick  = {
                    copyReceiptAsText(context, receipt)
                    onDismiss()
                }
            )
        }
    }
}

@Composable
private fun ShareOptionRow(
    iconBg   : Color,
    iconTint : Color,
    title    : String,
    subtitle : String,
    icon     : @Composable () -> Unit,
    onClick  : () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier         = Modifier.size(44.dp).clip(CircleShape).background(iconBg),
            contentAlignment = Alignment.Center
        ) { icon() }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = DsColors.TextPrimary)
            Text(subtitle, fontSize = 12.sp, color = DsColors.TextSecondary)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = DsColors.TextTertiary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun WhatsAppIcon(tint: Color) {
    // استخدام أيقونة نصية بسيطة بدل الاعتماد على شعار WhatsApp نفسه (حقوق الملكية الفكرية)
    Text("W", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = tint)
}

// ── منطق المشاركة الفعلي ──

private fun receiptAsPlainText(receipt: ReceiptData): String {
    val money = receipt.money
    val sb = StringBuilder()
    sb.appendLine("*${receipt.businessName}*")
    sb.appendLine(receipt.documentTitle)
    sb.appendLine("${receipt.partyLabel}: ${receipt.partyName}")
    sb.appendLine("Date: ${receipt.dateLabel}")
    sb.appendLine("—".repeat(20))
    receipt.items.forEach { item ->
        sb.appendLine("${item.name}")
        sb.appendLine("  ${formatQty(item.quantity)} ${item.unitLabel} × ${money.da(item.unitPrice)} = ${money.da(item.totalPrice)}")
    }
    sb.appendLine("—".repeat(20))
    if (receipt.hasRemise) {
        sb.appendLine("Total: ${money.da(receipt.gross)}")
        sb.appendLine("${receipt.remiseLabel}: ${receipt.remiseText}")
    }
    sb.appendLine("${receipt.totalLabel}: ${money.da(receipt.total)}")
    sb.appendLine("Payé: ${money.da(receipt.paid)}")
    if (Amount.owing(receipt.balance)) sb.appendLine("Reste: ${money.da(receipt.balance)}")
    else sb.appendLine("Statut: Réglé")
    receipt.note?.takeIf { it.isNotBlank() }?.let { sb.appendLine("Note: $it") }
    return sb.toString()
}

private fun shareViaWhatsApp(context: Context, receipt: ReceiptData) {
    val text = receiptAsPlainText(receipt)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        setPackage("com.whatsapp")
    }
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        // WhatsApp غير مثبَّت — نرجع لقائمة مشاركة عامة
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(fallback, context.getString(R.string.receipt_share_via)))
        Toast.makeText(context, context.getString(R.string.receipt_no_whatsapp), Toast.LENGTH_SHORT).show()
    }
}

private suspend fun sharePdfFile(context: Context, receipt: ReceiptData) {
    val file = ReceiptPdfGenerator.generate(context, receipt)
    val uri  = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.receipt_share_the_pdf)))
}

private fun copyReceiptAsText(context: Context, receipt: ReceiptData) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Reçu", receiptAsPlainText(receipt)))
    Toast.makeText(context, context.getString(R.string.receipt_copied), Toast.LENGTH_SHORT).show()
}