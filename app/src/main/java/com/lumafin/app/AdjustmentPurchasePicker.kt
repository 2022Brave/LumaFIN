package com.lumafin.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.AdjustmentPurchase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** An original purchase is explicitly selected, never inferred from amount. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AdjustmentPurchasePicker(
    options:List<AdjustmentPurchase>, selectedId:String?, currency:String, amountMinor:Long?, select:(String)->Unit
){
    var open by remember{mutableStateOf(false)}
    val selected=options.firstOrNull{it.entry.id==selectedId}
    val zone=ZoneId.systemDefault()
    val dateFormat=remember{DateTimeFormatter.ofPattern("d MMM yyyy")}
    Panel{
        Text("Original purchase",style=MaterialTheme.typography.titleLarge)
        Text("Returns reduce the original purchase, not income or the refund day's spending.",color=muted,style=MaterialTheme.typography.bodyMedium)
        if(selected!=null){
            val e=selected.entry.canonical
            Text(e.party.ifBlank{e.kind.label},style=MaterialTheme.typography.titleMedium)
            Text(Instant.ofEpochMilli(e.epochMillis).atZone(zone).format(dateFormat)+" · "+e.category,color=muted)
            FinAmount(money(selected.remainingMinor,currency),MaterialTheme.typography.headlineSmall)
            Text("Available to refund before this adjustment",color=muted,style=MaterialTheme.typography.bodySmall)
            if(amountMinor!=null){
                Text("Remaining after this adjustment: "+money(selected.remainingMinor-amountMinor,currency),color=cyan,style=MaterialTheme.typography.bodyMedium)
            }
        }else if(selectedId!=null){
            Text("The selected purchase is no longer eligible. Choose another or correct the amount.",color=warm)
        }
        if(options.isEmpty()){
            Text("No eligible settled purchase in $currency with enough remaining amount.",color=muted)
        }else{
            OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                Text(if(selected!=null)"Change purchase" else "Choose purchase")
            }
        }
    }
    if(open){
        var query by remember{mutableStateOf("")}
        val visible=remember(options,query,zone){
            val tokens=query.trim().split(Regex("\\s+")).filter{it.isNotBlank()}
            options.filter{option->
                val e=option.entry.canonical
                val day=Instant.ofEpochMilli(e.epochMillis).atZone(zone)
                val text=listOf(e.party,e.category,e.kind.label,day.format(dateFormat),day.toLocalDate().toString(),
                    money(e.minor,currency),money(option.remainingMinor,currency)).joinToString(" ")
                tokens.all{text.contains(it,true)}
            }
        }
        ModalBottomSheet(onDismissRequest={open=false}){
            Column(Modifier.fillMaxWidth().padding(horizontal=18.dp)){
                Text("Choose the original purchase",style=MaterialTheme.typography.titleLarge)
                OutlinedTextField(query,{query=it.take(100)},label={Text("Search merchant, date or amount")},singleLine=true,
                    modifier=Modifier.fillMaxWidth().padding(vertical=12.dp))
                if(visible.isEmpty())Text("No matching purchases",color=muted,modifier=Modifier.padding(vertical=16.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=440.dp),contentPadding=PaddingValues(bottom=24.dp)){
                    items(visible,key={it.entry.id}){option->
                        val e=option.entry.canonical
                        val active=option.entry.id==selectedId
                        Column(Modifier.fillMaxWidth().heightIn(min=64.dp)
                            .finPress(role=Role.RadioButton){select(option.entry.id);open=false}
                            .semantics{this.selected=active}.padding(vertical=10.dp),
                            verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text(e.party.ifBlank{e.kind.label},Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                if(active)FinGlyph(Glyph.CHECK,lime)
                            }
                            Text(Instant.ofEpochMilli(e.epochMillis).atZone(zone).format(dateFormat)+" · "+e.category,color=muted,style=MaterialTheme.typography.bodySmall)
                            Text("Original "+money(e.minor,currency),style=MaterialTheme.typography.bodyMedium)
                            Text("Available "+money(option.remainingMinor,currency),color=lime,style=MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider(color=outline)
                    }
                }
            }
        }
    }
}
