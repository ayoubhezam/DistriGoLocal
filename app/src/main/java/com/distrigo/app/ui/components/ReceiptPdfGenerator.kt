package com.distrigo.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.distrigo.app.data.model.Amount

object ReceiptPdfGenerator {

    private const val PAGE_WIDTH  = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN      = 32f

    // The logo fills a 34 pt square; 256 px across is over 500 dpi at that size, more than any
    // printer uses. See decodeLogo.
    private const val LOGO_TARGET_PX = 256

    private fun badgeLabel(documentTitle: String) =
        if (documentTitle.startsWith("V")) "REÇU DE VENTE" else "BON D'ACHAT"


    /**
     * Draws the receipt into a one-page PDF in the cache and returns the file.
     *
     * On [Dispatchers.IO]. Drawing the page, decoding the logo, generating the QR code and writing
     * the file used to run inside the button's click handler, on the main thread.
     */
    suspend fun generate(context: Context, receipt: ReceiptData): File =
        withContext(Dispatchers.IO) { render(context, receipt) }

    private fun render(context: Context, receipt: ReceiptData): File {
        val pdfDocument = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas

        val ink       = Color.rgb(20, 33, 61)
        val inkLight  = Color.rgb(27, 63, 207)
        val muted     = Color.rgb(100, 116, 139)
        val faint     = Color.rgb(226, 232, 240)
        val tableHead = Color.rgb(15, 30, 61)

        val businessName = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkLight; textSize = 20f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD) }
        val badgeText     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        val label         = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 10.5f }
        val labelR        = Paint(label).apply { textAlign = Paint.Align.RIGHT }
        val valueClose    = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f; textAlign = Paint.Align.LEFT }
        val valueR        = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f; textAlign = Paint.Align.RIGHT }
        val tableHeadTxt  = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 9f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD) }
        val tableHeadTxtR = Paint(tableHeadTxt).apply { textAlign = Paint.Align.RIGHT }
        val cellTxt       = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f }
        val cellMuted     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 10f }
        val cellMutedR    = Paint(cellMuted).apply { textAlign = Paint.Align.RIGHT }
        val cellBoldR     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkLight; textSize = 10.5f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        val totalLR       = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 16f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        val totalValR     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkLight; textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD); textAlign = Paint.Align.RIGHT }
        val wordsLabel    = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 9.5f }
        val wordsVal      = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD) }
        val thanks        = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inkLight; textSize = 10.5f; typeface = Typeface.create(Typeface.DEFAULT_BOLD, Typeface.BOLD) }
        val thanksSub     = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 9f }
        val linePaint     = Paint().apply { color = faint; strokeWidth = 1f }
        val tableBg       = Paint().apply { color = tableHead }
        val footerBg      = Paint().apply { color = Color.rgb(241, 245, 249) }

        val left  = MARGIN
        val right = PAGE_WIDTH - MARGIN
        var y = MARGIN + 20f

        var logoBmp: Bitmap? = null
        receipt.businessLogoPath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                logoBmp = decodeLogo(file)
                logoBmp?.let { canvas.drawBitmap(it, null, RectF(left, y - 22f, left + 34f, y + 12f), null) }
            }
        }
        canvas.drawText(receipt.businessName, left + 44f, y, businessName)

        val badge = badgeLabel(receipt.documentTitle)
        val badgeWidth = badgeText.measureText(badge) + 28f
        canvas.drawRoundRect(RectF(right - badgeWidth, y - 22f, right, y + 6f), 14f, 14f, tableBg)
        canvas.drawText(badge, right - badgeWidth / 2, y - 5f, badgeText)

        y += 30f
        canvas.drawLine(left, y, right, y, linePaint); y += 20f

        // ── Header info: us on the left, them on the right ──
        //
        // The two columns are drawn independently from a shared top, each advancing its own
        // cursor, and `y` is then set past whichever ran longer. Sharing one cursor — which is
        // what the single stacked list used to do — would step the right column down by the
        // left one's rows and leave the two interleaved down the page.
        val headerTop = y
        var yLeft  = y
        var yRight = y

        fun drawInfoLineLeft(labelText: String, valueText: String) {
            canvas.drawText("$labelText :", left, yLeft, label)
            val labelWidth = label.measureText("$labelText :")
            canvas.drawText(valueText, left + labelWidth + 8f, yLeft, valueClose)
            yLeft += 17f
        }

        fun drawInfoLineRight(labelText: String, valueText: String) {
            canvas.drawText(valueText, right, yRight, valueR)
            val valueWidth = valueR.measureText(valueText)
            canvas.drawText("$labelText :", right - valueWidth - 8f, yRight, labelR)
            yRight += 17f
        }

        val isVente = receipt.documentTitle.startsWith("V")

        drawInfoLineLeft("N°", receipt.referenceNumber)
        drawInfoLineLeft("Date", receipt.dateLabel)
        if (receipt.timeLabel.isNotBlank()) drawInfoLineLeft("Heure", receipt.timeLabel)
        drawInfoLineLeft("Téléphone", receipt.orDash(receipt.businessPhone))

        drawInfoLineRight(receipt.partyLabel, receipt.partyName)
        if (isVente) {
            drawInfoLineRight("Type", receipt.orDash(receipt.clientType))
            drawInfoLineRight("Secteur", receipt.orDash(receipt.clientSecteur))
        }

        y = maxOf(yLeft, yRight, headerTop) + 10f

        val colN      = left
        val colNom    = left + 30f
        val colNbCol  = left + 220f
        val colUnite  = left + 300f
        val colPU     = right - 110f
        val colTotal  = right

        canvas.drawRoundRect(RectF(left, y - 16f, right, y + 8f), 6f, 6f, tableBg)
        canvas.drawText("N°", colN + 4f, y, tableHeadTxt)
        canvas.drawText("Nom", colNom, y, tableHeadTxt)
        canvas.drawText("Nombre colis", colNbCol, y, tableHeadTxt)
        canvas.drawText("Unité/colis", colUnite, y, tableHeadTxt)
        canvas.drawText("Prix unitaire", colPU, y, tableHeadTxtR)
        canvas.drawText("Total", colTotal, y, tableHeadTxtR)
        y += 26f

        receipt.items.forEachIndexed { index, item ->
            canvas.drawText("${index + 1}", colN + 4f, y, cellMuted)
            canvas.drawText(item.name, colNom, y, cellTxt)
            canvas.drawText(nbColisText(item), colNbCol, y, cellMuted)
            canvas.drawText(unitePerColisText(item), colUnite, y, cellMuted)
            canvas.drawText(receipt.money.amount(item.unitPrice), colPU, y, cellMutedR)
            canvas.drawText(receipt.money.amount(item.totalPrice), colTotal, y, cellBoldR)

            val dividerY = y + 8f
            y += 24f
            if (index < receipt.items.lastIndex) {
                canvas.drawLine(left, dividerY, right, dividerY, linePaint)
            }
        }

        y += 14f
        canvas.drawLine(left, y, right, y, Paint().apply { color = inkLight; strokeWidth = 1.5f; alpha = 90 })
        y += 26f

        /** A line of the totals, right-aligned like the header's, at the totals' own height [y]. */
        fun drawTotalsLine(labelText: String, valueText: String) {
            canvas.drawText(valueText, right, y, valueR)
            val valueWidth = valueR.measureText(valueText)
            canvas.drawText("$labelText :", right - valueWidth - 8f, y, labelR)
            y += 17f
        }

        // ── With a remise (docs/remise_plan.md): the lines' total and what it takes off, above what is to be paid ──
        if (receipt.hasRemise) {
            drawTotalsLine("Total", receipt.money.da(receipt.gross))
            drawTotalsLine(receipt.remiseLabel, receipt.remiseText)
            y += 9f
        }

        // ── TOTAL (or NET À PAYER) — محاذاة يمين، متقاربة ──
        canvas.drawText(receipt.money.da(receipt.total), right, y, totalValR)
        val totalValWidth = totalValR.measureText(receipt.money.da(receipt.total))
        canvas.drawText(receipt.totalLabel, right - totalValWidth - 12f, y, totalLR)
        y += 22f

        // Under the total. They were drawn with the header's own height (drawInfoLineRight), so they printed in the
        // header under « Secteur », « Reste » running into the table's title bar (seen 2026-12-04, ReceiptRemiseImages)
        if (receipt.paid > 0 || !Amount.settled(receipt.balance - receipt.total)) {
            drawTotalsLine("Payé", receipt.money.da(receipt.paid))
            if (Amount.owing(receipt.balance)) drawTotalsLine("Reste", receipt.money.da(receipt.balance))
            else drawTotalsLine("Statut", "Réglé")
        }

        y += 8f
        canvas.drawText("Arrêté à la somme de :", left, y, wordsLabel); y += 14f
        canvas.drawText(receipt.amountInWords, left, y, wordsVal); y += 30f

        receipt.note?.takeIf { it.isNotBlank() }?.let {
            canvas.drawText("Note: $it", left, y, cellMuted); y += 24f
        }

        canvas.drawText("Signature", right - 90f, y, Paint(label).apply { textAlign = Paint.Align.LEFT })
        y += 34f
        canvas.drawLine(right - 90f, y, right, y, linePaint)

        y += 30f

        val footerHeight = 54f
        canvas.drawRoundRect(RectF(left, y, right, y + footerHeight), 10f, 10f, footerBg)
        canvas.drawText("Merci pour votre confiance !", left + 14f, y + 22f, thanks)
        canvas.drawText("À bientôt", left + 14f, y + 38f, thanksSub)

        val qrBitmap = QrCodeGenerator.generate(receipt.qrContent, 120)
        canvas.drawBitmap(qrBitmap, null, RectF(right - 44f, y + 6f, right - 6f, y + 48f), null)

        pdfDocument.finishPage(page)

        val dir = File(context.cacheDir, "receipts").apply { if (!exists()) mkdirs() }
        val safeName = receipt.documentTitle.replace(" ", "_").replace("#", "")
        val file = File(dir, "recu_${safeName}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(file).use { pdfDocument.writeTo(it) }
        pdfDocument.close()
        logoBmp?.recycle()

        return file
    }

    /**
     * The logo decoded no larger than it is drawn. A photo chosen as the logo used to be decoded
     * whole — tens of megabytes for a camera image — to fill a 34 pt square.
     */
    private fun decodeLogo(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = logoSampleSize(bounds.outWidth, bounds.outHeight, LOGO_TARGET_PX)
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)
    }

    /**
     * The largest power-of-two sample size that keeps both sides of a [width] × [height] image at
     * least [targetPx] — 1 when the image is already that small, so a small logo decodes as before.
     */
    internal fun logoSampleSize(width: Int, height: Int, targetPx: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= targetPx && height / (sample * 2) >= targetPx) sample *= 2
        return sample
    }

    fun getShareableUri(context: Context, file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}