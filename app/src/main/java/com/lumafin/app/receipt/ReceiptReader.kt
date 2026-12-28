package com.lumafin.app.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.lumafin.app.ledger.ReceiptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class SharedReceipt(val text: String, val fingerprint: String, val fromDocument: Boolean, val mime: String = "text/plain")
object ReceiptReader {
    private const val LIMIT = 20 * 1024 * 1024
    private const val MAX_DIMENSION = 2400
    suspend fun read(context: Context, uri: Uri, mime: String): SharedReceipt = withContext(Dispatchers.IO) {
        require(uri.scheme == "content") { "Share a content document." }
        require(mime.startsWith("image/")||mime=="application/pdf")
        val file = File.createTempFile("receipt-", ".tmp", context.cacheDir)
        try {
            val input = requireNotNull(context.contentResolver.openInputStream(uri))
            input.use { source -> file.outputStream().use { output ->
                val buffer = ByteArray(32 * 1024); var total = 0
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count; require(total <= LIMIT) { "Receipt exceeds 20 MB." }
                    output.write(buffer, 0, count)
                }
            } }
            // A valid but unreadable document belongs in Review; an invalid or
            // oversized/page-limited file is a failed import, not a receipt.
            if(mime=="application/pdf"){
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use{descriptor->
                    PdfRenderer(descriptor).use{pdf->require(pdf.pageCount in 1..3){"Use a receipt PDF of at most three pages."}}
                }
            }else{
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeFile(file.path,bounds)
                require(bounds.outWidth>0&&bounds.outHeight>0){"Invalid image."}
            }
            val original=file.readBytes()
            val fingerprint=try{
                ReceiptParser.fingerprint(original).also{ReceiptVault.put(context,it,original)}
            }finally{original.fill(0)}
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            fun recognize(bitmap: Bitmap): String = try {
                Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 25, TimeUnit.SECONDS).text
            } finally { bitmap.recycle() }
            val result = try {
                if (mime == "application/pdf") {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { pdf ->
                            require(pdf.pageCount in 1..3) { "Use a receipt PDF of at most three pages." }
                            (0 until pdf.pageCount).joinToString("\n") { i ->
                                pdf.openPage(i).use { page ->
                                    val scale = minOf(2f, MAX_DIMENSION.toFloat() / maxOf(page.width, page.height))
                                    val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                                    bitmap.eraseColor(Color.WHITE)
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    recognize(bitmap)
                                }
                            }
                        }
                    }
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.path, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_DIMENSION) sample *= 2
                    val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }))
                    recognize(bitmap)
                }
            } catch (_: Exception) { "" } finally { recognizer.close() }
            SharedReceipt(result.take(12000), fingerprint, true, mime)
        } finally { file.delete() }
    }
}
