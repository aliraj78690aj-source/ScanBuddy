package com.scanbuddy.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfExporter {

    /** Writes each scanned page as one PDF page (595pt wide, height follows the page ratio). */
    fun export(context: Context, pages: List<Bitmap>): File {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "ScanBuddy_$stamp.pdf")

        val doc = PdfDocument()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        pages.forEachIndexed { i, bmp ->
            val w = 595
            val h = (w * bmp.height.toFloat() / bmp.width).toInt()
            val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
            page.canvas.drawBitmap(bmp, null, Rect(0, 0, w, h), paint)
            doc.finishPage(page)
        }
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }
}
