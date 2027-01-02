package com.lumafin.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import java.time.format.DateTimeFormatter

internal enum class AnalyticsTab(val label:String){
    SUMMARY("Summary"), TRENDS("Trends"), BREAKDOWN("Breakdown"), BUDGETS("Budgets")
}

/** A single moving indicator, rather than four independently bouncing tabs.
 * The selected state is semantic and remains usable at zero animation scale. */
@Composable internal fun AnalyticsTabs(selectedTab:AnalyticsTab,onSelect:(AnalyticsTab)->Unit){
    FinanceSegments(AnalyticsTab.entries.map{it.label},selectedTab.ordinal){onSelect(AnalyticsTab.entries[it])}
}

/** Original static palette-aware gradients; cached on size/palette changes.
 * No shader dependency, background animation or bundled licensed image. */
internal fun Modifier.finHeroGradient(base:Color,card:Color,accent:Color,secondary:Color):Modifier=
    drawWithCache {
        val radius=size.maxDimension.coerceAtLeast(1f)
        val glow=Brush.radialGradient(listOf(accent.copy(alpha=.23f),Color.Transparent),
            center=Offset(size.width*.09f,0f),radius=radius*.84f)
        val edge=Brush.radialGradient(listOf(secondary.copy(alpha=.12f),Color.Transparent),
            center=Offset(size.width,size.height),radius=radius*.70f)
        val ground=Brush.linearGradient(listOf(card,lerp(card,base,.64f),base))
        val sheen=Brush.verticalGradient(listOf(Color.White.copy(alpha=.085f),Color.Transparent),endY=(size.height*.42f).coerceAtLeast(1f))
        onDrawBehind { drawRect(ground);drawRect(glow);drawRect(edge);drawRect(sheen) }
    }

@Composable private fun ExactBar(label:String,amount:Long,maximum:Long,currency:String,tint:Color){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,color=muted,style=MaterialTheme.typography.labelLarge,modifier=Modifier.weight(1f))
        FinAmount(money(amount,currency),MaterialTheme.typography.titleMedium,tint)
    }
    FinProgress(if(maximum>0L)(amount.toDouble()/maximum).toFloat() else 0f,tint)
}

