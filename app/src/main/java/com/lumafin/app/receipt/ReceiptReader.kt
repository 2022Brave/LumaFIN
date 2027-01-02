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
import com.lumafin.app.ledger.ReceiptRecognition
import com.lumafin.app.ledger.ReceiptCapture
import com.lumafin.app.ledger.ReceiptLayout
import android.graphics.Matrix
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
            SharedReceipt(recognizeFile(file,mime,caption,false,System.currentTimeMillis()),fingerprint,true,mime)
        } finally { file.delete() }
    }
    suspend fun retry(context:Context,capture:ReceiptCapture):SharedReceipt=withContext(Dispatchers.IO){
        require(capture.hasAttachment)
        val bytes=ReceiptVault.read(context,capture.fingerprint)
        val file=File.createTempFile("receipt-retry-",".tmp",context.cacheDir)
        try{
            require(ReceiptParser.fingerprint(bytes)==capture.fingerprint){"Original fingerprint mismatch"}
            file.writeBytes(bytes)
            SharedReceipt(recognizeFile(file,capture.mime,"",true,capture.capturedAt),capture.fingerprint,true,capture.mime)
        }finally{bytes.fill(0);file.delete()}
    }

    private fun recognizeFile(file:File,mime:String,caption:String,enhanced:Boolean,at:Long):String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            fun recognize(bitmap: Bitmap): String = try {
                fun scan(image:Bitmap):List<String> = runCatching{
                    val result=Tasks.await(recognizer.process(InputImage.fromBitmap(image,0)),10,TimeUnit.SECONDS)
                    val original=result.text
                    val rows=ReceiptLayout.readingRows(result.textBlocks.flatMap{block->block.lines.mapNotNull{line->
                        line.boundingBox?.let{ReceiptLayout.Line(line.text,it.left,it.top,it.bottom)}
                    }})
                    // Alternate layout only for the specific PhonePe share
                    // screen; do not combine tokens from separate OCR passes.
                    if(Regex("(?i)Phone[ \\t]*Pe[ \\t]+(?:transaction|txn)[ \\t]+ID").containsMatchIn(rows))
                        listOf(original,rows).distinct()
                    else listOf(original)
                }.getOrDefault(listOf(""))
                val firstPasses=scan(bitmap)
                val first=ReceiptRecognition.choose(firstPasses,at=at)
                // A clear non-payment invoice need not be rescanned. A
                // plausible settled receipt always gets a contrast pass;
                // user captions cannot qualify the original for fast-path.
                if(!enhanced && !ReceiptParser.explicitSuccess(first) &&
                    ReceiptParser.parse(first).amount.isNotBlank() &&
                    ReceiptDetails.suggest(first).merchant.isNotBlank() &&
                    (PaymentReference.extract(first).isNotBlank() || !first.contains("UPI",true))) ReceiptRecognition.chooseForCapture(firstPasses,at)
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
                    val passes=(firstPasses+second).distinct().toMutableList()
                    if(enhanced&&ReceiptParser.parse(ReceiptRecognition.choose(passes,at=at)).amount.isBlank()){
                        // Explicit retry may fix sideways scans. Recheck both orientations;
                        // competing readable amounts/references must remain in review.
                        for(angle in listOf(90f,270f)){
                            val rotated=Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,Matrix().apply{postRotate(angle)},true)
                            try{passes.addAll(scan(rotated))}finally{if(rotated!==bitmap)rotated.recycle()}
                        }
                    }
                    // The caption is appended once for the document, not each PDF page.
                    val chosen=ReceiptRecognition.chooseForCapture(passes,at)
                    chosen

                }
            } finally { bitmap.recycle() }
            val result = try {
                if (mime == "application/pdf") {
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                        PdfRenderer(descriptor).use { pdf ->
                            require(pdf.pageCount in 1..3) { "Use a receipt PDF of at most three pages." }
                            (0 until pdf.pageCount).map { i ->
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
                    listOf(recognize(bitmap))
                }
            } catch (_: Exception) { emptyList() } finally { recognizer.close() }
            return ReceiptRecognition.document(result,caption,at)
    }
}

