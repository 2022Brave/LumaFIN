package com.lumafin.app.receipt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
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
    /** Ask for a single bounded foreground fix only after the user has enabled
     * capture location. Older phones retain the cached-fix behavior. */
    suspend fun capture(context:Context, sharedAt:Long):CaptureLocation? {
        recent(context,sharedAt)?.let{return it}
        if (Build.VERSION.SDK_INT<30 || !enabled(context) || !allowed(context) || System.currentTimeMillis()-sharedAt !in 0..5000L) return null
        val manager=context.getSystemService(LocationManager::class.java) ?: return null
        val provider=runCatching {
            listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER).firstOrNull{manager.isProviderEnabled(it)}
        }.getOrNull() ?: return null
        val fix=withTimeoutOrNull(2500L) {
            suspendCancellableCoroutine<Location?> { continuation ->
                val signal=CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    manager.getCurrentLocation(provider,signal,context.mainExecutor){ location ->
                        if(continuation.isActive) continuation.resume(location)
                    }
                } catch(_:Exception) { if(continuation.isActive) continuation.resume(null) }
            }
        } ?: return null
        if(!allowed(context)||!enabled(context)||!fix.hasAccuracy()||fix.time-sharedAt !in -120000L..10000L)return null
        return CaptureLocation(fix.latitude,fix.longitude,fix.accuracy,fix.time)
    }
}
