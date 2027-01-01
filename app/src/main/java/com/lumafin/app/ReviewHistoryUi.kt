package com.lumafin.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.lumafin.app.ledger.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun decisionStamp(epoch:Long)=Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss",Locale.getDefault()))

/** History is accessible even when the live review queue is empty. Neither
 * query nor selection is saveable outside the unlocked financial composition. */
@Composable internal fun ReviewHistoryButton(snapshot:Snapshot){
    var open by remember{mutableStateOf(false)}
    TextButton(onClick={open=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
        FinGlyph(Glyph.HISTORY,lime,Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Decision history ("+snapshot.reviewHistory.size+")",color=lime)
    }
    if(open)ReviewHistoryDialog(snapshot){open=false}
}

@Composable private fun ReviewHistoryDialog(snapshot:Snapshot,close:()->Unit){
    var query by remember{mutableStateOf("")}
    var selectedId by remember{mutableStateOf<String?>(null)}
    val selected=remember(snapshot.reviewHistory,selectedId){snapshot.reviewHistory.firstOrNull{it.original.id==selectedId}}
    val visible=remember(snapshot.reviewHistory,query){ReviewHistory.visible(snapshot.reviewHistory,query)}
    val listState=rememberLazyListState()
    LaunchedEffect(query){listState.scrollToItem(0)}
    Dialog(onDismissRequest={if(selectedId!=null)selectedId=null else close()},
        properties=DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.Inherit)){
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(12.dp),contentAlignment=Alignment.Center){
            Surface(Modifier.widthIn(max=640.dp).fillMaxWidth().fillMaxHeight(.93f),
                color=background,contentColor=ivory,shape=RoundedCornerShape(20.dp)){
                Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Text(if(selected==null)"Decision history" else "Decision details",
                            modifier=Modifier.weight(1f).semantics{heading()},style=MaterialTheme.typography.headlineSmall)
                        TextButton(onClick={if(selectedId!=null)selectedId=null else close()},modifier=Modifier.heightIn(min=48.dp)){
                            Text(if(selectedId!=null)"Back" else "Close")
                        }
                    }
                    if(selected!=null){
                        key(selected.original.id){
                            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)){
                                item{DecisionDetails(snapshot,selected)}
                            }
                        }
                    }else{
                        if(snapshot.reviewHistory.isNotEmpty()){
                            // Search is performed locally by the app, not by an external service.
                            OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),
                                label={Text("Search merchant, reference or decision")},singleLine=true,
                                trailingIcon={if(query.isNotEmpty())TextButton(onClick={query=""},modifier=Modifier.heightIn(min=48.dp)){Text("Clear")}})
                        }
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState){
                            item{
                                Text("Past decisions, not current balances. Includes explicit decisions since history was introduced.",
                                    style=MaterialTheme.typography.bodySmall,color=muted,modifier=Modifier.padding(bottom=12.dp))
                            }
                            if(visible.isEmpty())item{
                                Text(if(snapshot.reviewHistory.isEmpty())"No decisions recorded yet." else "No matching decisions.",
                                    style=MaterialTheme.typography.bodyLarge,modifier=Modifier.padding(vertical=16.dp))
                            }
                            items(visible,key={it.original.id}){decision->
                                DecisionRow(decision){selectedId=decision.original.id}
                                HorizontalDivider(color=outline)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun DecisionRow(decision:ReviewDecision,open:()->Unit){
    val amount=decision.submitted?:decision.original.evidence
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp).clickable(role=Role.Button,onClick=open)
        .padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(amount.party.ifBlank{"Merchant not available"},style=MaterialTheme.typography.titleMedium)
            Text(ReviewHistory.actionLabel(decision.action)+" · "+decisionStamp(decision.decidedAt),
                style=MaterialTheme.typography.bodySmall,color=muted)
            Text(ReviewHistory.outcomeLabel(decision.outcome),style=MaterialTheme.typography.bodyMedium,
                color=if(decision.outcome in setOf(Outcome.REVIEW,Outcome.DISMISSED))warm else muted)
            Text(if(decision.submitted!=null)"Submitted amount" else "Observed amount",
                color=muted,style=MaterialTheme.typography.bodySmall)
            FinAmount(money(amount.minor,amount.currency),MaterialTheme.typography.titleLarge)
        }
        FinGlyph(Glyph.CHEVRON,muted,Modifier.size(20.dp).rotate(-90f))
    }
}

