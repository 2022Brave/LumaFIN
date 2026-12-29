package com.lumafin.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.lumafin.app.receipt.ReceiptLocation
import com.lumafin.app.sms.SmsIngress
import com.lumafin.app.notifications.PaymentNotifications
import com.lumafin.app.update.UpdateEntry

@Composable internal fun SettingsPanel(activity:MainActivity,revision:Int,palette:FinancePalette,select:(FinancePalette)->Unit,openCapture:()->Unit) {
    FinSection("Settings","Personalize LumaFIN",Glyph.SETTINGS)
    Text("Color palettes",style=MaterialTheme.typography.titleLarge)
    FinancePalettes.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            pair.forEach { option ->
                val selected=option==palette
                val tint by animateColorAsState(if(selected) option.accent else outline,FinMotion.change(),label="Palette selection")
                Surface(modifier=Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).finPress(role=Role.RadioButton){select(option)}.semantics{this.selected=selected},shape=RoundedCornerShape(20.dp),color=option.card,
                    border=androidx.compose.foundation.BorderStroke(if(selected) 2.dp else 1.dp,tint)) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(25.dp).background(option.accent,CircleShape))
                            Box(Modifier.size(21.dp).background(option.secondary,CircleShape))
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.size(20.dp),contentAlignment=Alignment.Center){if(selected) FinGlyph(Glyph.CHECK,option.accent,Modifier.size(18.dp))}
                        }
                        Text(option.name,color=Color.White,style=MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
    Card(colors=CardDefaults.cardColors(containerColor=surface)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Capture & permissions",style=MaterialTheme.typography.titleLarge)
            val sms=remember(revision) { SmsIngress.settings(activity) }
            Text("SMS: "+when { !SmsIngress.canRead(activity)->"Permission not granted"; !sms.enabled->"Paused"; else->"Enabled" },color=muted)
            Text("Notifications: "+if(PaymentNotifications.granted(activity)) "Access granted" else "Not granted",color=muted)
            Button(onClick=openCapture,modifier=Modifier.fillMaxWidth()) { Text("Configure automatic payment capture") }
            val enabled=remember(revision) { ReceiptLocation.enabled(activity) }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Receipt location")
                    Text("Use a recent or one-time permitted device fix when sharing. No background tracking.",color=muted,style=MaterialTheme.typography.bodySmall)
                }
                Switch(checked=enabled,onCheckedChange={activity.enableReceiptLocation(it)})
            }
            if(enabled && !ReceiptLocation.allowed(activity)) TextButton(onClick={activity.enableReceiptLocation(true)}) { Text("Grant location permission") }
        }
    }
    Card(colors=CardDefaults.cardColors(containerColor=surface)) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("App updates",style=MaterialTheme.typography.titleLarge)
            Text("Installed v0.14.0",color=muted)
            UpdateEntry(activity)
            HorizontalDivider()
            Text("What's new",style=MaterialTheme.typography.titleMedium)
            Text("v0.14.0 — Dark receipt recognition, payment metadata, one-tap evening sorting, foreground share-location capture and more expressive transitions.",color=muted)
            Text("v0.13.0 — Recognition, independent category forecasts, CarLink diagnostics and adaptive refresh.",color=muted)
            Text("v0.12.0 — Import up to ten receipts at once, real document-level progress and independent save, match, duplicate, review and failure outcomes.",color=muted)
            Text("v0.11.0 — Focused analytics views, money activity and equal-period comparison, interactive budget ring, palette-aware gradient hero, exact transaction filters and independent receipt search.",color=muted)
            Text("v0.10.0 — Native D3Motion-inspired control responses, day drill-down, swipeable saved receipts, real import states, animated budget and fuel values.",color=muted)
            Text("v0.9.0 — Device lock, encrypted portable backup, category limits, private alerts, spending projections, adaptive refresh and experimental live CarLink.",color=muted)
            Text("v0.8.0 — Dashboard redesign, eight themes, animated charts, reference matching, category learning, trip tagging, export and edit history.",color=muted)
            Text("v0.7.0 — Auto receipt log & encrypted original, editable transactions, improved SMS capture, trip budgets in Vehicle, six themes and native motion.",color=muted)
            Text("v0.6.0 — New dashboard, analytics and navigation.",color=muted)
        }
    }
    Panel {
        Text("Reports",style=MaterialTheme.typography.titleLarge)
        Text("Export all normalized transactions to a location you choose. Reports are unencrypted files; no receipt images, account references or locations are included.",color=muted,style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={activity.chooseReport(false)},modifier=Modifier.weight(1f)) { Text("Export CSV") }
            Button(onClick={activity.chooseReport(true)},modifier=Modifier.weight(1f)) { Text("Export PDF") }
        }
        if(activity.exportStatus.isNotBlank()) Text(activity.exportStatus,color=cyan)
    }
    ProtectionSettings(activity)
    Text("Privacy & storage",style=MaterialTheme.typography.titleLarge)
    Text("Transaction data and original receipt files are encrypted on this device. SMS bodies are not retained. Location is optional; no financial data is sent during update checks.",color=muted)
}
