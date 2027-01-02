package com.lumafin.app.car

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luma.shared.carlink.*
import com.lumafin.app.FinStatus
import com.lumafin.app.Glyph
import com.lumafin.app.lime
import com.lumafin.app.cyan
import com.lumafin.app.muted
import com.lumafin.app.copyDiagnostic
import com.lumafin.app.ledger.RecordedCarTrip
import com.lumafin.app.ledger.Snapshot
import com.lumafin.app.ledger.Ledger
import com.lumafin.app.storage.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val labels=mapOf(
    0x0C to ("Engine RPM" to "rpm"),0x0D to ("Vehicle speed" to "km/h"),0x05 to ("Coolant" to "°C"),
    0x04 to ("Engine load" to "%"),0x11 to ("Throttle" to "%"),0x0F to ("Intake temperature" to "°C"),
    0x0B to ("Manifold pressure" to "kPa"),0x33 to ("Barometric pressure" to "kPa"),
    0x42 to ("Control module voltage" to "V"),0x2F to ("Fuel level" to "%"),
    0x10 to ("Mass air flow" to "g/s"),0x06 to ("Short fuel trim 1" to "%"),0x07 to ("Long fuel trim 1" to "%"),
    0x0E to ("Ignition advance" to "°"),0x46 to ("Ambient temperature" to "°C"),0x5C to ("Oil temperature" to "°C"),
    0x5E to ("Fuel rate" to "L/h"),0x0A to ("Fuel pressure" to "kPa"),0x1F to ("Engine runtime" to "s"),
    0x21 to ("Distance with MIL on" to "km"),0x23 to ("Fuel rail pressure" to "kPa"),0x31 to ("Distance since codes cleared" to "km"),
    0x3C to ("Catalyst temperature" to "°C"),0x45 to ("Relative throttle" to "%"),0x49 to ("Accelerator pedal D" to "%"),
    0x4A to ("Accelerator pedal E" to "%"),0x52 to ("Ethanol" to "%"),0x5B to ("Hybrid battery remaining life" to "%"),
    0x08 to ("Short fuel trim 2" to "%"),0x09 to ("Long fuel trim 2" to "%"),0x2C to ("Commanded EGR" to "%"),
    0x2D to ("EGR error" to "%"),0x2E to ("Commanded purge" to "%"),0x30 to ("Warm-ups since codes cleared" to "count"),
    0x43 to ("Absolute load" to "%"),0x44 to ("Commanded equivalence ratio" to "ratio"),0x4C to ("Commanded throttle" to "%"),
    0x4D to ("Time with MIL on" to "min"),0x4E to ("Time since codes cleared" to "min"),0x59 to ("Absolute rail pressure" to "kPa"),
    0x5A to ("Relative accelerator" to "%"),0x61 to ("Driver demand torque" to "%"),0x62 to ("Actual engine torque" to "%"),0x63 to ("Reference torque" to "Nm")
)
private fun fmt(v:Double?)=v?.let{String.format(Locale.getDefault(),"%.2f",it)}?:"—"
private fun price(value:String):Long?=runCatching{BigDecimal(value.trim()).movePointRight(2).longValueExact().takeIf{it in 1..100000}}.getOrNull()

