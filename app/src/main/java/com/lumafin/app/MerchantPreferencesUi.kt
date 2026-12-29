package com.lumafin.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*

@Composable internal fun MerchantPreferencesPanel(snapshot:Snapshot,change:((Snapshot)->Result)->Boolean){
    var expanded by remember{mutableStateOf(false)}
    var search by remember{mutableStateOf("")}
    val known=remember(snapshot){
        (snapshot.entries.map{it.canonical}+snapshot.reviews.map{it.evidence})
            .filter{MerchantLearning.learnable(it.party)&&(it.kind.expense||it.kind==Kind.UNKNOWN&&it.payment.outgoing)}
            .map{MerchantLearning.merchantKey(it.party) to it.currency}
            .plus(snapshot.merchantPreferences.map{it.merchant to it.currency})
            .distinct().sortedBy{it.first}
    }
    val found=remember(known,search){known.filter{it.first.contains(search.trim(),true)}.take(40)}
    var selected by remember{mutableStateOf<Pair<String,String>?>(null)}
    val actual=selected?.takeIf{it in found}?:found.firstOrNull()
    val saved=actual?.let{(party,currency)->snapshot.merchantPreferences.firstOrNull{it.merchant==party&&it.currency==currency}}
    val ask="Always ask"
    var category by remember(actual,saved){mutableStateOf(saved?.category?:ask)}
    Panel {
        Text("Merchant preferences",style=MaterialTheme.typography.titleLarge)
        Text("${snapshot.merchantPreferences.size} saved · merchant and currency",color=muted,style=MaterialTheme.typography.bodySmall)
        Text("Exact saved rules take priority. Matching typography variants and consistent corrections can guide new confirmed purchases. Ambiguous transfers still require confirmation.",color=muted,style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){Text(if(expanded)"Hide rules" else "Manage rules")}
        AnimatedVisibilityCompat(expanded){
            OutlinedTextField(search,{search=it.take(120)},label={Text("Find a merchant")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            if(actual!=null){
                Choice("Merchant",found,actual,{"${it.first} · ${it.second}"}){selected=it}
                if(known.size>40)Text("Search to find additional merchants.",color=muted,style=MaterialTheme.typography.labelMedium)
                Choice("Future category",listOf(ask)+Ledger.quickCategories,category,{it}){category=it}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FinAction(onClick={change{MerchantLearning.setPreference(it,actual.first,actual.second,category.takeUnless{c->c==ask})}},modifier=Modifier.weight(1f)){Text("Save rule")}
                    if(saved!=null)OutlinedButton(onClick={change{MerchantLearning.removePreference(it,saved)}},modifier=Modifier.weight(1f)){Text("Remove")}
                }
                Text(if(saved!=null)"Current rule: ${saved.category?:ask}" else "No explicit rule for this merchant.",color=muted,style=MaterialTheme.typography.labelMedium)
            }else Text("No matching merchant yet. Capture or add a payment first.",color=muted)
        }
    }
}
@Composable private fun AnimatedVisibilityCompat(visible:Boolean,content:@Composable ()->Unit){
    androidx.compose.animation.AnimatedVisibility(visible=visible){
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){content()}
    }
}
