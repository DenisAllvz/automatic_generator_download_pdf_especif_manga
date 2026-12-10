package com.denisallvz.mangamanager.data

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Gera um PDF do capítulo baixado (como o app desktop), uma imagem por página. */
object PdfExport {
    suspend fun export(context: Context, mangaId: String, chapterId: String, target: Uri) = withContext(Dispatchers.IO) {
        val files = Library.pageFiles(mangaId, chapterId)
        require(files.isNotEmpty()) { "Capítulo sem páginas" }
        val document = PdfDocument()
        try {
            files.forEachIndexed { index, file ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 4000) sample *= 2 // só reduz imagens gigantes; páginas normais vão na resolução original
                val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return@forEachIndexed
                val page = document.startPage(PdfDocument.PageInfo.Builder(bitmap.width, bitmap.height, index + 1).create())
                page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                document.finishPage(page)
                bitmap.recycle()
            }
            context.contentResolver.openOutputStream(target)!!.use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }
}
