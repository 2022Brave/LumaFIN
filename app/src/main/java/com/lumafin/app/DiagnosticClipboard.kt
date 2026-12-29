package com.lumafin.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** User-initiated only. Diagnostics omit account/receipt/peer identifiers and coordinates. */
internal fun copyDiagnostic(context:Context,title:String,report:String):Boolean=runCatching{
    val clipboard=requireNotNull(context.getSystemService(ClipboardManager::class.java))
    clipboard.setPrimaryClip(ClipData.newPlainText(title,report))
    true
}.getOrDefault(false)
