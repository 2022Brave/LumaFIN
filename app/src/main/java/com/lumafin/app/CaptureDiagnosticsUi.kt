package com.lumafin.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lumafin.app.ledger.AlertReason
import com.lumafin.app.notifications.CaptureDiagnostics
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun CaptureDiagnosticsPanel(activity:MainActivity,revision:Int){
    var expanded by remember{mutableStateOf(false)}
    var refresh by remember{mutableIntStateOf(0)}
    val sms=remember(revision,refresh,expanded){CaptureDiagnostics.sms(activity)}
    val notices=remember(revision,refresh,expanded){CaptureDiagnostics.notifications(activity)}
    fun stamp(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM · HH:mm"))
    Panel {
        Text("Capture health",style=MaterialTheme.typography.titleLarge)
        Text("See why payment alerts were skipped. No message text, amounts, names or account details are saved in diagnostics.",color=muted,style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){Text(if(expanded)"Hide diagnostics" else "View diagnostics")}
        AnimatedVisibility(expanded){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Last SMS scan",style=MaterialTheme.typography.titleMedium)
                if(sms==null)Text("No scan recorded yet.",color=muted)
                else if(sms.failed)Text("Scan failed · ${stamp(sms.at)}. Check SMS permission or secure storage.",color=warm)
                else{
                    Text("${stamp(sms.at)} · ${sms.days}-day window",color=muted,style=MaterialTheme.typography.bodySmall)
                    Text("${sms.rows} inbox rows · ${sms.approved} approved sender alerts",color=ivory)
                    listOf(AlertReason.RECOGNIZED to "Recognized payments",AlertReason.UNAPPROVED to "Unapproved senders",
                        AlertReason.SENSITIVE to "Sensitive / OTP filtered",AlertReason.NOTICE to "Notices / promotions",
                        AlertReason.NO_ACTION to "No payment action",AlertReason.AMOUNT_UNCLEAR to "Amount ambiguous / unsupported",
                        AlertReason.INVALID to "Invalid alerts").forEach{(reason,name)->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text(name,color=muted,style=MaterialTheme.typography.bodyMedium)
                            Text((sms.reasons[reason]?:0).toString(),color=if(reason==AlertReason.RECOGNIZED)lime else ivory)
                        }
                    }
                    if(sms.capped)Text("Recent inbox row limit reached. Narrow the scan window.",color=warm)
                }
                HorizontalDivider(color=outline)
                Text("Payment notifications",style=MaterialTheme.typography.titleMedium)
                Text(if(notices.at>0)"Since last reset · updated ${stamp(notices.at)}" else "No approved notification activity recorded.",color=muted,style=MaterialTheme.typography.bodySmall)
                Text("${notices.inspected} inspected · ${notices.recognized} recognized")
                Text("${notices.stored} ledger updates · ${notices.duplicate} repeats",color=muted)
                if(notices.errors>0||notices.overflow>0)Text("${notices.errors} storage errors · ${notices.overflow} queue overflow. Use SMS scan or share the receipt to recover missed alerts.",color=warm)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(onClick={refresh++},modifier=Modifier.weight(1f)){Text("Refresh")}
                    TextButton(onClick={CaptureDiagnostics.clear(activity);refresh++},modifier=Modifier.weight(1f)){Text("Reset counts")}
                }
            }
        }
    }
}
