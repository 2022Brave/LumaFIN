package com.lumafin.app

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable internal fun MonthlyBudgetPanel(s:Snapshot,currency:String,today:LocalDate,cycle:RecurringCycle=RecurringCycle(),save:(String,Long?)->Boolean){
    val progress=remember(s,currency,today,cycle){MonthlyBudgets.progress(s,currency,today,cycle=cycle)}
    var editing by remember(currency){mutableStateOf(false)}
    val categories=remember(s,currency){ (listOf("Chai","Coffee","Groceries","Health","Food","Fuel","Tolls","Parking","Stay","Shopping","Transport","Subscriptions","Fees","Other")+
        s.entries.filter{it.canonical.currency==currency&&it.canonical.kind.expense}.map{it.canonical.category}+
        progress.map{it.budget.category}).filter{it.isNotBlank()}.distinct().sorted()}
    var category by remember(currency){mutableStateOf(categories.first())}
    var limit by remember(currency){mutableStateOf("")}
    var error by remember(currency){mutableStateOf("")}
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(if(cycle.isSalary)"Salary-cycle budgets" else "Monthly budgets",style=MaterialTheme.typography.titleLarge)
                Text(cycle.containing(today).displayRange()+" · "+currency,color=muted,style=MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick={editing=!editing;error=""}){Text(if(editing)"Close" else "Manage")}
        }
        if(progress.isEmpty())Text("Set a recurring cycle limit for any expense category.",color=muted)
        BudgetFocus(progress,currency){p->
            category=p.budget.category;limit=ReportRows.decimal(p.budget.limitMinor,currency);editing=true;error=""
        }
        progress.forEach{p->
            val tint=if(p.level>=100)warm else if(p.level>=80)cyan else lime
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(p.budget.category,modifier=Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                Text(if(p.spent>p.budget.limitMinor)"Over limit" else if(p.level>=80)"Needs attention" else "Within limit",color=tint,style=MaterialTheme.typography.labelMedium)
            }
            FinProgress(p.fraction.toFloat(),tint)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(money(p.spent,currency)+" / "+money(p.budget.limitMinor,currency),color=muted,style=MaterialTheme.typography.bodySmall,modifier=Modifier.weight(1f))
                TextButton(onClick={category=p.budget.category;limit=ReportRows.decimal(p.budget.limitMinor,currency);editing=true}){Text("Edit")}
            }
        }
        AnimatedVisibility(editing,enter=fadeIn()+expandVertically(tween(290,easing=LumaEase)),exit=fadeOut()+shrinkVertically()){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Choice("Category",categories,category,{it}){selected->
                    category=selected
                    limit=progress.find{it.budget.category==selected}?.let{ReportRows.decimal(it.budget.limitMinor,currency)}.orEmpty()
                    error=""
                }
                OutlinedTextField(limit,{limit=it.take(20);error=""},label={Text("Cycle limit ($currency)")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true,modifier=Modifier.fillMaxWidth())
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Button(onClick={
                        val amount=runCatching{SharedText.minor(limit,currency)}.getOrNull()
                        if(amount==null)error="Enter a positive amount."
                        else if(save(category,amount)){editing=false;error=""}
                    },modifier=Modifier.weight(1f)){Text("Save limit")}
                    OutlinedButton(enabled=progress.any{it.budget.category==category},onClick={if(save(category,null)){editing=false;limit="";error=""}},modifier=Modifier.weight(1f)){Text("Remove")}
                }
                if(error.isNotBlank())Text(error,color=warm)
                Text("Limits reset at the start of the selected recurring cycle. Linked returns reduce the original purchase cycle; transfers are excluded.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable internal fun ForecastPanel(s:Snapshot,currency:String,today:LocalDate,cycle:RecurringCycle=RecurringCycle()){
    // Key the async calculation itself so a range or currency change cannot
    // display stale numbers while background work completes.
    val modeled=key(s,currency,today,cycle){
        produceState<Pair<ForecastBreakdown?,PacePreview?>?>(null){
            value=withContext(Dispatchers.Default){
                val b=SpendingForecast.breakdown(s,currency,today,cycle=cycle)
                b to if(b==null)SpendingForecast.pacePreview(s,currency,today,cycle=cycle) else null
            }
        }
    }.value
    val breakdown=modeled?.first
    val forecast=breakdown?.overall
    val preview=modeled?.second
    var expanded by remember(currency,cycle){mutableStateOf(false)}
    var modelDetails by remember(currency,cycle){mutableStateOf(false)}
    val replayState=key(s,currency,today,cycle,modelDetails,forecast){
        produceState<Pair<Boolean,ForecastReplay?>?>(null){
            if(modelDetails&&forecast!=null)value=withContext(Dispatchers.Default){true to SpendingForecast.replay(s,currency,today,cycle=cycle)}
        }
    }.value
    Panel{
        Text(if(cycle.isSalary)"Salary-cycle projection" else "Month-end projection",style=MaterialTheme.typography.titleLarge)
        Text(cycle.containing(today).displayRange(),color=muted,style=MaterialTheme.typography.labelMedium)
        if(modeled==null){
            Text("Calculating recorded spending scenarios…",color=muted,style=MaterialTheme.typography.bodyMedium)
        }else if(forecast==null){
            Text(if(today==cycle.containing(today).end)"Cycle ends today; see recorded totals instead."
                else "Historical projection needs three observed complete cycles and at least seven elapsed days.",color=muted,style=MaterialTheme.typography.bodySmall)
            if(preview!=null){
                HorizontalDivider()
                Text("Current-pace scenarios · provisional",style=MaterialTheme.typography.titleMedium)
                Text("Recorded "+money(preview.recorded,currency)+" · ${preview.remainingDays} days left",color=muted)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text("Whole-cycle daily pace",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Text(money(preview.currentPace,currency),color=lime)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text("Latest seven-day pace",modifier=Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                    Text(money(preview.recentPace,currency),color=cyan)
                }
                Text("Illustrative end totals if recorded pace continued. Not a reliable prediction; missing transactions can change either scenario.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
        }else{
            Text("Estimated net spending",color=muted,style=MaterialTheme.typography.labelLarge)
            FinAmount(money(forecast.expected,currency),MaterialTheme.typography.headlineMedium,lime)
            Text("Observed pace scenarios",color=muted,style=MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text(money(forecast.low,currency),style=MaterialTheme.typography.titleSmall)
                Text(money(forecast.high,currency),style=MaterialTheme.typography.titleSmall)
            }
            val range=(forecast.high-forecast.low).coerceAtLeast(1L)
            val marker=((forecast.expected-forecast.low).toDouble()/range).toFloat().coerceIn(0f,1f)
            BoxWithConstraints(Modifier.fillMaxWidth().height(18.dp),contentAlignment=Alignment.CenterStart){
                Box(Modifier.fillMaxWidth().height(8.dp).background(raised,RoundedCornerShape(8.dp)))
                Box(Modifier.offset(x=(maxWidth-14.dp)*marker).size(14.dp).background(lime,RoundedCornerShape(5.dp)))
            }
            Text("So far: "+money(forecast.recorded,currency)+" · ${forecast.remainingDays} days remaining.",color=muted,style=MaterialTheme.typography.bodySmall)
            Text("Scenario range, not a confidence interval. Missing payments can change it.",color=muted,style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress(scaleOnPress=false){modelDetails=!modelDetails},verticalAlignment=Alignment.CenterVertically){
                Text("Model details & what-if",modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                FinChevron(modelDetails)
            }
            AnimatedVisibility(modelDetails,enter=fadeIn()+expandVertically(FinMotion.panel()),exit=fadeOut()+shrinkVertically(FinMotion.panel())){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Combines equivalent remaining days of three prior cycles with the current recorded daily pace.",color=muted,style=MaterialTheme.typography.bodySmall)
            replayState?.second?.let{r->
                Text("Historical replay · ${r.cycles} completed cycle(s)",style=MaterialTheme.typography.titleSmall)
                Text("Mean absolute difference: "+money(r.meanAbsoluteError,currency),style=MaterialTheme.typography.bodyMedium)
                Text("${r.withinScenarioRange}/${r.cycles} recorded end totals fell within their scenario ranges.",color=muted,style=MaterialTheme.typography.bodySmall)
            }?:Text(if(replayState==null)"Calculating historical replay…" else "Not enough recorded history for a replay.",color=muted,style=MaterialTheme.typography.bodySmall)
            Text("Replay uses today's corrected ledger at past transaction-date cutoffs, not archived predictions. It does not measure real-time forecast accuracy.",color=muted,style=MaterialTheme.typography.bodySmall)
            if(forecast.expected>=forecast.recorded&&forecast.recorded>=0&&forecast.remainingDays>0){
                var change by remember(currency,cycle,today){mutableIntStateOf(0)}
                HorizontalDivider()
                Text("What-if spending",style=MaterialTheme.typography.titleMedium)
                Text("Change remaining projected spending: "+(if(change>0)"+" else "")+"$change%",color=muted,style=MaterialTheme.typography.bodySmall)
                Slider(value=change.toFloat(),onValueChange={change=kotlin.math.round(it/5).toInt()*5},
                    valueRange=-25f..25f,steps=9)
                ForecastScenario.adjusted(forecast.recorded,forecast.expected,change)?.let{total->
                    FinAmount(money(total,currency),MaterialTheme.typography.headlineSmall,lime)
                }?:Text("Scenario exceeds supported amount.",color=warm)
                Text("Illustration only: recorded transactions remain unchanged. Assumes the selected change applies to all remaining estimated spending.",color=muted,style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={change=0}){Text("Reset scenario")}
            }
            }
            }
            if(breakdown!=null&&(breakdown.categories.isNotEmpty()||breakdown.missingBudgetHistory.isNotEmpty())){
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("Category outlook",style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
                    TextButton(onClick={expanded=!expanded}){Text(if(expanded)"Hide" else "Show");FinChevron(expanded)}
                }
                AnimatedVisibility(expanded,enter=fadeIn()+expandVertically(tween(FinMotion.PANEL,easing=LumaEase)),exit=fadeOut()+shrinkVertically()){
                    Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                        breakdown.categories.forEach{row->
                            val limit=row.budgetMinor
                            val projected=row.forecast.expected
                            val tint=if(limit!=null&&projected>limit)warm else lime
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text(row.category,modifier=Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                                Text(money(projected,currency),color=tint,style=MaterialTheme.typography.titleSmall)
                            }
                            Text("Recorded "+money(row.forecast.recorded,currency)+" · Range "+money(row.forecast.low,currency)+"–"+money(row.forecast.high,currency),color=muted,style=MaterialTheme.typography.bodySmall)
                            if(limit!=null){
                                FinProgress((projected.toDouble()/limit).toFloat(),tint)
                                Text(when{
                                    row.forecast.low>limit->"All modeled scenarios exceed the limit"
                                    projected>limit->"Expected over limit by "+money(projected-limit,currency)
                                    row.forecast.high>limit->"Higher-spend scenario exceeds limit"
                                    else->"Modeled range within limit"
                                },color=if(row.forecast.high>limit)warm else tint,style=MaterialTheme.typography.bodySmall)
                                SpendingForecast.budgetHeadroomPerDay(limit,row.forecast.recorded,row.forecast.remainingDays)?.let{headroom->
                                    Text("Remaining limit per day: "+money(headroom,currency),color=muted,style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if(breakdown.missingBudgetHistory.isNotEmpty())Text("Not enough category history: "+breakdown.missingBudgetHistory.joinToString(),color=muted,style=MaterialTheme.typography.bodySmall)
                        Text("Independent category estimates; they need not sum to the overall projection. Only categories with recorded spending in all four cycles are shown.",color=muted,style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
