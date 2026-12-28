package com.lumafin.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import com.lumafin.app.receipt.ReceiptVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun stamp(epoch:Long)=Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss"))
@Composable internal fun ReceiptCaptureMetadata(capture:ReceiptCapture) {
    Text("Shared: ${stamp(capture.capturedAt)}",style=MaterialTheme.typography.bodySmall,color=muted)
    Text(capture.paymentAt?.let { "Receipt payment time (as printed): ${stamp(it)}" } ?: "Payment time not printed; log time uses capture time.",style=MaterialTheme.typography.bodySmall,color=muted)
    capture.location?.let { location ->
        Text(String.format(Locale.ENGLISH,"Location when shared: %.5f, %.5f · ±%.0f m",location.latitude,location.longitude,location.accuracyMetres),
            style=MaterialTheme.typography.bodySmall,color=cyan)
    }
}
private fun preview(context:Context,capture:ReceiptCapture):Bitmap? {
    val bytes=ReceiptVault.read(context,capture.fingerprint)
    if(capture.mime=="application/pdf") {
        val tmp=File.createTempFile("receipt-preview-",".pdf",context.cacheDir)
        try {
            tmp.writeBytes(bytes)
            ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { pdf ->
                    if(pdf.pageCount<1) return null
                    pdf.openPage(0).use { page ->
                        val scale=minOf(2f,1600f/maxOf(page.width,page.height))
                        return Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).apply {
                            eraseColor(android.graphics.Color.WHITE); page.render(this,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        } finally { tmp.delete() }
    }
    val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600) sample*=2
    return BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply { inSampleSize=sample })
}
@Composable internal fun ReceiptAttachment(context:Context,capture:ReceiptCapture) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth()) { Text(if(capture.hasAttachment) "View original receipt" else "View shared text") }
    if(open) {
        val bmp by produceState<Bitmap?>(null,capture.fingerprint) {
            if(capture.hasAttachment) value=withContext(Dispatchers.IO) { runCatching { preview(context,capture) }.getOrNull() }
        }
        AlertDialog(onDismissRequest={open=false},title={Text("Saved receipt")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(capture.hasAttachment) {
                    bmp?.let { Image(it.asImageBitmap(),contentDescription="Original receipt",modifier=Modifier.fillMaxWidth()) }
                        ?: Text("Opening encrypted attachment… If it cannot be displayed, the extracted text is below.",color=muted)
                    if(capture.mime=="application/pdf") Text("First page preview · original PDF retained",color=muted)
                }
                if(capture.text.isNotBlank()) Text(capture.text,style=MaterialTheme.typography.bodySmall)
                ReceiptCaptureMetadata(capture)
            }
        },confirmButton={TextButton(onClick={open=false}) { Text("Close") }})
    }
}
@Composable internal fun ReceiptLogCard(context:Context,capture:ReceiptCapture,linked:Entry?,queued:Boolean,dismissed:Boolean,edit:()->Unit) {
    val event=linked?.canonical ?: capture.evidence()
    Text(event?.party?.ifBlank { "Shared receipt" } ?: "Shared receipt",style=MaterialTheme.typography.titleLarge)
    val amount=event?.let { java.text.NumberFormat.getCurrencyInstance(Locale("en","IN")).apply { currency=java.util.Currency.getInstance(it.currency) }.format(java.math.BigDecimal.valueOf(it.minor,java.util.Currency.getInstance(it.currency).defaultFractionDigits)) }
    Text(amount ?: "Amount not detected",style=MaterialTheme.typography.headlineSmall,color=if(linked!=null) lime else warm)
    FinChip(when { linked!=null->"Logged"; dismissed->"Dismissed"; queued->"Needs review"; else->"Saved · missing details" },if(linked!=null) lime else warm)
    ReceiptCaptureMetadata(capture)
    ReceiptAttachment(context,capture)
    if(!dismissed) Button(onClick=edit,modifier=Modifier.fillMaxWidth()) { Text(if(linked!=null) "Edit log" else "Complete or edit details") }
}
