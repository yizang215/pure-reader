package com.purereader.app.engine.parser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File

object PdfBookParser {

    data class PdfInfo(
        val totalPages: Int,
        val coverBytes: ByteArray?
    )

    fun inspectPdf(pdfFile: File): PdfInfo {
        var totalPages = 0
        var coverBytes: ByteArray? = null
        ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                totalPages = renderer.pageCount
                if (totalPages > 0) {
                    renderer.openPage(0).use { page ->
                        val targetW = 360
                        val targetH = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * targetW)
                            .toInt().coerceIn(240, 720)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val baos = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                        coverBytes = baos.toByteArray()
                        bmp.recycle()
                    }
                }
            }
        }
        return PdfInfo(totalPages, coverBytes)
    }
}
