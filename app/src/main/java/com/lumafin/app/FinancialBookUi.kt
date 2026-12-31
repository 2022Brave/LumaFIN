package com.lumafin.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.*
import com.lumafin.app.ledger.Result
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class BookTab(val label:String){ACCOUNTS("Accounts"),BILLS("Bills"),UNREAD("Missed SMS")}
private fun observedAt(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("d MMM uuuu · h:mm a",Locale.ENGLISH))
private fun billDate(day:LocalDate)=day.format(DateTimeFormatter.ofPattern("d MMM uuuu",Locale.ENGLISH))
@Composable internal fun FinancialBookShortcut(snapshot:Snapshot,open:()->Unit){
    val count=remember(snapshot){snapshot.accountObservations.map{it.account}.distinct().size}
    val bills=remember(snapshot){snapshot.billObservations.count{it.state==BillState.OPEN}}
    val unread=remember(snapshot){snapshot.unreadPayments.count{!it.dismissed}}
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            FinGlyph(Glyph.CAPTURE,lime)
            Column(Modifier.weight(1f)){
                Text("Financial intelligence",style=MaterialTheme.typography.titleMedium)
                Text("$count accounts · $bills open bills · $unread unrecognized",color=muted,style=MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick=open){Text("Open")}
        }
    }
}
@Composable internal fun FinancialBookPanel(snapshot:Snapshot,showBills:Boolean,change:((Snapshot)->Result)->Boolean,openCapture:()->Unit,openAdd:()->Unit){
    FinSection("Financial intelligence","From approved SMS only",Glyph.CAPTURE)
    var tab by rememberSaveable(showBills){mutableStateOf(if(showBills)BookTab.BILLS else BookTab.ACCOUNTS)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        BookTab.entries.forEach{option->FinPill(option.label,tab==option,{tab=option},Modifier.weight(1f))}
    }
    AnimatedContent(targetState=tab,transitionSpec={fadeIn() togetherWith fadeOut()},label="Financial book"){shown->
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){
            when(shown){
                BookTab.ACCOUNTS->{
                    Text("Reported values aren't live bank balances. Accounts are grouped by sender header, masked ending and type; different banks or cards are not combined.",color=muted,style=MaterialTheme.typography.bodySmall)
                    val groups=remember(snapshot.accountObservations){snapshot.accountObservations.groupBy{it.account}.entries.sortedByDescending{it.value.maxOf{a->a.observedAt}}}
                    if(groups.isEmpty())Panel{Text("No identified accounts yet");Text("Enable approved SMS capture, then scan an inbox range.",color=muted);Button(onClick=openCapture){Text("Configure capture")}}
                    groups.forEach{(account,values)->key(account){
                        Panel {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text(account.issuer,style=MaterialTheme.typography.titleMedium)
                                    Text("${if(account.type==AccountType.CARD)"Card" else "Account"} · •••• ${account.suffix}",color=muted)
                                }
                                FinGlyph(Glyph.CAPTURE,lime)
                            }
                            values.filter{it.valueType!=ReportedValue.IDENTIFIED}.forEach{value->
                                Text(if(value.valueType==ReportedValue.BALANCE)"Last reported balance" else "Last reported available limit",color=muted)
                                value.minor?.let{Text(money(it,"INR"),style=MaterialTheme.typography.headlineSmall)}
                                Text("SMS received ${observedAt(value.observedAt)}",color=muted,style=MaterialTheme.typography.bodySmall)
                            }
                            if(values.none{it.valueType!=ReportedValue.IDENTIFIED})Text("No balance or limit reported.",color=muted)
                        }
                    }}
                }
                BookTab.BILLS->{
                    val today=LocalDate.now()
                    val open=remember(snapshot.billObservations){snapshot.billObservations.filter{it.state==BillState.OPEN}.sortedBy{it.due}}
                    val closed=remember(snapshot.billObservations){snapshot.billObservations.filter{it.state!=BillState.OPEN}.sortedByDescending{it.due}}
                    var showClosed by rememberSaveable{mutableStateOf(false)}
                    Text("Due notices do not add to spending. Mark paid only after checking your payment confirmation; this updates the reminder, not the ledger.",color=muted,style=MaterialTheme.typography.bodySmall)
                    if(open.isEmpty())Panel{Text("No open bills");Text("Explicit due notices with a total and complete date appear here after a scan.",color=muted);TextButton(onClick=openCapture){Text("Scan SMS")}}
                    (open+if(showClosed)closed else emptyList()).forEach{bill->key(bill.key){
                        Panel {
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text("${bill.type.label} · ${bill.issuer}",style=MaterialTheme.typography.titleMedium)
                                    if(bill.suffix.isNotEmpty())Text("•••• ${bill.suffix}",color=muted)
                                }
                                FinChip(when{bill.state==BillState.PAID->"Paid";bill.state==BillState.DISMISSED->"Dismissed";bill.due.isBefore(today)->"Overdue";bill.due==today->"Due today";else->"Upcoming"},if(bill.state==BillState.OPEN)warm else lime)
                            }
                            Text(money(bill.minor,"INR"),style=MaterialTheme.typography.headlineSmall)
                            Text("Due ${billDate(bill.due)}",color=muted)
                            if(bill.state==BillState.OPEN){
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Button(onClick={change{SmsFinancialBook.setBillState(it,bill.key,BillState.PAID)}},modifier=Modifier.weight(1f)){Text("Mark paid")}
                                    OutlinedButton(onClick={change{SmsFinancialBook.setBillState(it,bill.key,BillState.DISMISSED)}},modifier=Modifier.weight(1f)){Text("Dismiss")}
                                }
                            }else TextButton(onClick={change{SmsFinancialBook.setBillState(it,bill.key,BillState.OPEN)}}){Text("Reopen reminder")}
                        }
                    }}
                    if(closed.isNotEmpty())TextButton(onClick={showClosed=!showClosed}){Text(if(showClosed)"Hide closed bills" else "Show ${closed.size} closed bills")}
                }
                BookTab.UNREAD->{
                    val items=remember(snapshot.unreadPayments){snapshot.unreadPayments.filterNot{it.dismissed}}
                    Text("These payment-like SMS had ambiguous amounts, unsupported formats or conflicting payment references. No transaction or raw message was stored. Check the sender and receipt time in your SMS app, then add a verified expense or rescan.",color=muted,style=MaterialTheme.typography.bodySmall)
                    if(items.isEmpty())Panel{Text("No unrecognized payment alerts");TextButton(onClick=openCapture){Text("Scan SMS")}}
                    items.forEach{item->key(item.sourceId){
                        Panel{
                            Text(item.issuer,style=MaterialTheme.typography.titleMedium)
                            Text(observedAt(item.observedAt),color=muted)
                            Text("Payment details need verification",color=warm)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                OutlinedButton(onClick=openAdd,modifier=Modifier.weight(1f)){Text("Add manually")}
                                TextButton(onClick={change{SmsFinancialBook.dismissUnread(it,item.sourceId)}},modifier=Modifier.weight(1f)){Text("Dismiss")}
                            }
                        }
                    }}
                }
            }
        }
    }
}
