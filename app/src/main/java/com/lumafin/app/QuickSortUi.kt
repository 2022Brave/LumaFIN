package com.lumafin.app

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun PaymentSummary(e:Evidence){
    val description=e.payment.description()
    if(description.isNotBlank()) Text(description,color=cyan,style=MaterialTheme.typography.bodyMedium)
    if(e.payment.timeOrigin!=TimeOrigin.UNKNOWN) Text(e.payment.timeOrigin.label,color=muted,style=MaterialTheme.typography.labelMedium)
}

private data class ModelResult(val snapshot:Snapshot,val evidence:Evidence,val hint:LocalCategoryHint?)
private data class SortItem(val id:String,val evidence:Evidence,val entry:Entry?=null,val review:Review?=null)
@Composable internal fun QuickSortPanel(snapshot:Snapshot,reviews:List<Review>,entries:List<Entry>,
    sortReview:(Review,String,Boolean)->Unit,sortEntry:(Entry,String,Boolean)->Unit,editReview:(Review)->Unit,editEntry:(Entry)->Unit){
    val context=LocalContext.current
    val modelEnabled=remember(context){CategoryModelPreference.enabled(context)}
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
            (fadeIn(tween(175,delayMillis=40,easing=LumaEase))+slideInHorizontally(tween(275,easing=LumaEase)){it/6}+scaleIn(tween(275,easing=LumaEase),initialScale=.975f)) togetherWith
                (fadeOut(tween(125))+slideOutHorizontally(tween(170,easing=FinMotion.ExitEase)){-it/5})
        },label="Sort next payment"){item->
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                if(item==null){
                    Text(if(queue.isEmpty())"No categories left to sort" else "Remaining payments skipped",style=MaterialTheme.typography.titleMedium)
                    if(queue.isNotEmpty()) TextButton(onClick={skipped=emptySet()}){Text("Show skipped payments")}
                }else{
                    val e=item.evidence
                    var rememberMerchant by remember(item.id){mutableStateOf(false)}
                    var showMore by remember(item.id){mutableStateOf(false)}
                    val suggestion=remember(snapshot,e){MerchantLearning.suggest(snapshot,e)}
                    val modelResult by produceState<ModelResult?>(null,snapshot,e,modelEnabled,suggestion){
                        value=null
                        if(modelEnabled&&suggestion==null){
                            val hint=withContext(Dispatchers.Default){LocalCategoryModel.suggest(snapshot,e)}
                            value=ModelResult(snapshot,e,hint)
                        }
                    }
                    val model=modelResult?.takeIf{it.snapshot===snapshot&&it.evidence==e&&modelEnabled&&suggestion==null}?.hint
                    FinAmount(money(e.minor,e.currency),MaterialTheme.typography.headlineLarge,lime)
                    Text(e.party.ifBlank{"Captured payment"},style=MaterialTheme.typography.titleMedium)
                    Text(Instant.ofEpochMilli(e.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a")),color=muted)
                    PaymentSummary(e)
                    if(suggestion!=null) {
                        FinAction(onClick={if(head?.id==item.id){item.review?.let{sortReview(it,suggestion.category,rememberMerchant)} ?: item.entry?.let{sortEntry(it,suggestion.category,rememberMerchant)}}},modifier=Modifier.fillMaxWidth()){
                            Text("Suggested: ${suggestion.category}")
                        }
                        Text(when(suggestion.origin){CategoryOrigin.LEARNED->"Learned from your corrections";CategoryOrigin.PREFERENCE->"Your saved merchant preference";else->"Merchant name match"},color=muted,style=MaterialTheme.typography.labelMedium)
                    }
                    if(model!=null){
                        FinAction(onClick={if(head?.id==item.id){item.review?.let{sortReview(it,model.category,rememberMerchant)} ?: item.entry?.let{sortEntry(it,model.category,rememberMerchant)}}},modifier=Modifier.fillMaxWidth()){
                            Text("Local suggestion: ${model.category}")
                        }
                        Text("Based on ${model.examples} similar merchants you categorized. Confirm before applying.",color=muted,style=MaterialTheme.typography.labelMedium)
                    }
                    Text(if(item.review!=null) "Choose a category to confirm this was spending." else "Already counted · choose a category.",color=ivory,style=MaterialTheme.typography.bodySmall)
                    if(MerchantLearning.learnable(e.party)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Checkbox(checked=rememberMerchant,onCheckedChange={rememberMerchant=it})
                            Column(Modifier.weight(1f)){
                                Text("Remember this merchant",style=MaterialTheme.typography.bodyMedium)
                                Text("Use this category for future uncategorized purchases.",color=muted,style=MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    val categories=Ledger.quickCategories.filter{it!=suggestion?.category&&it!=model?.category}
                    val visible=if(showMore)categories else categories.take(6)
                    visible.chunked(2).forEach{group->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            group.forEach{category->
                                FinAction(onClick={if(head?.id==item.id){
                                    item.review?.let{sortReview(it,category,rememberMerchant)} ?: item.entry?.let{sortEntry(it,category,rememberMerchant)}
                                }},modifier=Modifier.weight(1f),colors=ButtonDefaults.buttonColors(containerColor=raised,contentColor=ivory)){Text(category)}
                            }
                            if(group.size==1)Spacer(Modifier.weight(1f))
                        }
                    }
                    if(categories.size>6)TextButton(onClick={showMore=!showMore}){
                        Text(if(showMore)"Fewer categories" else "More categories");FinChevron(showMore)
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
