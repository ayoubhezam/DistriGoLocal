package com.distrigo.app.data.print

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.distrigo.app.ui.components.ReceiptData
import com.distrigo.app.ui.components.ReceiptLineItem
import com.distrigo.app.ui.components.ReceiptPdfGenerator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * A sale with a remise as its receipts show it (docs/remise_plan.md, R3), saved for a human to look at:
 * `Android/data/com.distrigo.app/files/receipt-shots/` — the PDF's first page, and the printed receipt on 58 and 80 mm
 * paper, drawn exactly as the printer gets it. Made-up sale: nothing is printed and no data is touched.
 */
@RunWith(AndroidJUnit4::class)
class ReceiptRemiseImages {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val out = File(context.getExternalFilesDir(null), "receipt-shots").apply { deleteRecursively(); mkdirs() }

    // 10 × 110 + 2 × 750 = 2 600, 10 % off: 2 340 to pay, 1 000 paid
    private val receipt = ReceiptData(
        documentTitle = "Vente N° 27", referenceNumber = "V-6DED-000027", partyLabel = "Client", partyName = "Épicerie El Amel",
        dateLabel = "vendredi 04/12/2026", timeLabel = "14:32",
        items = listOf(
            ReceiptLineItem("Lait Candia 1L", 10.0, "carton", 110.0, 1100.0, nbColis = 10.0),
            ReceiptLineItem("Huile Elio 5L", 2.0, "carton", 750.0, 1500.0, nbColis = 2.0),
        ),
        total = 2340.0, paid = 1000.0, businessName = "DISTRONIQ", businessPhone = "0555 12 34 56",
        clientType = "Détail", clientSecteur = "Alger-Centre",
        remise = 260.0, remisePct = 10.0,
    )

    private fun save(bitmap: Bitmap, name: String) =
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test
    fun theReceiptsOfASaleWithARemise() = runBlocking {
        // The PDF, its first page at twice its size
        val pdf = ReceiptPdfGenerator.generate(context, receipt)
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    save(bitmap, "pdf")
                }
            }
        }
        // The printed receipt: the rasters the printer is sent, stacked
        for ((paper, name) in listOf(PaperProfile.MM58 to "thermal-58", PaperProfile.MM80 to "thermal-80")) {
            val rasters = ReceiptRasterizer.rasters(receipt, paper)
            val bitmap = Bitmap.createBitmap(rasters.maxOf { it.width }, rasters.sumOf { it.height }, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            var top = 0
            for (raster in rasters) {
                for (y in 0 until raster.height) for (x in 0 until raster.width) {
                    if (raster.isBlack(x, y)) bitmap.setPixel(x, top + y, Color.BLACK)
                }
                top += raster.height
            }
            save(bitmap, name)
        }
        assertEquals(3, out.listFiles()!!.size)
    }
}
