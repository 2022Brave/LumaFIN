package com.lumafin.app

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun PaymentSummary(e:Evidence){
    val description=e.payment.description()
    if(description.isNotBlank()) Text(description,color=cyan,style=MaterialTheme.typography.bodyMedium)
    if(e.payment.timeOrigin!=TimeOrigin.UNKNOWN) Text(e.payment.timeOrigin.label,color=muted,style=MaterialTheme.typography.labelMedium)
}

private data class SortItem(val id:String,val evidence:Evidence,val entry:Entry?=null,val review:Review?=null)
@Composable internal fun QuickSortPanel(snapshot:Snapshot,reviews:List<Review>,entries:List<Entry>,
    sortReview:(Review,String)->Unit,sortEntry:(Entry,String)->Unit,editReview:(Review)->Unit,editEntry:(Entry)->Unit){
    val queue=remember(reviews,entries){
        (reviews.map{SortItem(it.id,it.evidence,review=it)}+entries.map{SortItem(it.id,it.canonical,entry=it)})
            .sortedByDescending{it.evidence.epochMillis}
    }
    var skipped by remember { mutableStateOf(setOf<String>()) }
    val head=queue.firstOrNull{it.id !in skipped}
    var initialSize by remember{mutableIntStateOf(queue.size)}
    LaunchedEffect(queue.size){if(queue.size>initialSize)initialSize=queue.size}
    val completion by animateFloatAsState(if(initialSize==0)1f else (1f-queue.size.toFloat()/initialSize).coerceIn(0f,1f),FinMotion.chart(),label="Sort session progress")
    Panel {
        Text("Sort payments",style=MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Text("${queue.size} remaining",color=lime,style=MaterialTheme.typography.labelLarge)
            LinearProgressIndicator(progress={completion},modifier=Modifier.weight(1f),color=lime,trackColor=raised)
        }
        AnimatedContent(targetState=head,contentKey={it?.id},transitionSpec={
            (fadeIn(tween(180))+slideInHorizontally(tween(320,easing=LumaEase)){it/4}+scaleIn(tween(320),initialScale=.94f)) togetherWith
                (fadeOut(tween(145))+slideOutHorizontally(tween(220,easing=LumaEase)){-it/3})
        },label="Sort next payment"){item->
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(item==null){
                    Text(if(queue.isEmpty())"All caught up" else "Remaining payments skipped",style=MaterialTheme.typography.titleMedium)
                    if(queue.isNotEmpty()) TextButton(onClick={skipped=emptySet()}){Text("Show skipped payments")}
                }else{
                    val e=item.evidence
                    val suggestion=remember(snapshot,e){MerchantLearning.suggest(snapshot,e)}
                    if(suggestion!=null) {
                        FinAction(onClick={if(head?.id==item.id){item.review?.let{sortReview(it,suggestion.category)} ?: item.entry?.let{sortEntry(it,suggestion.category)}}},modifier=Modifier.fillMaxWidth()){
                            Text("Suggested: ${suggestion.category}")
                        }
                        Text(if(suggestion.origin==CategoryOrigin.LEARNED)"Learned from your corrections" else "Merchant name match",color=muted,style=MaterialTheme.typography.labelMedium)
                    }
                    FinAmount(money(e.minor,e.currency),MaterialTheme.typography.headlineLarge,lime)
                    Text(e.party.ifBlank{"Captured payment"},style=MaterialTheme.typography.titleMedium)
                    Text(Instant.ofEpochMilli(e.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a")),color=muted)
                    PaymentSummary(e)
                    Text(if(item.review!=null) "Tap a category to confirm this was spending." else "Choose what this spending was for.",color=ivory,style=MaterialTheme.typography.bodySmall)
                    Ledger.quickCategories.filter{it!=suggestion?.category}.chunked(2).forEach{group->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            group.forEach{category->
                                FinAction(onClick={if(head?.id==item.id){
                                    item.review?.let{sortReview(it,category)} ?: item.entry?.let{sortEntry(it,category)}
                                }},modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=raised,contentColor=ivory)){Text(category)}
                            }
                            if(group.size==1)Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        TextButton(onClick={skipped=skipped+item.id}){Text("Later")}
                        TextButton(onClick={item.review?.let(editReview)?:item.entry?.let(editEntry)}){Text("Edit details")}
                    }
                }
            }
        }
    }
}
