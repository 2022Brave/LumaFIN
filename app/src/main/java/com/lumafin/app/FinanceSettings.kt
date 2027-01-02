package com.lumafin.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.lumafin.app.ledger.Snapshot
import com.lumafin.app.ledger.Result
import com.lumafin.app.ledger.Period
import com.lumafin.app.ledger.DateRange
import com.lumafin.app.ledger.ReportPeriods
import java.time.LocalDate

@Composable internal fun SettingsPanel(activity:MainActivity,revision:Int,palette:FinancePalette,select:(FinancePalette)->Unit,snapshot:Snapshot,changeRules:((Snapshot)->Result)->Boolean,selectedPeriod:Period,selectedRange:DateRange,openCapture:()->Unit) {
    FinSection("Settings")
    var expanded by rememberSaveable { mutableStateOf("") }
    fun toggle(id:String){expanded=if(expanded==id)"" else id}
    SettingsGroup("Appearance","Choose an ambient colour palette",expanded=="appearance",{toggle("appearance")}) {
    val glass=activity.glassEnabled
    Row(verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Text("Ambient Liquid Glass")
            Text("Translucent panels and dock, plus bounded dashboard refraction. Text stays sharp; power or thermal restrictions use solid surfaces.",color=muted,style=MaterialTheme.typography.bodySmall)
            Text(LocalGlassSupport.current.label,color=cyan,style=MaterialTheme.typography.labelSmall)
        }
        Switch(checked=glass,onCheckedChange=activity::configureGlass)
    }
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
    }
    val smsStatus=remember(revision){SmsIngress.settings(activity)}
    SettingsGroup("Automatic capture",if(activity.visualPreview)"Disabled in visual preview" else "SMS "+(if(smsStatus.enabled && SmsIngress.canRead(activity))"enabled" else "not active")+" · receipts & notifications",expanded=="capture",{toggle("capture")}) {
        if(activity.visualPreview) Text("Use only synthetic receipts with the manual document picker. Live alerts and location are disabled.",color=muted)
        else Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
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
    SettingsGroup("Salary cycle & reporting","Salary day ${activity.salaryDay} · reporting periods",expanded=="salary",{toggle("salary")}){SalarySettings(activity)}
    SettingsGroup("Merchant recognition","Learn from your corrections",expanded=="merchant",{toggle("merchant")}){CategoryModelSettings(activity);MerchantPreferencesPanel(snapshot,changeRules)}
    SettingsGroup("Evening reminders","Private expense sorting and bill due alerts",expanded=="review",{toggle("review")}){if(activity.visualPreview)Text("Background reminders are disabled in the preview.",color=muted) else EveningSortSettings(activity,revision)}
    SettingsGroup("Motion, sound & haptics","Interaction feedback and display benchmark",expanded=="motion",{toggle("motion")}){
        FeedbackSettings(activity)
        var diagnostics by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress{diagnostics=!diagnostics},verticalAlignment=Alignment.CenterVertically){
            Text("Advanced display diagnostics",modifier=Modifier.weight(1f));FinChevron(diagnostics)
        }
        AnimatedVisibility(diagnostics,enter=expandVertically(FinMotion.panel())+fadeIn(),exit=shrinkVertically(FinMotion.panel())+fadeOut()){
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                PrecisionMotionPreview()
                FrameBenchmarkSettings(activity)
                GlassValidationPanel(activity)
            }
        }
    }
    val installedVersion=remember(activity){runCatching { activity.packageManager.getPackageInfo(activity.packageName,0).versionName }.getOrNull().orEmpty()}
    SettingsGroup("App updates",if(activity.visualPreview)"Preview · separate installation" else if(installedVersion.isNotBlank())"Installed v$installedVersion · signed updates" else "Signed updates",expanded=="updates",{toggle("updates")}) {
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            UpdateEntry(activity)
            HorizontalDivider()
            Text("What's new",style=MaterialTheme.typography.titleMedium)
            Text("v0.30.0 — PhonePe receipt layout recognition, printed timestamps, compact ledger and simpler capture settings.",color=muted)
            Text("v0.29.0 — Silk ledger, exact chart geometry and precision emphasis; receipt conflict safeguards retained.",color=muted)
            Text("v0.28.1 — Safer timestamp replay and OCR status, page and caption conflict detection.",color=muted)
            Text("v0.28.0 — Reconciliation and searchable original-purchase selection.",color=muted)
            Text("v0.27.0 — Observed salary-cycle analytics and stricter payment evidence.",color=muted)
            Text("v0.26.0 — Capture conflict checks, safer reconciliation, merchant intelligence, shared glass surfaces and foreground power-aware rendering.",color=muted)
            Text("v0.24.0 — Synthetic flat/glass validation scene, frame-clock cadence reporting and more detailed parked CarLink sensor evidence.",color=muted)
            Text("v0.23.0 — Custom dashboard cards, native card refraction, budget overview, and adjustable spending scenarios.",color=muted)
            Text("v0.22.0 — Smoother native motion, rolling summary digits, compact financial tiles, optional local category suggestions, wider local-language recognition and reference currency/trip tools.",color=muted)
            Text("v0.21.0 — Financial intelligence: contextual SMS parsing, masked account and card observations, due-date reminders, and an unrecognized-payment queue. Notices never count as spending.",color=muted)
            var older by rememberSaveable{mutableStateOf(false)}
            TextButton(onClick={older=!older}){Text(if(older)"Hide older releases" else "Show older releases");FinChevron(older)}
            AnimatedVisibility(older){Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("v0.20.0 — Improved local merchant learning, remaining-cycle spending forecasts and provisional pace scenarios, smoother review calculations and expanded CarLink and display validation reports.",color=muted)
            Text("v0.19.0 — Clearer SMS scan ranges, capture reconciliation, compact sorting and settings, improved recognition and directional motion.",color=muted)
            Text("v0.18.0 — Salary-cycle budgets, alerts, forecasts and scoped exports; predictive back, grouped payment types, stronger recognition and shareable device validation reports.",color=muted)
            Text("v0.17.0 — Salary-cycle and custom date reports, date-bounded SMS import, cautious settlement matching, compact settings, navigation and optional interaction feedback.",color=muted)
            Text("v0.16.0 — Editable merchant preferences, saved receipt recovery, capture health, stronger SMS handling and receipt time recognition.",color=muted)
            Text("v0.15.0 — Merchant learning, private evening reminders, improved payment recognition, a live frame-time benchmark and CarLink pairing diagnostics.",color=muted)
            Text("v0.14.0 — Dark receipt recognition, payment metadata, one-tap evening sorting, foreground share-location capture and more expressive transitions.",color=muted)
            Text("v0.13.0 — Recognition, independent category forecasts, CarLink diagnostics and adaptive refresh.",color=muted)
            Text("v0.12.0 — Import up to ten receipts at once, real document-level progress and independent save, match, duplicate, review and failure outcomes.",color=muted)
            Text("v0.11.0 — Focused analytics views, money activity and equal-period comparison, interactive budget ring, palette-aware gradient hero, exact transaction filters and independent receipt search.",color=muted)
            Text("v0.10.0 — Native D3Motion-inspired control responses, day drill-down, swipeable saved receipts, real import states, animated budget and fuel values.",color=muted)
            Text("v0.9.0 — Device lock, encrypted portable backup, category limits, private alerts, spending projections, adaptive refresh and experimental live CarLink.",color=muted)
            Text("v0.8.0 — Dashboard redesign, eight themes, animated charts, reference matching, category learning, trip tagging, export and edit history.",color=muted)
            Text("v0.7.0 — Auto receipt log & encrypted original, editable transactions, improved SMS capture, trip budgets in Vehicle, six themes and native motion.",color=muted)
            Text("v0.6.0 — New dashboard, analytics and navigation.",color=muted)
            }}
        }
    }
    SettingsGroup("Currency reference","Optional public FX estimates",expanded=="exchange",{toggle("exchange")}){if(activity.visualPreview)Text("Network requests are disabled in the preview.",color=muted) else CurrencyReferencePanel()}
    SettingsGroup("Reports","Export normalized transactions",expanded=="reports",{toggle("reports")}) {
        var exportPeriod by remember{mutableStateOf(selectedPeriod)}
        var exportCustom by remember{mutableStateOf(selectedRange)}
        val range=ReportPeriods.range(exportPeriod,LocalDate.now(),activity.salaryDay,exportCustom)
        ReportPeriodControls(exportPeriod,exportCustom,activity.salaryDay,{exportPeriod=it},{exportCustom=it})
        Text("Export normalized transactions across all currencies for the selected dates. Records through today only. Confirmed linked refunds follow their original purchase; returns outside the selected dates are labelled separately. Files are unencrypted and exclude receipt images, account references and locations.",color=muted,style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={activity.chooseReport(false,range)},modifier=Modifier.weight(1f)) { Text("Export CSV") }
            Button(onClick={activity.chooseReport(true,range)},modifier=Modifier.weight(1f)) { Text("Export PDF") }
        }
        if(activity.exportStatus.isNotBlank()) Text(activity.exportStatus,color=cyan)
    }
    SettingsGroup("Security & backup","Biometrics, encrypted backup and privacy",expanded=="security",{toggle("security")}){
        if(activity.visualPreview)Text("This separate preview cannot restore or export a production backup. Keep the production app installed and use synthetic records only.",color=muted)
        else ProtectionSettings(activity)
        Text("Transaction data and original receipt files are encrypted on this device. SMS bodies are not retained. Location is optional; no financial data is sent during update checks.",color=muted)
    }
}

