package com.lumafin.app

/** Rate is a preference, never a fixed mode or resolution. Pure policy is
 * tested independently of the Android display and thermal services. */
internal object RefreshPolicy{
    const val CHECK_INTERVAL_MS=300L
    const val IDLE_MS=1800L
    fun rate(enabled:Boolean,powerSaving:Boolean,thermalRestricted:Boolean,maxRate:Float):Float =
        if(enabled&&!powerSaving&&!thermalRestricted&&maxRate.isFinite()&&maxRate>=60f)maxRate else 0f
    fun shouldCheck(now:Long,lastCheck:Long?)=lastCheck==null||now-lastCheck>=CHECK_INTERVAL_MS
    fun remaining(now:Long,lastInteraction:Long)=(IDLE_MS-(now-lastInteraction)).coerceAtLeast(0L)
}
