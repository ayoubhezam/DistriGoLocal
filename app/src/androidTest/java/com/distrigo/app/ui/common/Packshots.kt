package com.distrigo.app.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.distrigo.app.data.image.ImageStore
import java.io.ByteArrayOutputStream

/**
 * Stand-ins for product photos in the screenshot tests: a coloured pack with its name on it, kept as the app keeps any
 * photo (ImageStore, by content, so drawing one twice stores it once). Returns its reference, for `image_uri`.
 */
object Packshots {
    fun put(context: Context, label: String, color: Int): String? {
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(android.graphics.Color.WHITE)
            drawRoundRect(60f, 40f, 240f, 360f, 24f, 24f, Paint().apply { this.color = color })
            drawText(label, 150f, 210f, Paint().apply {
                this.color = android.graphics.Color.WHITE; textSize = 40f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
            })
        }
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        return ImageStore.put(context, jpeg)
    }
}