/** Sequential blocks instead of a cramped two-column diff. Money, timestamps
 * and status have explicit provenance; they do not animate or imply a balance. */
@Composable private fun DecisionDetails(snapshot:Snapshot,d:ReviewDecision){
    val context=LocalContext.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(ReviewHistory.actionLabel(d.action),style=MaterialTheme.typography.titleLarge)
        Text(decisionStamp(d.decidedAt),style=MaterialTheme.typography.bodySmall,color=muted)
        Text(ReviewHistory.outcomeLabel(d.outcome),style=MaterialTheme.typography.titleMedium,
            color=if(d.outcome in setOf(Outcome.REVIEW,Outcome.DISMISSED))warm else ivory)
        Text("Outcome at the time of this decision; later edits may have changed the ledger.",style=MaterialTheme.typography.bodySmall,color=muted)
        Text("Reason for review",style=MaterialTheme.typography.labelLarge,color=muted)
        Text(d.original.reason,style=MaterialTheme.typography.bodyMedium)
        if(d.verifiedConflict)Text("Conflict verification was explicitly confirmed by the user.",color=muted,style=MaterialTheme.typography.bodyMedium)
        HorizontalDivider(color=outline)
        HistoricalObservation("Original observation",d.original.evidence)
        d.submitted?.let{submitted->
            HorizontalDivider(color=outline)
            HistoricalObservation("Submitted details",submitted)
        }
        d.targetId?.let{id->
            HorizontalDivider(color=outline)
            val current=snapshot.entries.firstOrNull{it.id==id}
            if(current!=null)HistoricalObservation("Selected link target · current record",current.canonical)
            else Text("Selected link target is no longer available in the current ledger.",color=muted,style=MaterialTheme.typography.bodyMedium)
        }
        val original=d.original.evidence
        val receipts=snapshot.receipts.filter{it.source==original.source&&it.fingerprint==original.sourceId}
        if(receipts.isNotEmpty())ReceiptGalleryButton(context,receipts,label="View saved original receipt")
    }
}

@Composable private fun HistoricalObservation(label:String,e:Evidence){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(label,style=MaterialTheme.typography.titleMedium,color=lime,modifier=Modifier.semantics{heading()})
        FinAmount(money(e.minor,e.currency),MaterialTheme.typography.headlineMedium)
        Text(e.party.ifBlank{"Merchant not available"},style=MaterialTheme.typography.bodyLarge)
        Text(e.kind.label+" · "+e.status.name.lowercase(Locale.ROOT).replaceFirstChar{it.titlecase(Locale.ROOT)},
            style=MaterialTheme.typography.bodyMedium)
        Text(ReviewHistory.sourceLabel(e.source),style=MaterialTheme.typography.bodyMedium,color=muted)
        Text(e.payment.timeOrigin.label+": "+decisionStamp(e.epochMillis),style=MaterialTheme.typography.bodyMedium,color=muted)
        if(e.payment.description().isNotBlank())Text(e.payment.description(),style=MaterialTheme.typography.bodyMedium)
        if(e.reference.isNotBlank())Text("Reference: "+e.reference,style=MaterialTheme.typography.bodyMedium)
        if(e.account.isNotBlank())Text("Account: "+e.account,style=MaterialTheme.typography.bodyMedium)
        Text("Category: "+e.category,style=MaterialTheme.typography.bodyMedium)
        if(e.trip.isNotBlank())Text("Trip: "+e.trip,style=MaterialTheme.typography.bodyMedium)
    }
}
