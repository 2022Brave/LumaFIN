package com.lumafin.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lumafin.app.storage.BudgetAlerts

@Composable internal fun LockedScreen(protection:AppProtection){
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),contentAlignment=Alignment.Center){
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
            Box(Modifier.size(64.dp).background(lime.copy(alpha=.13f),RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center){
                FinGlyph(Glyph.CHECK,lime,Modifier.size(35.dp))
            }
            Text("LumaFIN is locked",style=MaterialTheme.typography.headlineMedium)
            Text("Authenticate with your device to view your ledger.",color=muted)
            Button(onClick=protection::unlock,enabled=!protection.authenticating,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){
                Text(if(protection.authenticating)"Authenticating…" else "Unlock")
            }
            if(protection.message.isNotBlank())Text(protection.message,color=warm)
        }
    }
}

@Composable internal fun ProtectionSettings(activity:MainActivity){
    val protection=activity.protection
    Panel {
        Text("Privacy & app protection",style=MaterialTheme.typography.titleLarge)
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("Biometric / device lock")
                Text("Lock when leaving the app; hide screen previews and screenshots. Background capture stays enabled.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
            Switch(protection.enabled,onCheckedChange=protection::change,enabled=!protection.authenticating)
        }
        if(protection.enabled)OutlinedButton(onClick=protection::lock,modifier=Modifier.fillMaxWidth()){Text("Lock now")}
        if(protection.message.isNotBlank())Text(protection.message,color=warm,style=MaterialTheme.typography.bodySmall)
    }
    Panel {
        Text("Encrypted backup",style=MaterialTheme.typography.titleLarge)
        Text("Portable encrypted ledger, receipt images, budgets and vehicle trips. Use a unique passphrase of at least 12 characters. Keep it safe: LumaFIN cannot recover it.",color=muted,style=MaterialTheme.typography.bodySmall)
        Text("Restore only into an empty ledger; your current transactions will never be replaced. Backups do not include app permissions or Bluetooth credentials.",color=muted,style=MaterialTheme.typography.bodySmall)
        var action by remember { mutableStateOf<Boolean?>(null) }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(onClick={action=false},enabled=!activity.backupBusy,modifier=Modifier.weight(1f)){Text("Create backup")}
            OutlinedButton(onClick={action=true},enabled=!activity.backupBusy,modifier=Modifier.weight(1f)){Text("Restore")}
        }
        if(activity.backupStatus.isNotBlank()) FinStatus(if(activity.backupBusy)"Backup operation" else "Backup result",activity.backupStatus,cyan,activity.backupBusy,Glyph.RECEIPT)
        action?.let{restore->
            var password by remember{mutableStateOf("")}
            var confirm by remember{mutableStateOf("")}
            AlertDialog(onDismissRequest={password="";confirm="";action=null},title={Text(if(restore)"Restore encrypted backup" else "Encrypt backup")},
                text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    if(restore)Text("Select a LumaFIN backup. The existing ledger must be empty.")
                    OutlinedTextField(password,{password=it.take(256)},label={Text("Backup passphrase")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true)
                    if(!restore)OutlinedTextField(confirm,{confirm=it.take(256)},label={Text("Confirm passphrase")},visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),singleLine=true)
                }},
                confirmButton={Button(enabled=password.length>=12&&(restore||password==confirm),onClick={
                    val chars=password.toCharArray();password="";confirm="";action=null;activity.chooseBackup(restore,chars)
                }){Text(if(restore)"Choose backup" else "Save backup")}},
                dismissButton={TextButton(onClick={password="";confirm="";action=null}){Text("Cancel")}})
        }
    }
    Panel {
        Text("Motion & display",style=MaterialTheme.typography.titleLarge)
        val refresh=activity.refresh
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("High-refresh interaction")
                Text("Up to ${refresh.maxRate().toInt()} Hz at the current resolution when supported by Android. Returns to system control when idle.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
            Switch(refresh.enabled,onCheckedChange=refresh::set)
        }
        Text("System battery saver, display limits and animation settings are respected.",color=muted,style=MaterialTheme.typography.bodySmall)
    }
    Panel {
        Text("Budget notifications",style=MaterialTheme.typography.titleLarge)
        val enabled=activity.budgetNotificationsEnabled
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("80% and 100% of monthly limit")
                Text("Only generic reminders appear outside LumaFIN. No amounts or merchants in notifications.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
            Switch(enabled,onCheckedChange=activity::configureBudgetAlerts)
        }
        if(enabled&&!BudgetAlerts.permitted(activity))TextButton(onClick={activity.configureBudgetAlerts(true)}){Text("Grant notification permission")}
    }
}