@Composable private fun SettingsGroup(title:String,summary:String,expanded:Boolean,toggle:()->Unit,content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=2.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).finPress(onClick=toggle),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(title,style=MaterialTheme.typography.titleMedium,color=ivory)
                Text(summary,style=MaterialTheme.typography.bodySmall,color=muted)
            }
            FinChevron(expanded)
        }
        AnimatedVisibility(expanded,enter=expandVertically(FinMotion.panel())+fadeIn(FinMotion.change()),
            exit=shrinkVertically(FinMotion.panel())+fadeOut(FinMotion.change())){
            Column(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
        }
        HorizontalDivider(color=outline.copy(alpha=.55f))
    }
}


@Composable private fun EveningSortSettings(activity:MainActivity,revision:Int){
    val reminder=com.lumafin.app.notifications.SortReminders
    val enabled=remember(revision){reminder.enabled(activity)}
    val hour=remember(revision){reminder.hour(activity)}
    val minute=remember(revision){reminder.minute(activity)}
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("Evening reminders",style=MaterialTheme.typography.titleLarge)
                Text("Private alerts for expenses needing review and bills due within three days or recently overdue.",color=muted,style=MaterialTheme.typography.bodySmall)
            }
            Switch(enabled,{activity.configureSortReminder(it,hour,minute)})
        }
        if(enabled){
            val times=(18..23).flatMap{h->listOf(h*60,h*60+30)}
            Choice("Reminder time",(times+hour*60+minute).distinct().sorted(),hour*60+minute,
                {v->java.time.LocalTime.of(v/60,v%60).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))}){
                activity.configureSortReminder(true,it/60,it%60)
            }
            Text("Local time · Android may delay delivery to save battery.",color=muted,style=MaterialTheme.typography.bodySmall)
            if(!reminder.permitted(activity))TextButton(onClick={activity.configureSortReminder(true,hour,minute)}){Text("Allow notifications")}
        }
    }
}

