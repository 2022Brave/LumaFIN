package com.lumafin.app.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.lumafin.app.ledger.ReceiptParser
import com.lumafin.app.ledger.ReceiptDetails
import com.lumafin.app.ledger.PaymentReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class SharedReceipt(val text: String, val fingerprint: String, val fromDocument: Boolean, val mime: String = "text/plain")
object ReceiptReader {
    private const val LIMIT = 20 * 1024 * 1024
    private const val MAX_DIMENSION = 2400
    suspend fun read(context: Context, uri: Uri, mime: String, caption:String=""): SharedReceipt = withContext(Dispatchers.IO) {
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
            val note=caption.take(2000).trim()
            fun withCaption(text:String)=listOf(text,note).filter{it.isNotBlank()}.distinct().joinToString("\n").take(12000)
            fun grade(text:String):Int {
                val combined=withCaption(text)
                val parsed=ReceiptParser.parse(combined)
                return (if(parsed.amount.isNotBlank()) 8 else 0) +
                    (if(ReceiptParser.explicitSuccess(combined)) 4 else 0) +
                    (if(PaymentReference.extract(combined).isNotBlank()) 3 else 0) +
                    (if(ReceiptDetails.suggest(combined).merchant.isNotBlank()) 2 else 0) + (text.length.coerceAtMost(500)/100)
            }
            fun recognize(bitmap: Bitmap): String = try {
                fun scan(image:Bitmap)=runCatching{
                    Tasks.await(recognizer.process(InputImage.fromBitmap(image,0)),15,TimeUnit.SECONDS).text
                }.getOrDefault("")
                val first=scan(bitmap)
                val combined=withCaption(first)
                if(ReceiptParser.parse(combined).amount.isNotBlank() && ReceiptDetails.suggest(combined).merchant.isNotBlank() &&
                    (PaymentReference.extract(combined).isNotBlank() || !combined.contains("UPI",true))) first
                else {
                    // Dark-on-dark and low-resolution receipts fail the default pass.
                    // Invert dark backgrounds and stretch grayscale contrast with a bounded upsample.
                    val step=maxOf(1,minOf(bitmap.width,bitmap.height)/24)
                    var sum=0L;var count=0
                    for(y in 0 until bitmap.height step step) for(x in 0 until bitmap.width step step){
                        val c=bitmap.getPixel(x,y)
                        sum+=(Color.red(c)*.2126+Color.green(c)*.7152+Color.blue(c)*.0722).toLong();count++
                    }
                    val dark=sum/count.coerceAtLeast(1)<128
                    val contrast=if(dark)-1.28f else 1.28f
                    val offset=128f-contrast*128f
                    val r=.2126f*contrast;val g=.7152f*contrast;val b=.0722f*contrast
                    val matrix=ColorMatrix(floatArrayOf(r,g,b,0f,offset,r,g,b,0f,offset,r,g,b,0f,offset,0f,0f,0f,1f,0f))
                    val scale=minOf(2f,MAX_DIMENSION.toFloat()/maxOf(bitmap.width,bitmap.height))
                    val retry=Bitmap.createBitmap((bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                    val second=try{
                        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{colorFilter=ColorMatrixColorFilter(matrix)}
                        Canvas(retry).drawBitmap(bitmap,null,android.graphics.Rect(0,0,retry.width,retry.height),paint)
                        scan(retry)
                    }finally{retry.recycle()}
                    val a=ReceiptParser.parse(withCaption(first)).amount
                    val bAmount=ReceiptParser.parse(withCaption(second)).amount
                    if(a.isNotBlank()&&bAmount.isNotBlank()&&a!=bAmount) "OCR amount conflict; view original receipt"
                    else if(grade(second)>grade(first))second else first
                }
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
            SharedReceipt(if(result.contains("OCR amount conflict")) "OCR amount conflict; view original receipt" else withCaption(result), fingerprint, true, mime)
        } finally { file.delete() }
    }
}
