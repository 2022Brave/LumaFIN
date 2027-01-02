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
    val manual=remember(revision,refresh,expanded){CaptureDiagnostics.sms(activity,true)}
    val backgroundScan=remember(revision,refresh,expanded){CaptureDiagnostics.sms(activity)}
    var showBackground by remember{mutableStateOf(false)}
    val sms=if(showBackground)backgroundScan else manual ?: backgroundScan
    val notices=remember(revision,refresh,expanded){CaptureDiagnostics.notifications(activity)}
    fun stamp(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM · HH:mm"))
    Panel {
        Text("Capture health",style=MaterialTheme.typography.titleLarge)
        Text("See why payment alerts were skipped. No message text, amounts, names or account details are saved in diagnostics.",color=muted,style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){Text(if(expanded)"Hide diagnostics" else "View diagnostics")}
        AnimatedVisibility(expanded){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("SMS scan results",style=MaterialTheme.typography.titleMedium)
                if(manual!=null&&backgroundScan!=null)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    FinPill("Manual import",!showBackground,{showBackground=false},Modifier.weight(1f))
                    FinPill("Background",showBackground,{showBackground=true},Modifier.weight(1f))
                }
                if(sms==null)Text("No scan recorded yet.",color=muted)
                else if(sms.failed)Text("Scan failed · ${stamp(sms.at)} · ${sms.scope}. Check SMS permission or secure storage.",color=warm)
                else{
                    Text("${stamp(sms.at)} · ${sms.scope.ifBlank{"${sms.days}-day window"}}",color=muted,style=MaterialTheme.typography.bodySmall)
                    Text("${sms.rows} inbox rows · ${sms.approved} approved sender alerts",color=ivory)
                    listOf(AlertReason.RECOGNIZED to "Recognized payments",AlertReason.UNAPPROVED to "Unapproved senders",
                        AlertReason.SENSITIVE to "Sensitive / OTP filtered",AlertReason.NOTICE to "Notices / promotions",
                        AlertReason.NO_ACTION to "No payment action",AlertReason.AMOUNT_UNCLEAR to "Amount ambiguous / unsupported",
                        AlertReason.REFERENCE_CONFLICT to "Conflicting UPI references", AlertReason.IDENTITY_CONFLICT to "Conflicting masked account / card", AlertReason.TIME_CONFLICT to "Conflicting payment times", AlertReason.SUSPICIOUS to "Suspicious APK links", AlertReason.INVALID to "Invalid alerts").forEach{(reason,name)->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                            Text(name,color=muted,style=MaterialTheme.typography.bodyMedium)
                            Text((sms.reasons[reason]?:0).toString(),color=if(reason==AlertReason.RECOGNIZED)lime else ivory)
                        }
                    }
                    Text("${sms.changed} new logs, review items or linked alerts",color=muted,style=MaterialTheme.typography.bodySmall)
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