@Composable internal fun MoneyActivityPanel(report:InsightReport,currency:String){
    val totals=report.totals
    val maximum=maxOf(totals.net,totals.income,totals.movement,1L)
    Panel {
        Text("Money activity",style=MaterialTheme.typography.titleLarge)
        ExactBar("Net spending",totals.net,maximum,currency,lime)
        ExactBar("Income recorded",totals.income,maximum,currency,cyan)
        ExactBar("Other money movement",totals.movement,maximum,currency,warm)
        Text("Card repayments, own-account transfers and other non-expense movements are not spending. Recorded amounts do not represent an account balance.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun PeriodComparison(report:InsightReport,currency:String){
    val previous=report.previousNet?:return
    val range=report.range?:return
    val maximum=maxOf(report.totals.net,previous,1L)
    val fmt=DateTimeFormatter.ofPattern("d MMM yy")
    val prior=report.comparisonRange?:return
    val prevStart=prior.start
    val prevEnd=prior.end
    Panel {
        Text("Period comparison",style=MaterialTheme.typography.titleLarge)
        ExactBar("${range.start.format(fmt)} – ${range.end.format(fmt)}",report.totals.net,maximum,currency,lime)
        ExactBar("${prevStart.format(fmt)} – ${prevEnd.format(fmt)}",previous,maximum,currency,cyan)
        Text("Equal-length recorded spending periods · ${range.days} days each",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}

/** Focus only one category at a time. A full ring means >= limit; the exact
 * over-limit amount remains visible, so clamping the drawing cannot hide it. */
@Composable internal fun BudgetFocus(progress:List<BudgetProgress>,currency:String,onEdit:(BudgetProgress)->Unit){
    if(progress.isEmpty())return
    var focused by remember(currency){mutableStateOf(progress.first().budget.category)}
    val selectedBudget=progress.firstOrNull{it.budget.category==focused}?:progress.first()
    val tint=if(selectedBudget.level>=100)warm else if(selectedBudget.level>=80)cyan else lime
    val fraction=selectedBudget.ringFraction
    val percent=selectedBudget.fraction*100
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(raised).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            progress.forEach{p->key(p.budget.category){
                FinPill(p.budget.category,p.budget.category==selectedBudget.budget.category,{focused=p.budget.category})
            }}
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Box(Modifier.size(102.dp).semantics{contentDescription="Category budget used: "+money(selectedBudget.spent,currency)+" of "+money(selectedBudget.budget.limitMinor,currency)},contentAlignment=Alignment.Center){
                Canvas(Modifier.matchParentSize()){
                    val stroke=12.dp.toPx()
                    val bounds=Size((size.width-stroke).coerceAtLeast(0f),(size.height-stroke).coerceAtLeast(0f))
                    val origin=Offset(stroke/2,stroke/2)
                    drawArc(outline,-90f,360f,false,topLeft=origin,size=bounds,style=Stroke(stroke))
                    if(fraction>0f)drawArc(tint,-90f,360f*fraction,false,topLeft=origin,size=bounds,style=Stroke(stroke,cap=StrokeCap.Round))
                }
                Text(if(percent>=1000) ">999%" else "${percent.toInt()}%",color=tint,style=MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(selectedBudget.budget.category,style=MaterialTheme.typography.titleMedium)
                FinAmount(money(if(selectedBudget.overMinor>0L)selectedBudget.overMinor else selectedBudget.remainingMinor,currency),
                    MaterialTheme.typography.headlineSmall,tint)
                Text(if(selectedBudget.overMinor>0L)"Over limit" else if(selectedBudget.remainingMinor==0L)"Limit reached" else "Remaining this cycle",
                    color=muted,style=MaterialTheme.typography.bodySmall)
                Text(money(selectedBudget.spent,currency)+" / "+money(selectedBudget.budget.limitMinor,currency),color=muted,style=MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onClick={onEdit(selectedBudget)},modifier=Modifier.fillMaxWidth()){Text("Edit selected limit")}
    }
}

/** Compact, scoped summary. No claim of a live account balance or available cash. */
@Composable internal fun OverviewTiles(report:InsightReport,currency:String){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)){
        HorizontalDivider(color=outline)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text("Income recorded",color=muted,style=MaterialTheme.typography.bodySmall)
                FinAmount(money(report.totals.income,currency),MaterialTheme.typography.titleLarge,cyan)
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text("Other movement",color=muted,style=MaterialTheme.typography.bodySmall)
                FinAmount(money(report.totals.movement,currency),MaterialTheme.typography.titleLarge)
            }
        }
        Text("Movement is not spending or an account balance.",style=MaterialTheme.typography.bodySmall,color=muted)
        HorizontalDivider(color=outline)
    }
}

/** Show one actionable category with the highest absolute excess over its
 * straight-line allowance. Exact amounts update immediately; no tweened totals. */
@Composable internal fun CycleBudgetPace(snapshot:Snapshot,currency:String,today:java.time.LocalDate,cycle:RecurringCycle){
    val rows=remember(snapshot,currency,today,cycle){MonthlyBudgets.pace(snapshot,currency,today,cycle=cycle)}
    if(rows.isEmpty())return
    val focus=rows.first()
    val over=rows.count{it.aheadMinor>0}
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        FinSection("Budget pace", "${focus.elapsedDays} of ${focus.cycleDays} days elapsed · ${focus.daysLeft} remaining")
        if(over==0)Text("No recorded category is above its straight-line allowance.",color=cyan,style=MaterialTheme.typography.bodyMedium)
        else{
            Text("${focus.progress.budget.category} · ${if(over==1)"1 category" else "$over categories"} above pace",
                style=MaterialTheme.typography.titleMedium)
            FinAmount(money(focus.aheadMinor,currency),MaterialTheme.typography.headlineSmall,warm)
            Text("Above its elapsed-day allowance of "+money(focus.plannedMinor,currency),style=MaterialTheme.typography.bodySmall,color=muted)
            focus.remainingPerDay?.let{headroom->
                Text(money(headroom,currency)+" remaining allowance per day",style=MaterialTheme.typography.bodyMedium,color=ivory)
            }
        }
        Text("Based on recorded net spending and an even daily allocation. This is not a forecast or a bank balance.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}