@Composable fun CarSyncPanel(store:SecureStore,snapshot:Snapshot){
    val context=LocalContext.current
    val state by CarSync.state.collectAsState()
    var revision by remember{mutableIntStateOf(0)}
    var selected by remember{mutableStateOf("")}
    var code by remember{mutableStateOf("")}
    var shareFuel by remember{mutableStateOf(false)}
    var confirmShare by remember{mutableStateOf(false)}
    var litrePrice by remember{mutableStateOf("")}
    var tripLabel by remember{mutableStateOf("")}
    var tagExpanded by remember{mutableStateOf(false)}
    val tags=remember(snapshot){(snapshot.entries.map{it.canonical.trip}+snapshot.budgets.map{it.trip}).filter{it.isNotBlank()}.distinct().sorted()}
    var message by remember{mutableStateOf("")}
    var diagnosticCopied by remember{mutableStateOf(false)}
    val peers=remember(revision){CarPeers.list(context)}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->revision++;message=if(granted)"" else "Nearby devices permission denied."}
    val trips by produceState<List<RecordedCarTrip>>(emptyList(),state.savedRevision){
        value=withContext(Dispatchers.IO){runCatching{store.load().carTrips}.getOrDefault(emptyList())}
    }
    val now by produceState(SystemClock.elapsedRealtime(),state.running){
        while(state.running){value=SystemClock.elapsedRealtime();delay(1000)}
    }
    Text("Live car link · experimental",style=MaterialTheme.typography.headlineSmall)
    Text("Test while parked first. Connection and sensor support depend on the matching LumaOS build, head unit and OBD reader.",color=MaterialTheme.colorScheme.onSurfaceVariant)
    FinStatus(if(state.connected)"Connected" else if(state.running)"Connecting / reconnecting" else "Disconnected",state.detail,if(state.connected)lime else if(state.running)cyan else muted,state.running&&!state.connected,Glyph.VEHICLE)
    val session=state.sessionEvidence
    val health=CarLinkHealth.inspect(state.connected,state.obd,state.receivedAt,now,state.roundTripMs)
    if(state.running||state.validReplies>0||state.connectionFailures>0||state.authenticatedConnections>0){
        Text("Link diagnostics",style=MaterialTheme.typography.titleMedium)
        Text("${state.authenticatedConnections} authenticated connections · ${state.validReplies} valid replies · ${state.connectionFailures} failed attempts",style=MaterialTheme.typography.bodySmall)
        if(state.connected&&state.validReplies>0)Text("Last reply: ${state.roundTripMs} ms"+(if(health.freshReply)" · fresh" else " · delayed or stale"),style=MaterialTheme.typography.bodySmall)
        Text(if(health.scannerConnected)"Scanner: ${health.freshCount}/${health.supportedCount} fresh supported readings" else "No fresh connected scanner reading",style=MaterialTheme.typography.bodySmall)
        Text("Measured speed: "+(if(health.speedFresh)"available" else "unavailable"),style=MaterialTheme.typography.bodySmall)
        Text("Measured fuel rate: "+(if(health.fuelRateFresh)"available" else "unavailable"),style=MaterialTheme.typography.bodySmall)
    }
    // Field validation separates protocol presence from physical sensor coverage.
    if(state.authenticatedConnections>0 || state.connectionFailures>0 || state.running){
        Text("Parked validation",style=MaterialTheme.typography.titleMedium)
        Text("Session: "+(if(state.fuelSharingRequested)"fuel sharing explicitly enabled" else "read-only · no expense data requested"),color=muted)
        Text("Pairing: "+(if(state.authenticatedConnections>0)"observed" else "not yet observed"),color=muted)
        Text(when{
            session.freshReplies<10->"Wait for at least 10 fresh replies before assessing the link."
            session.scannerReplies==0L->"Transport observed, but no connected scanner reported."
            session.freshPids.isEmpty()->"Scanner reported, but no usable sensor samples."
            else->"Fresh sensor observations available; compare with the physical scanner."
        },style=MaterialTheme.typography.bodySmall,color=muted)
        Text("Fresh link replies: ${session.freshReplies} · connected scanner observations: ${session.scannerReplies}",color=muted)
        Text("Fresh speed / fuel-rate observations: ${session.speedReplies} / ${session.fuelRateReplies}",color=muted)
        Text("Direct / relayed scanner observations: ${session.directScannerReplies} / ${session.relayScannerReplies}",color=muted)
        Text("Reconnect: "+(if(state.authenticatedConnections>1)"observed" else "not yet tested"),color=muted)
        if(state.fuelSharingRequested)Text("Fuel requests: ${state.fuelDelivery.attempts} · saved ${state.fuelDelivery.accepted} · rejected ${state.fuelDelivery.rejected} · without reply ${state.fuelDelivery.unanswered}",color=muted,style=MaterialTheme.typography.bodySmall)
        Text("Fuel rate: "+(if(session.fuelRateReplies>0)"observed this session" else "not observed; mileage must remain unknown without it"),color=muted)
        if(session.maxSupportedPids>0)Text("Peak fresh / supported PIDs: ${session.maxFreshPids} / ${session.maxSupportedPids}",color=muted)
        Text("Delayed replies: ${session.delayedReplies} · longest round trip: ${session.maxRoundTripMs} ms",color=muted)
        Text("Unique PIDs observed fresh: ${session.freshPids.size} / ${session.supportedPids.size} reported supported",color=muted)
        if(session.supportedPids.isNotEmpty())Text("Supported but not yet fresh: "+(session.supportedPids-session.freshPids).sorted().joinToString(", "){"%02X".format(it)}.ifBlank{"None"},color=muted,style=MaterialTheme.typography.bodySmall)
        Text("Scanner loss / return observed: ${session.scannerLosses} / ${session.scannerReturns} · longest fresh-reply gap ${session.maxFreshGapMs} ms",color=muted,style=MaterialTheme.typography.bodySmall)
        TextButton(onClick={
            diagnosticCopied=copyDiagnostic(context,"LumaFIN CarLink report",buildString{
                appendLine("LumaFIN · CarLink protocol ${CarLinkProtocol.VERSION}")
                appendLine("Device ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
                appendLine("Read-only requested: ${!state.fuelSharingRequested}")
                appendLine("Fresh-reply observation span: ${((session.lastFreshAt?:0)-(session.firstFreshAt?:0)).coerceAtLeast(0)} ms")
                appendLine("Supported PID IDs: "+session.supportedPids.sorted().joinToString(","){"%02X".format(it)})
                appendLine("Fresh PID IDs: "+session.freshPids.sorted().joinToString(","){"%02X".format(it)})
                appendLine("Scanner loss/return observations: ${session.scannerLosses}/${session.scannerReturns}; longest fresh-reply gap ${session.maxFreshGapMs} ms")
                appendLine("Authenticated connections: ${state.authenticatedConnections}; replies: ${state.validReplies}; failed attempts: ${state.connectionFailures}")
                appendLine("Connected: ${state.connected}; fresh reply: ${health.freshReply}; scanner: ${health.scannerConnected}")
                appendLine("Fresh PIDs: ${health.freshCount}/${health.supportedCount}; speed: ${health.speedFresh}; fuel rate: ${health.fuelRateFresh}")
                appendLine("Last round trip: ${state.roundTripMs} ms; worst observed: ${session.maxRoundTripMs} ms; delayed replies: ${session.delayedReplies}")
                appendLine("Session observations: fresh link ${session.freshReplies}; connected scanner ${session.scannerReplies}; measured speed ${session.speedReplies}; measured fuel rate ${session.fuelRateReplies}")
                appendLine("Direct scanner ${session.directScannerReplies}; relayed scanner ${session.relayScannerReplies}; peak fresh/supported PIDs ${session.maxFreshPids}/${session.maxSupportedPids}")
                appendLine("Fuel-sync requests: ${state.fuelDelivery.attempts}; accepted: ${state.fuelDelivery.accepted}; rejected: ${state.fuelDelivery.rejected}; without reply (including in-flight): ${state.fuelDelivery.unanswered}; local read failures: ${state.fuelDelivery.readFailures}")
                appendLine("Fuel-sync acknowledgements during session: ${session.fuelAcknowledgements}")
                appendLine("Observed reconnect: ${state.authenticatedConnections>1}; trip saved this session: ${state.savedRevision>0}")
                appendLine("No peer names, pairing codes, account details, fuel amounts, sensor values or coordinates included.")
            })
        }){Text(if(diagnosticCopied)"Validation report copied" else "Copy parked validation report")}
    }
    if(state.running&&!state.connected)Text("The session can retry the same paired head unit; missing OBD samples are not counted.",style=MaterialTheme.typography.bodySmall)
    if(!state.running){
        Text("Park first. In LumaOS, open Vehicle → LumaFIN car sync, select this phone and start sync. Choose the paired head unit below and enter its code.")
        Text("Read-only OBD is available without sharing spending. Opt in below to sync the latest 200 confirmed INR fuel purchases, net of linked refunds. No SMS, account, merchant or other spending data is transmitted.")
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Checkbox(checked=shareFuel,onCheckedChange={shareFuel=it})
            Text("Share confirmed INR fuel purchases during this session",modifier=Modifier.weight(1f))
        }
        if(!CarPeers.permitted(context)&&Build.VERSION.SDK_INT>=31)Button(onClick={permission.launch(Manifest.permission.BLUETOOTH_CONNECT)}){Text("Allow Nearby devices")}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={runCatching{context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))}}){Text("Pair head unit")}
            OutlinedButton(onClick={revision++}){Text("Refresh")}
        }
        peers.forEach{p->FilterChip(selected=selected==p.address,onClick={selected=p.address},label={Text(p.name)})}
        OutlinedTextField(code,{code=it.filter{c->c in '0'..'9'}.take(6)},label={Text("LumaOS pairing code")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth())
        Button(enabled=CarPeers.permitted(context)&&peers.any{it.address==selected}&&code.length==6,onClick={
            if(shareFuel)confirmShare=true
            else message=if(CarSync.connect(context,selected,code,false)){code="";""} else "Connection could not start"
        },modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Text(if(shareFuel)"Review fuel sharing & connect" else "Connect read-only OBD")}
        if(confirmShare)AlertDialog(onDismissRequest={confirmShare=false},title={Text("Share confirmed fuel payments?")},
            text={Text("The selected LumaOS device will receive the latest eligible INR fuel purchases and updated net amounts while this connection is active. Disconnect to stop sharing.")},
            confirmButton={Button(onClick={confirmShare=false;message=if(CarSync.connect(context,selected,code,true)){code="";""}else"Connection could not start"}){Text("Confirm & connect")}},
            dismissButton={TextButton(onClick={confirmShare=false}){Text("Cancel")}})
    }else{
        state.fuelStatus?.let{Text(it,color=muted,style=MaterialTheme.typography.bodySmall)}
        state.fuelSent?.let{Text("Confirmed on head unit: $it of ${state.fuelTotal?:it} eligible fuel payments")}
        Button(onClick={CarSync.disconnect(context)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Disconnect & finish trip")}
    }
    if(message.isNotBlank())Text(message,color=MaterialTheme.colorScheme.error)
    HorizontalDivider()
    val obd=state.obd?.takeIf{health.freshReply}
    val age=((now-state.receivedAt).coerceAtLeast(0)+state.roundTripMs)
    Text("Live OBD readings",style=MaterialTheme.typography.titleLarge)
    if(obd?.connected!=true)Text("No fresh OBD data. Connect the scanner in LumaOS.")
    else {
        Text(if(obd.relayed)"Scanner via LumaOS phone relay" else "Scanner connected directly to LumaOS")
        obd.supported.sorted().forEach{pid->
            val label=labels[pid];val v=obd.value(pid,age,if(pid in setOf(0x0C,0x0D,0x5E))5000 else 30000)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Text(label?.first?:"PID %02X".format(pid),modifier=Modifier.weight(1f))
                Text(if(v==null)"—" else "${fmt(v.toDouble())} ${label?.second.orEmpty()}")
            }
        }
    }
    HorizontalDivider()
    Text("Trip recording",style=MaterialTheme.typography.titleLarge)
    Text("Distance uses measured OBD speed; fuel uses measured fuel rate. Missing data and connection gaps remain unknown. Estimates do not post expenses.")
    if(!state.recording){
        OutlinedTextField(tripLabel,{tripLabel=it.take(120)},label={Text("Expense trip tag (optional)")},singleLine=true,modifier=Modifier.fillMaxWidth())
        if(tags.isNotEmpty())Box{
            TextButton(onClick={tagExpanded=true}){Text("Choose ledger trip tag")}
            DropdownMenu(expanded=tagExpanded,onDismissRequest={tagExpanded=false}){
                tags.forEach{tag->DropdownMenuItem(text={Text(tag)},onClick={tripLabel=tag;tagExpanded=false})}
            }
        }
        OutlinedTextField(litrePrice,{litrePrice=it.take(12)},label={Text("Fuel price ₹/L (optional)")},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),modifier=Modifier.fillMaxWidth())
        Button(enabled=state.connected&&(litrePrice.isBlank()||price(litrePrice)!=null),onClick={
            message=if(CarSync.startTrip(price(litrePrice),tripLabel))"" else "Start request unavailable"
        },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Start recording trip")}
    }else Button(onClick={CarSync.finishTrip()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Finish & save trip")}
    state.trip?.let{TripMetrics(it,state.priceMinor)}
    Text("Recorded trips",style=MaterialTheme.typography.titleLarge)
    if(trips.isEmpty())Text("No saved trips")
    Text("Actual tagged spending",style=MaterialTheme.typography.titleLarge)
    Text("Matches confirmed ledger expenses with live-recorded trips of the same tag. Do not also import the same journey as a completed trip.")
    trips.filter{it.label.isNotBlank()}.groupBy{it.label}.entries.take(20).forEach{(tag,journeys)->
        val km=journeys.sumOf{it.totals.distanceKm};val duration=journeys.sumOf{it.totals.durationMs};val covered=journeys.sumOf{it.totals.speedCoverageMs}
        Text("$tag · ${fmt(km)} observed km",style=MaterialTheme.typography.titleMedium)
        snapshot.entries.filter{it.canonical.trip==tag}.map{it.canonical.currency}.distinct().forEach{currency->
            val minor=Ledger.totals(snapshot,currency,tag).net
            val divisor=java.math.BigDecimal.TEN.pow(java.util.Currency.getInstance(currency).defaultFractionDigits)
            val cost=java.math.BigDecimal.valueOf(minor).divide(divisor).toDouble()
            Text("$currency ${fmt(cost)} confirmed net spending"+if(km>0&&duration>0&&covered.toDouble()/duration>=0.95)" · ${fmt(cost/km)} $currency/observed km (${covered*100/duration}% coverage)" else " · cost/km needs at least 95% speed coverage")
        }
    }
    trips.sortedByDescending{it.startedMs}.take(30).forEach{trip->
        Text(trip.label.ifBlank{DateFormat.getDateTimeInstance().format(Date(trip.startedMs))},style=MaterialTheme.typography.titleMedium)
        if(trip.label.isNotBlank())Text(DateFormat.getDateTimeInstance().format(Date(trip.startedMs)))
        TripMetrics(trip.totals,trip.priceMinor);HorizontalDivider()
    }
}
@Composable private fun TripMetrics(t:TripTotals,priceMinor:Long?){
    val coverage=if(t.durationMs>0)(t.commonCoverageMs*100/t.durationMs).coerceIn(0,100)else 0
    Text("${if(t.speedCoverageMs>0)fmt(t.distanceKm) else "—"} km observed · ${if(t.fuelCoverageMs>0)fmt(t.fuelLitres) else "—"} L observed")
    Text("${fmt(t.economy())} km/L · ${coverage}% paired-data coverage")
    Text("Estimated observed fuel cost: "+(t.costMinor(priceMinor)?.let{ "₹"+fmt(it/100.0) }?:"—"))
    val speedCoverage=if(t.durationMs>0)t.speedCoverageMs*100/t.durationMs else 0
    val fuelCoverage=if(t.durationMs>0)t.fuelCoverageMs*100/t.durationMs else 0
    Text("Speed coverage: ${speedCoverage}% · fuel-rate coverage: ${fuelCoverage}%")
}
