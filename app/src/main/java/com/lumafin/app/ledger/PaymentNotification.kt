package com.lumafin.app.ledger

/** Payment notifications are untrusted. Never parse before the package allowlist check.
 * Reuse bank-alert secret/notice filtering without pretending the originating app is a bank sender. */
object PaymentNotification {
    fun approvedPackages(input: String): Set<String> = input.split(',', '\n')
        .map { it.trim() }.filter { it.length <= 180 && it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")) }.take(30).toSet()
    fun candidate(pkg: String, title: String, body: String, nativeId: String, posted: Long, approved: Set<String>): Evidence? {
        if (pkg !in approved || nativeId.isBlank() || posted < 0) return null
        val text = listOf(title, body).filter { it.isNotBlank() }.distinct().joinToString("\n")
        if (text.length !in 1..8192) return null
        val candidate = BankSms.candidate("PAYMENT", text, "notice", posted, setOf("PAYMENT")) ?: return null
        val fingerprint = ReceiptParser.fingerprint("$pkg\u0000$nativeId\u0000$posted\u0000$text".toByteArray(Charsets.UTF_8))
        // Keep the filtered, normalized SMS interpretation rather than parsing the
        // unfiltered notification again and losing localized/directional evidence.
        // Store only normalized payment fields and the source package, not notification text or keys.
        return candidate.copy(source = Source.NOTIFICATION, sourceId = fingerprint, payment=candidate.payment.copy(app=PaymentDetails.knownPaymentApps[pkg]?:candidate.payment.app,timeOrigin=if(candidate.payment.timeOrigin==TimeOrigin.PAYMENT)TimeOrigin.PAYMENT else TimeOrigin.NOTIFICATION), party = if (MerchantLearning.generic(candidate.party)) "Alert from $pkg" else candidate.party)
    }
}
