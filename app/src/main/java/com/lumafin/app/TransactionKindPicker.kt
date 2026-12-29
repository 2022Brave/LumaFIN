package com.lumafin.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.Kind

/** Separate accounting roles rather than a single long dropdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun TransactionKindPicker(selected:Kind,change:(Kind)->Unit){
    var open by remember{mutableStateOf(false)}
    OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
        Column(Modifier.weight(1f)){
            Text("Transaction type",style=MaterialTheme.typography.labelMedium,color=muted)
            Text(selected.label,style=MaterialTheme.typography.titleMedium)
        }
        FinChevron(open)
    }
    if(open){
        var query by remember{mutableStateOf("")}
        val groups=remember{
            listOf("Spending" to Kind.entries.filter{it.expense},
                "Transfers, card bills & deposits" to Kind.entries.filter{!it.expense&&!it.adjustment&&it !in setOf(Kind.INCOME,Kind.UNKNOWN)},
                "Income & returns" to Kind.entries.filter{it.adjustment||it==Kind.INCOME},
                "Not classified" to listOf(Kind.UNKNOWN))
        }
        ModalBottomSheet(onDismissRequest={open=false}){
            Column(Modifier.fillMaxWidth().padding(horizontal=18.dp)){
                Text("What was this payment for?",style=MaterialTheme.typography.titleLarge)
                OutlinedTextField(query,{query=it.take(80)},label={Text("Search types")},singleLine=true,modifier=Modifier.fillMaxWidth().padding(vertical=10.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=480.dp),contentPadding=PaddingValues(bottom=24.dp)){
                    groups.forEach{(label,kinds)->
                        val visible=kinds.filter{it.label.contains(query,true)||label.contains(query,true)}
                        if(visible.isNotEmpty()){
                            item(key=label){Text(label,color=muted,style=MaterialTheme.typography.labelLarge,modifier=Modifier.padding(top=12.dp,bottom=4.dp))}
                            items(visible,key={it.name}){kind->
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress(onClick={change(kind);open=false}).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                                    Text(kind.label,Modifier.weight(1f),color=if(kind==selected)lime else ivory)
                                    if(kind==selected)FinGlyph(Glyph.CHECK,lime)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
