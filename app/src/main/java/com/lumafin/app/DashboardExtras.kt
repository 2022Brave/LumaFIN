package com.lumafin.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val LumaEase = CubicBezierEasing(.22f,1f,.36f,1f)
internal fun transactionAmount(e: Evidence): String = when {
    e.status != Status.SETTLED -> money(e.minor,e.currency)
    e.kind.expense -> "−"+money(e.minor,e.currency)
    e.kind.adjustment || e.kind == Kind.INCOME -> "+"+money(e.minor,e.currency)
    else -> money(e.minor,e.currency)
}
internal fun categoryGlyph(e: Evidence): Glyph = when {
    e.kind.adjustment || e.kind==Kind.INCOME -> Glyph.DOWN
    !e.kind.expense -> Glyph.TRANSFER
    e.category=="Fuel" -> Glyph.FUEL
    e.category=="Food" -> Glyph.FOOD
    e.category=="Stay" -> Glyph.STAY
    e.category=="Shopping" -> Glyph.SHOP
    e.category in listOf("Transport","Tolls","Parking") -> Glyph.VEHICLE
    else -> Glyph.RECEIPT
}

/** One readable ledger grammar on both screens. Amounts are exact, never scaled
 * during a gesture; wide values/large accessibility text get the full line. */
@Composable internal fun LedgerLine(entry:Entry,expanded:Boolean?=null,onClick:()->Unit) {
    val e=entry.canonical
    val tint=if(e.status!=Status.SETTLED) warm else if(e.kind.adjustment||e.kind==Kind.INCOME) cyan else ivory
    val type=if(e.kind.expense) e.category.ifBlank{"Uncategorized"} else e.kind.label
    val time=Instant.ofEpochMilli(e.epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if(expanded==null) "d MMM · HH:mm" else "HH:mm"))
    val status=Insights.ledgerStatus(e)
    val amount=transactionAmount(e)
    val fontScale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=56.dp).finPress(onClick=onClick)
        .semantics { if(expanded!=null) stateDescription=if(expanded) "Expanded" else "Collapsed" }
        .padding(vertical=8.dp)) {
        val stack=maxWidth < 300.dp || fontScale >= 1.3f || amount.length>13
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
            FinGlyph(categoryGlyph(e),tint,Modifier.size(24.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(e.party.ifBlank{e.kind.label},fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text("$time · $type",color=muted,style=MaterialTheme.typography.bodySmall)
                if(stack) {
                    FinAmount(amount,MaterialTheme.typography.titleMedium,tint)
                    if(e.status!=Status.SETTLED||!e.kind.expense)Text(status,color=if(e.status==Status.SETTLED)muted else warm,style=MaterialTheme.typography.bodySmall)
                }
            }
            if(!stack) Column(Modifier.weight(.95f),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                FinAmount(amount,MaterialTheme.typography.titleMedium.copy(textAlign=androidx.compose.ui.text.style.TextAlign.End),tint)
                if(e.status!=Status.SETTLED||!e.kind.expense)Text(status,color=if(e.status==Status.SETTLED)muted else warm,style=MaterialTheme.typography.bodySmall,
                    textAlign=androidx.compose.ui.text.style.TextAlign.End)
            }
            if(expanded!=null) FinChevron(expanded)
        }
    }
}

@Composable internal fun RecentActivity(s: Snapshot, currency: String, trip: String?, range: DateRange?,today:LocalDate, onAll:()->Unit,onEdit:(Entry)->Unit) {
    val entries=remember(s,currency,trip,range,today) {
        Insights.recentHistory(s,currency,trip,range,today).take(4)
    }
    if(entries.isEmpty()) return
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Recent activity",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
            TextButton(onClick=onAll) { Text("Open activity") }
        }
        entries.forEachIndexed { index,entry ->
            LedgerLine(entry,onClick={onEdit(entry)})
            if(index!=entries.lastIndex) HorizontalDivider(color=outline.copy(alpha=.65f))
        }
    }
}

