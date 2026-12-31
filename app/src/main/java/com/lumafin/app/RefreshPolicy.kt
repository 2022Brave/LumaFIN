package com.lumafin.app

/** Rate is a preference, never a fixed mode or resolution. Pure policy is
 * tested independently of the Android display and thermal services. */
internal object RefreshPolicy{
    const val CHECK_INTERVAL_MS=300L
    const val IDLE_MS=1800L
    const val MODE_CACHE_MS=2000L
    fun rate(enabled:Boolean,powerSaving:Boolean,thermalRestricted:Boolean,maxRate:Float):Float =
        if(enabled&&!powerSaving&&!thermalRestricted&&maxRate.isFinite()&&maxRate>=60f)maxRate else 0f
    fun cacheFresh(now:Long,sampledAt:Long)=now-sampledAt in 0L until MODE_CACHE_MS
    fun shouldHold(active:Boolean,enabled:Boolean,scheduled:Boolean,now:Long,lastInteraction:Long)=
        active&&enabled&&scheduled&&remaining(now,lastInteraction)>0
    fun shouldCheck(now:Long,lastCheck:Long?)=lastCheck==null||now-lastCheck>=CHECK_INTERVAL_MS
    fun remaining(now:Long,lastInteraction:Long)=(IDLE_MS-(now-lastInteraction)).coerceAtLeast(0L)
}
