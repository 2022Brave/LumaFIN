package com.lumafin.app.receipt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import com.lumafin.app.ledger.CaptureLocation

/** Foreground, opt-in capture only. Never mislabel an old fix as a payment location. */
object ReceiptLocation {
    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    fun enabled(context:Context) = context.getSharedPreferences("receipt_options",Context.MODE_PRIVATE).getBoolean("location",false)
    fun configure(context:Context,enabled:Boolean) { context.getSharedPreferences("receipt_options",Context.MODE_PRIVATE).edit().putBoolean("location",enabled).apply() }
    fun recent(context:Context, now:Long):CaptureLocation? {
        if(!enabled(context)||!allowed(context)) return null
        val manager=context.getSystemService(LocationManager::class.java) ?: return null
        val fixes=runCatching { manager.getProviders(true).mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() } }.getOrDefault(emptyList())
        return fixes.filter { now-it.time in 0..120000 && it.hasAccuracy() }.minByOrNull { it.accuracy }
            ?.let { CaptureLocation(it.latitude,it.longitude,it.accuracy,it.time) }
    }
}
