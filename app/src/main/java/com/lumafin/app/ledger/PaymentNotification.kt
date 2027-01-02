package com.lumafin.app.ledger

/** Payment notifications are untrusted. Never parse before the package allowlist check.
 * Reuse bank-alert secret/notice filtering without pretending the originating app is a bank sender. */
data class NotificationAssessment(val event:Evidence?=null,val unresolved:UnreadPayment?=null)
object PaymentNotification {
    fun approvedPackages(input: String): Set<String> = input.split(',', '\n')
        .map { it.trim() }.filter { it.length <= 180 && it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")) }.take(30).toSet()
    fun candidate(pkg: String, title: String, body: String, nativeId: String, posted: Long, approved: Set<String>): Evidence? =
        assess(pkg,title,body,nativeId,posted,approved).event

    fun assess(pkg: String, title: String, body: String, nativeId: String, posted: Long, approved: Set<String>): NotificationAssessment {
        if (pkg !in approved || nativeId.isBlank() || posted < 0) return NotificationAssessment()
        val text = listOf(title, body).filter { it.isNotBlank() }.distinct().joinToString("\n")
        if (text.length !in 1..8192) return NotificationAssessment()
        val assessed = BankSms.assess("PAYMENT", text, "notice", posted, setOf("PAYMENT"))
        val fingerprint = ReceiptParser.fingerprint("$pkg\u0000$nativeId\u0000$posted\u0000$text".toByteArray(Charsets.UTF_8))
        val candidate=assessed.evidence
        if(candidate==null){
            // Keep a minimal encrypted review marker, never raw text or a guessed
            // amount. The source identity is intentionally limited to known apps.
            if(assessed.reason !in setOf(AlertReason.AMOUNT_UNCLEAR,AlertReason.REFERENCE_CONFLICT,AlertReason.IDENTITY_CONFLICT,AlertReason.TIME_CONFLICT))return NotificationAssessment()
            val issuer=PaymentDetails.knownPaymentApps[pkg]?.uppercase(java.util.Locale.ROOT)
                ?.replace(Regex("[^A-Z0-9]+"),"-")?.takeIf{it.matches(Regex("[A-Z0-9-]{2,40}"))}
                ?:"PAYMENT-APP"
            return NotificationAssessment(unresolved=UnreadPayment(fingerprint,issuer,posted))
        }
        // Keep the filtered and normalized SMS interpretation without retaining
        // notification content or native IDs.
        return NotificationAssessment(event=candidate.copy(source=Source.NOTIFICATION,sourceId=fingerprint,
            payment=candidate.payment.copy(app=PaymentDetails.knownPaymentApps[pkg]?:candidate.payment.app,
                timeOrigin=if(candidate.payment.timeOrigin==TimeOrigin.PAYMENT)TimeOrigin.PAYMENT else TimeOrigin.NOTIFICATION),
            party=if(MerchantLearning.generic(candidate.party))"Alert from $pkg" else candidate.party))
    }
}
