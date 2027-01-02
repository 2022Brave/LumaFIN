package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class BankSmsTemplateTest {
    private val time=1_790_000_000_000L
    private val sender="VM-HDFCBK"
    private fun assess(body:String,from:String=sender)=BankSms.assess(from,body,"inbox:42:$time",time,setOf(from))
    @Test fun knownBankDebitAndCreditWithExplicitAmount(){
        val debit=assess("A/c XX1234 Dr. by INR 500.25. Avl bal INR 1000").evidence!!
        assertEquals(50025L,debit.minor)
        assertEquals("••••1234",debit.account)
        assertTrue(debit.payment.outgoing)
        assertEquals(Kind.UNKNOWN,debit.kind)
        assertEquals(Status.SETTLED,debit.status)
        val credit=assess("INR 500 Cr. to A/c XX1234").evidence!!
        assertFalse(credit.payment.outgoing)
        assertEquals(Status.SETTLED,credit.status)
        assertEquals(Kind.UNKNOWN,credit.kind)
        assertEquals(50000L,credit.minor)
        assertNull(assess("INR 500 Cr. from A/c XX1234").evidence)
        assertNull(assess("A/c XX1234 Dr. by INR 500","VM-EXBANK").evidence)
        assertNull(assess("Available balance INR 500 Cr.").evidence)
        assertNull(assess("Available balance INR 500 Cr. to A/c XX1234").evidence)
    }
    @Test fun separateLiteralSafetyFooterDoesNotHidePaymentOrActualSecret(){
        val body="INR 500 debited via UPI. Never share OTP with anyone."
        assertEquals(AlertReason.RECOGNIZED,assess(body).reason)
        assertEquals(AlertReason.SENSITIVE,assess(body,"VM-EXBANK").reason)
        assertEquals(AlertReason.SENSITIVE,assess("INR 500 debited. OTP 123456. Never share OTP with anyone.").reason)
        assertEquals(AlertReason.SENSITIVE,assess("INR 500 debited. Never share OTP 123456 with anyone.").reason)
        assertEquals(AlertReason.SENSITIVE,assess("Never share OTP with anyone.").reason)
        assertEquals(AlertReason.SENSITIVE,assess("INR 500 debited; never share OTP with anyone at https://example.test").reason)
    }
    @Test fun separateAbbreviatedPaymentsStillConflict(){
        assertEquals(AlertReason.AMOUNT_UNCLEAR,assess("A/c XX1234 Dr. by INR 500; A/c XX1234 Dr. by INR 500").reason)
        assertEquals(AlertReason.AMOUNT_UNCLEAR,assess("A/c XX1234 Dr. by INR 500 and INR 600").reason)
        assertEquals(Status.FAILED,assess("Transaction failed. A/c XX1234 Dr. by INR 500").evidence!!.status)
    }
}
