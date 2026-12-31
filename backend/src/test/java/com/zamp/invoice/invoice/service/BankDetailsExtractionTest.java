package com.zamp.invoice.invoice.service;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class BankDetailsExtractionTest {

    @Test
    void extractsIfscAndAccountLast4FromOcrText() {
        String text = "TAXINVOICE\nVendor:EtaFacilityServices\nBankDetails:\nAccountName:EtaFacilityServices\nAccountNo:123456789007\nIFSC:ICIC0007007\n";
        Map<String, String> out = InvoiceProcessingService.parseBankDetailsFromText(text);
        assertEquals("ICIC0007007", out.get("ifsc"));
        assertEquals("123456789007", out.get("accountNumber"));
        assertEquals("9007", out.get("accountLast4"));
    }

    @Test
    void handlesSpacesAndMissingAccount() {
        String text = "Bank Details: IFSC: HDFC0001001 Account No: 12 3456 789001";
        Map<String, String> out = InvoiceProcessingService.parseBankDetailsFromText(text);
        assertEquals("HDFC0001001", out.get("ifsc"));
        assertEquals("123456789001", out.get("accountNumber"));
        assertEquals("9001", out.get("accountLast4"));
    }

    @Test
    void returnsEmptyForNoBankDetails() {
        Map<String, String> out = InvoiceProcessingService.parseBankDetailsFromText("Invoice total 1000 INR");
        assertTrue(out.isEmpty());
    }
}