@Composable internal fun MonthlyInsights(s: Snapshot, currency:String, trip:String?, today:LocalDate,
                                          cycle:RecurringCycle=RecurringCycle(), previousSalary:Boolean=false) {
    val cycles=remember(s,currency,trip,today,cycle) { AdvancedInsights.cycles(s,currency,trip,today,cycle) }
    val recurring=remember(s,currency,today,trip) { if(trip==null) AdvancedInsights.recurring(s,currency,today) else emptyList() }
    if(cycles.all { it.count==0 }) return
    val max=cycles.maxOf { it.net }.coerceAtLeast(1L)
    var selected by remember(cycle,cycles.last().range,previousSalary,currency,trip) {
        mutableIntStateOf(if(previousSalary) cycles.lastIndex-1 else cycles.lastIndex)
    }
    val dateFormat=DateTimeFormatter.ofPattern("d MMM yy")
    fun label(c:CycleSpend) = if(cycle.isSalary)
        "${c.range.start.format(dateFormat)} – ${c.observedThrough.format(dateFormat)}"
    else c.range.start.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
    Panel {
        Text(if(cycle.isSalary) "Six salary cycles" else "Six-month trend",style=MaterialTheme.typography.titleLarge)
        val current=cycles[selected]
        if(current.count==0) Text("No recorded purchases",style=MaterialTheme.typography.titleMedium,color=ivory)
        else FinAmount(money(current.net,currency),MaterialTheme.typography.headlineMedium,lime)
        Text(label(current)+if(current.partial) " · to date" else "",color=muted)
        Row(Modifier.fillMaxWidth().height(126.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            cycles.forEachIndexed { i,c ->
                val fraction=rememberUpdatedState((c.net.toDouble()/max).toFloat().coerceIn(0f,1f))
                val tint=androidx.compose.animation.animateColorAsState(if(i==selected) lime else raised,FinMotion.change(),label="Cycle selection")
                Column(Modifier.weight(1f).fillMaxHeight().clickable { selected=i }.semantics {
                    contentDescription=label(c)+(if(c.partial) ", to date" else "")+": "+
                        (if(c.count==0) "No recorded purchases" else money(c.net,currency))
                    this.selected=i==selected
                },horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.BottomCenter) {
                        PrecisionBar(fraction,tint,Modifier.fillMaxWidth(.68f).fillMaxHeight())
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(c.range.start.format(DateTimeFormatter.ofPattern("MMM")),color=if(i==selected) lime else muted,style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(if(cycle.isSalary) "Labels show cycle start months. Returns reduce the original purchase cycle."
            else "Tap a month. Returns reduce the original purchase month.",color=muted,style=MaterialTheme.typography.bodySmall)
        if(cycles.last().partial) Text("Latest bar covers only the elapsed days; an empty bar need not mean no spending.",
            color=muted,style=MaterialTheme.typography.bodySmall)
    }
    if(recurring.isNotEmpty()) Panel {
        Text("Possible recurring payments",style=MaterialTheme.typography.titleLarge)
        Text("Three monthly, equal-amount subscription purchases. Check the merchant before treating these as recurring.",color=muted,style=MaterialTheme.typography.bodySmall)
        recurring.forEach { hint ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(hint.merchant,fontWeight=FontWeight.SemiBold)
                    Text("Last: "+hint.lastDate.format(DateTimeFormatter.ofPattern("d MMM")),style=MaterialTheme.typography.labelMedium,color=muted)
                }
                Text(money(hint.amount,currency),color=ivory,fontWeight=FontWeight.Medium)
            }
        }
    }
}

@Composable internal fun ActiveTripPanel(s:Snapshot, selected:String?,currency:String,start:(Int)->Unit,stop:()->Unit) {
    val active=s.activeTrip
    val now=System.currentTimeMillis()
    val isActive=active!=null && now<active.endsAt
    var days by remember { mutableIntStateOf(2) }
    Panel {
        Text("Automatic trip tagging",style=MaterialTheme.typography.titleLarge)
        if(isActive && active!=null) {
            FinChip("Active",lime)
            Text(active.trip+" · "+active.currency,style=MaterialTheme.typography.titleMedium)
            Text("Until "+Instant.ofEpochMilli(active.endsAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM · HH:mm")),color=muted)
            OutlinedButton(onClick=stop,modifier=Modifier.fillMaxWidth()) { Text("Stop automatic tagging") }
        } else {
            Text("New, settled expenses in the chosen currency will be tagged during the trip. Receipts without a known payment time are not auto-tagged.",color=muted,style=MaterialTheme.typography.bodySmall)
            if(selected==null || s.budgets.none { it.trip==selected && it.currency==currency }) Text("Select a saved trip budget first.",color=muted)
            else {
                Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    listOf(1,2,3,7).forEach { n -> FilterChip(days==n,onClick={days=n},label={Text("$n d")}) }
                }
                Button(onClick={start(days)},modifier=Modifier.fillMaxWidth()) { Text("Start tagging · $selected",maxLines=2) }
            }
        }
    }
}

@Composable internal fun AuditTrail(entry: Entry, undo:(String)->Unit) {
    var show by remember { mutableStateOf(false) }
    var verify by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress { show=!show },verticalAlignment=Alignment.CenterVertically) {
        Text(if(show) "Hide evidence & edits" else "Evidence & edit history",color=lime,modifier=Modifier.weight(1f))
        FinChevron(show)
    }
    AnimatedVisibility(show,enter=fadeIn(FinMotion.change())+expandVertically(FinMotion.panel()),exit=fadeOut(FinMotion.exit())+shrinkVertically(FinMotion.exit())) {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            entry.evidence.takeLast(20).forEach { e ->
                Text(e.source.name.lowercase().replace('_',' ').replaceFirstChar { it.uppercase() }+" · "+e.kind.label+" · "+money(e.minor,e.currency)+" · "+e.status.name.lowercase(),
                    color=muted,style=MaterialTheme.typography.bodySmall)
            }
            if(entry.revisions.isNotEmpty()) Text("Recorded corrections",fontWeight=FontWeight.SemiBold)
            entry.revisions.takeLast(10).asReversed().forEach { r ->
                Text(Instant.ofEpochMilli(r.editedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM · HH:mm:ss"))+
                    if(r.undo) " · Undo" else " · Edited",color=cyan,style=MaterialTheme.typography.labelMedium)
                Text(r.before.kind.label+" · "+money(r.before.minor,r.before.currency)+" · "+r.before.category+" → "+
                    r.after.kind.label+" · "+money(r.after.minor,r.after.currency)+" · "+r.after.category,color=muted,style=MaterialTheme.typography.bodySmall)
            }
            val revision=entry.revisions.lastOrNull()
            if(revision!=null && !revision.undo && revision.after==entry.canonical) OutlinedButton(onClick={verify=true}) { Text("Undo last edit") }
        }
    }
    if(verify) AlertDialog(onDismissRequest={verify=false},title={Text("Restore previous transaction?")},
        text={Text("The original evidence and edit history stay saved. Existing refund and duplicate checks still apply.")},
        confirmButton={Button(onClick={undo(entry.id);verify=false}) {Text("Restore")}},
        dismissButton={TextButton(onClick={verify=false}) {Text("Cancel")}})
}
