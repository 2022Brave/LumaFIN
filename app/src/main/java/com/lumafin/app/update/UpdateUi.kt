package com.lumafin.app.update

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/** Placed in Overview's header; does not add another bottom navigation tab. */
@Composable
fun UpdateEntry(activity: Activity) {
    if(activity.packageName=="com.lumastats.app.preview"){
        Text("OTA updates unavailable in this separate preview",style=MaterialTheme.typography.bodySmall)
        return
    }
    val controller = remember(activity.applicationContext) { UpdateController(activity.applicationContext) }
    val state by controller.state.collectAsState()
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var installError by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // One automatic check per screen creation. No network request includes financial information.
    LaunchedEffect(controller) { controller.check() }
    LaunchedEffect(open) {
        if (open) while (true) { controller.refresh(); delay(1500) }
    }
    TextButton(onClick = { open = true; installError = "" }) {
        Text(when (state.phase) {
            UpdatePhase.AVAILABLE -> "New update"
            UpdatePhase.READY -> "Update ready"
            UpdatePhase.DOWNLOADING -> "Downloading"
            else -> "Updates"
        }, color = MaterialTheme.colorScheme.primary)
    }
    if (open) {
        val release = state.release
        val busyPhase = state.phase == UpdatePhase.CHECKING || state.phase == UpdatePhase.VERIFYING
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("App updates") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Installed v${controller.installedVersion}", style = MaterialTheme.typography.labelLarge)
                    Text(state.message.ifBlank { "Check GitHub for the latest signed version." })
                    if (release != null) {
                        Text("Version ${release.versionName} · ${String.format(Locale.ROOT, "%.1f", release.sizeBytes / 1048576.0)} MB",
                            style = MaterialTheme.typography.titleMedium)
                        if (release.notes.isNotBlank()) Text(release.notes, style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.phase == UpdatePhase.DOWNLOADING && release != null) {
                        LinearProgressIndicator(progress = { (state.downloaded.toDouble() / release.sizeBytes).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth())
                        Text("${(state.downloaded.toDouble() / release.sizeBytes * 100).toInt().coerceIn(0, 100)}% · Continues in background",
                            style = MaterialTheme.typography.bodySmall)
                    } else if (busyPhase || busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (state.phase == UpdatePhase.READY) Text("Android will ask you to approve installation. Your existing app data stays in place.",
                        style = MaterialTheme.typography.bodySmall)
                    if (installError.isNotBlank()) Text(installError, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                when (state.phase) {
                    UpdatePhase.AVAILABLE -> Button(enabled = !busy, onClick = { scope.launch { busy = true; try { controller.download() } finally { busy = false } } }) { Text("Download") }
                    UpdatePhase.READY -> Button(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true; installError = ""
                            try {
                                val intent = controller.prepareInstall()
                                if (intent != null) activity.startActivity(intent)
                            } catch (_: Exception) {
                                installError = "Android could not open the installer. Check installation permission and try again."
                            } finally { busy = false }
                        }
                    }) { Text("Install update") }
                    UpdatePhase.DOWNLOADING, UpdatePhase.CHECKING, UpdatePhase.VERIFYING -> TextButton(onClick = { open = false }) { Text("Close") }
                    else -> Button(enabled = !busyPhase && !busy, onClick = {
                        scope.launch { busy = true; try { controller.check() } finally { busy = false } }
                    }) { Text("Check now") }
                }
            },
            dismissButton = {
                if (state.phase == UpdatePhase.DOWNLOADING || state.phase == UpdatePhase.READY) {
                    TextButton(enabled = !busy, onClick = { scope.launch { controller.cancel() } }) { Text("Remove download") }
                } else if (state.phase !in setOf(UpdatePhase.CHECKING, UpdatePhase.VERIFYING)) {
                    TextButton(onClick = { open = false }) { Text("Close") }
                }
            }
        )
    }
}
