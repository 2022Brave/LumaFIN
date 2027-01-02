package com.lumafin.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.launch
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
    Text(capture.paymentAt?.let { "Receipt payment time (as printed): ${stamp(it)}" } ?: if(capture.text.contains(ReceiptRecognition.CONFLICT))"Payment time requires verification." else "Payment time not established; log time uses capture time.",style=MaterialTheme.typography.bodySmall,color=muted)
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
private sealed interface PreviewState {
    data object Loading:PreviewState
    data object Unavailable:PreviewState
    data class Ready(val bitmap:Bitmap):PreviewState
}

@Composable private fun ReceiptPreviewPage(context:Context,capture:ReceiptCapture) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(capture.hasAttachment){
            val previewState by produceState<PreviewState>(PreviewState.Loading,capture.fingerprint,capture.mime){
                val image=withContext(Dispatchers.IO){runCatching{preview(context,capture)}.getOrNull()}
                value=image?.let{PreviewState.Ready(it)}?:PreviewState.Unavailable
            }
            when(val state=previewState){
                PreviewState.Loading->FinStatus("Opening original","Decrypting the saved receipt locally.",cyan,true,Glyph.RECEIPT)
                PreviewState.Unavailable->FinStatus("Preview unavailable","The original could not be displayed. Any extracted text is below.",warm,false,Glyph.REVIEW)
                is PreviewState.Ready->Image(state.bitmap.asImageBitmap(),contentDescription="Original receipt",modifier=Modifier.fillMaxWidth().heightIn(max=520.dp),contentScale=ContentScale.Fit)
            }
            if(capture.mime=="application/pdf") Text("First page preview · original PDF retained",color=muted,style=MaterialTheme.typography.bodySmall)
        }
        ReceiptCaptureMetadata(capture)
        if(capture.text.isNotBlank()){
            var showText by remember(capture.fingerprint){mutableStateOf(!capture.hasAttachment)}
            TextButton(onClick={showText=!showText}){Text(if(showText)"Hide extracted text" else "Show extracted text")}
            if(showText)Text(capture.text,style=MaterialTheme.typography.bodySmall)
        }else if(!capture.hasAttachment) Text("No extracted text is available.",color=muted)
    }
}

/** Lazy, bounded previews. Dialog closes and leaves composition when app protection locks. */
@Composable internal fun ReceiptGalleryButton(context:Context,captures:List<ReceiptCapture>,start:Int=0,label:String="Browse receipts"){
    if(captures.isEmpty())return
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text(label)}
    if(open){
        val pager=rememberPagerState(initialPage=start.coerceIn(captures.indices),pageCount={captures.size})
        val scope=rememberCoroutineScope()
        Dialog(onDismissRequest={open=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            Surface(shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp),color=surface){
                Column(Modifier.fillMaxWidth(.96f).heightIn(max=760.dp).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("Saved receipts",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                        TextButton(onClick={open=false}){Text("Close")}
                    }
                    Text("${(pager.currentPage+1).coerceAtMost(captures.size)} / ${captures.size}",color=lime,style=MaterialTheme.typography.titleSmall)
                    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().weight(1f),key={index->captures[index].fingerprint+":"+captures[index].source.name}){index->
                        val capture=captures[index]
                        key(capture.fingerprint,capture.source){ReceiptPreviewPage(context,capture)}
                    }
                    if(captures.size>1){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                            OutlinedButton(enabled=pager.currentPage>0,onClick={scope.launch{pager.animateScrollToPage((pager.currentPage-1).coerceAtLeast(0))}}){Text("Previous")}
                            OutlinedButton(enabled=pager.currentPage<captures.lastIndex,onClick={scope.launch{pager.animateScrollToPage((pager.currentPage+1).coerceAtMost(captures.lastIndex))}}){Text("Next")}
                        }
                    }
                }
            }
        }
    }
}
@Composable internal fun ReceiptAttachment(context:Context,capture:ReceiptCapture) =
    ReceiptGalleryButton(context,listOf(capture),0,if(capture.hasAttachment)"View original receipt" else "View shared text")

@Composable internal fun ReceiptLogCard(context:Context,capture:ReceiptCapture,linked:Entry?,queued:Boolean,dismissed:Boolean,openReview:()->Unit,retry:(()->Unit)?=null,edit:()->Unit) {
    val event=linked?.canonical ?: capture.evidence()
    Text(event?.party?.ifBlank { "Shared receipt" } ?: "Shared receipt",style=MaterialTheme.typography.titleLarge)
    val amount=event?.let { java.text.NumberFormat.getCurrencyInstance(Locale("en","IN")).apply { currency=java.util.Currency.getInstance(it.currency) }.format(java.math.BigDecimal.valueOf(it.minor,java.util.Currency.getInstance(it.currency).defaultFractionDigits)) }
    val conflict=capture.text.contains(ReceiptRecognition.CONFLICT)
    val fields=remember(capture.text,capture.capturedAt){ReceiptRecognition.reviewFields(capture.text,capture.capturedAt)}
    Text(amount ?: if(conflict) "Needs verification" else "Amount not established",style=MaterialTheme.typography.headlineSmall,color=if(linked!=null) lime else warm)
    if(linked==null&&conflict){
        if(fields.amount.isNotBlank())Text("OCR amount suggestion: ₹"+fields.amount,color=ivory,style=MaterialTheme.typography.bodyMedium)
        if(fields.merchant.isNotBlank())Text("Recipient suggestion: "+fields.merchant,color=muted,style=MaterialTheme.typography.bodyMedium)
        if(fields.writtenAmounts.isNotEmpty())Text("Written amount evidence: "+fields.writtenAmounts.joinToString(" / "){"₹"+it},color=muted,style=MaterialTheme.typography.bodyMedium)
    }
    FinChip(when { linked!=null->"Logged"; dismissed->"Dismissed"; queued->"Needs review"; capture.ignoredForReview->"Saved · excluded from review"; else->"Saved · missing details" },if(linked!=null) lime else warm)
    event?.let{PaymentSummary(it)}
    if(linked==null&&capture.hasAttachment){
        val quality=remember(capture.text,capture.capturedAt){ReceiptRecognition.quality(capture.text,capture.capturedAt)}
        Text(quality,color=if(event==null)warm else muted,style=MaterialTheme.typography.bodyMedium)
    }
    if(linked==null&&ReceiptParser.writtenAmountConflict(capture.text)&&!conflict)
        Text("Verify the printed amount against the original.",color=warm,style=MaterialTheme.typography.bodyMedium)
    ReceiptCaptureMetadata(capture)
    ReceiptAttachment(context,capture)
    var copiedReport by remember(capture.fingerprint,capture.text,linked!=null,queued){mutableStateOf(false)}
    TextButton(onClick={
        copiedReport=copyDiagnostic(context,"LumaFIN receipt diagnostic",ReceiptFieldReport.summarize(capture,linked!=null,queued))
    }){Text(if(copiedReport)"Diagnostic copied" else "Copy recognition diagnostic")}
    if(queued&&!dismissed) FinAction(onClick=openReview,modifier=Modifier.fillMaxWidth()){Text("Open sort & review")}
    if(retry!=null)OutlinedButton(onClick=retry,modifier=Modifier.fillMaxWidth()){Text("Retry recognition")}
    if(!dismissed) OutlinedButton(onClick=edit,modifier=Modifier.fillMaxWidth()) { Text(if(linked!=null) "Edit log" else "Complete details") }
}


