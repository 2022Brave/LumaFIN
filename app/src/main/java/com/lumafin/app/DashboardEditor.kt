package com.lumafin.app

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import java.time.LocalDate

@Composable internal fun DashboardEditor(initial:DashboardLayout,onDismiss:()->Unit,onSave:(DashboardLayout)->Unit){
    var draft by remember(initial){mutableStateOf(initial)}
    val move by rememberUpdatedState<(DashboardWidget,Int)->Unit>({widget,delta->draft=draft.move(widget,delta)})
    AlertDialog(onDismissRequest=onDismiss,title={Text("Customize dashboard")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Hold a handle to reorder, or use the arrows. Spending, import and review always stay available.",color=muted,style=MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.heightIn(max=360.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                items(draft.order,key={it.name}){widget->
                    val position=draft.order.indexOf(widget)
                    Column(Modifier.animateItem(placementSpec=spring(dampingRatio=.88f,stiffness=500f))
                        .fillMaxWidth().background(raised,RoundedCornerShape(14.dp)).padding(horizontal=8.dp,vertical=4.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.size(44.dp).semantics{contentDescription="Hold to reorder "+widget.label}
                                .pointerInput(widget){
                                    var offset=0f
                                    val threshold=84.dp.toPx()
                                    detectDragGesturesAfterLongPress(onDragStart={offset=0f},onDragEnd={offset=0f},onDragCancel={offset=0f}){change,amount->
                                        change.consume();offset+=amount.y
                                        while(offset>=threshold){move(widget,1);offset-=threshold}
                                        while(offset<=-threshold){move(widget,-1);offset+=threshold}
                                    }
                                },contentAlignment=Alignment.Center){Text("⠿",style=MaterialTheme.typography.headlineSmall,color=muted)}
                            Text(widget.label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                            Switch(checked=widget !in draft.hidden,onCheckedChange={draft=draft.toggle(widget)},
                                modifier=Modifier.semantics{contentDescription="Show "+widget.label})
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                            IconButton(enabled=position>0,onClick={move(widget,-1)},modifier=Modifier.semantics{contentDescription="Move "+widget.label+" up"}){Text("↑")}
                            IconButton(enabled=position<draft.order.lastIndex,onClick={move(widget,1)},modifier=Modifier.semantics{contentDescription="Move "+widget.label+" down"}){Text("↓")}
                        }
                    }
                }
            }
            TextButton(onClick={draft=DashboardLayout.defaults}){Text("Reset defaults")}
        }
    },confirmButton={Button(onClick={onSave(draft)}){Text("Save")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable internal fun DashboardBudgets(snapshot:Snapshot,currency:String,today:LocalDate,cycle:RecurringCycle,onOpen:()->Unit){
    val progress=remember(snapshot,currency,today,cycle){MonthlyBudgets.progress(snapshot,currency,today,cycle=cycle)}
    Panel{
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Current-cycle budgets",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            TextButton(onClick=onOpen){Text("Manage")}
        }
        Text(cycle.containing(today).displayRange()+" · all trips",color=muted,style=MaterialTheme.typography.bodySmall)
        if(progress.isEmpty())Text("No limits configured.",color=muted)
        progress.sortedByDescending{it.fraction}.take(3).forEach{p->
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(p.budget.category,Modifier.weight(1f))
                Text(money(p.spent,currency)+" / "+money(p.budget.limitMinor,currency),color=if(p.level>=100)warm else lime,style=MaterialTheme.typography.labelMedium)
            }
            FinProgress(p.ringFraction,if(p.level>=100)warm else lime)
        }
        if(progress.size>3)Text("+${progress.size-3} more budgets",color=muted,style=MaterialTheme.typography.bodySmall)
    }
}
