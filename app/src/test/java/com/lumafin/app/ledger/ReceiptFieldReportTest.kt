package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ReceiptFieldReportTest {
    @Test fun diagnosticDoesNotExportPrivateFields(){
        val text="Paytm\nPaid Successfully\n₹987.65\nMerchant: Example Private Cafe\nUPI Ref No: 123456789012\nPayment time: 29 Dec 2026 12:00 PM"
        val capture=ReceiptCapture("a".repeat(64),Source.RECEIPT,text,"image/png",1798675200000L)
        val report=ReceiptFieldReport.summarize(capture,false,true)
        assertTrue(report.contains("Amount: present"))
        assertTrue(report.contains("Explicit reference: present"))
        assertTrue(report.contains("Ledger: in review"))
        for(privateField in listOf("987.65","Example Private Cafe","123456789012","29 Dec","Paytm",capture.fingerprint,capture.capturedAt.toString()))assertFalse(report.contains(privateField))
    }
    @Test fun conflictNeverReportsCandidateStatus(){
        val raw=ReceiptRecognition.conflictText(listOf("Payment successful\n₹20","Payment successful\n₹30"))
        val capture=ReceiptCapture("b".repeat(64),Source.RECEIPT,raw,"image/png",1798675200000L)
        val report=ReceiptFieldReport.summarize(capture,false,false)
        assertTrue(report.contains("Conflict: yes"))
        assertTrue(report.contains("Candidate status: unresolved"))
        assertTrue(report.contains("Amount: missing or unresolved"))
    }
}
