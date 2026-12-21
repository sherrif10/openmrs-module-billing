package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.time.DateUtils;
import org.junit.Test;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pay1's answers of 18 Dec 2026: the notice names the bill as "Bill ID" (any spelling) with the MRN
 * and the BillerID; cancelling expired bills is the EMR's job ("Bill Expired"); a payment is
 * identified by invoiceID + BillerID.
 */
public class Pay1NoticeAnswersTest {
	
	private static Map<String, Object> map(Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i < kv.length; i += 2) {
			m.put((String) kv[i], kv[i + 1]);
		}
		return m;
	}
	
	@Test
	public void theNoticeNamesTheBillWhateverPay1CallsTheField() {
		assertEquals(Arrays.asList("MH-0495-2"), Pay1Callbacks.referencesIn(map("BillID", "MH-0495-2", "MRN", "1000WY3")));
		assertEquals(Arrays.asList("MH-1"), Pay1Callbacks.referencesIn(map("Bill ID", "MH-1")));
		assertEquals(Arrays.asList("MH-2", "TXN65FDBA0044"),
		    Pay1Callbacks.referencesIn(map("InvoiceID", "MH-2", "Reference", "TXN65FDBA0044", "amount", 2000)));
		assertEquals(Arrays.asList("MH-3"), Pay1Callbacks.referencesIn(map("event", "payment", "Data",
		    map("bill_id", "MH-3", "billerID", "655b5bb545910", "paymentReference", "PAY-1"))));
		// the payment's own reference, the MRN and the BillerID never name the bill
		assertTrue(
		    Pay1Callbacks.referencesIn(map("paymentReference", "PAY-1", "customerID", "X", "billerID", "Y")).isEmpty());
		assertTrue(Pay1Callbacks.referencesIn(null).isEmpty());
		assertTrue(Pay1Callbacks.referencesIn(map("BillID", Collections.singletonList("MH-4"))).isEmpty());
	}
	
	private static Pay1Invoice invoice(Pay1InvoiceStatus status, int daysAgo) {
		Pay1Invoice inv = new Pay1Invoice();
		inv.setStatus(status);
		inv.setDateSent(DateUtils.addDays(new Date(), -daysAgo));
		return inv;
	}
	
	@Test
	public void anExpiredBillIsAnsweredBillExpired() {
		Date now = new Date();
		assertEquals("Pending", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.PENDING, 1), false, 7, now));
		assertEquals("Bill Expired", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.PENDING, 8), false, 7, now));
		assertEquals("Bill Expired", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.PENDING, 1), true, 7, now));
		assertEquals("Bill Expired", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.EXPIRED, 1), false, 7, now));
		assertEquals("Completed", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.COMPLETED, 9), false, 7, now));
		assertEquals("Reversed", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.REVERSED, 1), false, 7, now));
		assertEquals("Not found", Pay1Status.payableAnswer(invoice(Pay1InvoiceStatus.FAILED, 1), false, 7, now));
		assertEquals("Not found", Pay1Status.payableAnswer(null, false, 7, now));
	}
	
	@Test
	public void aPaymentNamingAnotherFacilityOrPatientIsNotMarkedPaid() {
		// same facility and patient (case and punctuation aside), or not named: fine
		assertNull(
		    Pay1Checker.otherParty(map("billerID", "655b5bb545910", "customerID", "1000WY3"), "655B5BB545910", "1000wy3"));
		assertNull(Pay1Checker.otherParty(map("BillerID", "655b5bb545910", "MRN", "1000-WY3"), "655b5bb545910", "1000WY3"));
		assertNull(Pay1Checker.otherParty(map("status", "COMPLETED"), "655b5bb545910", "1000WY3"));
		assertNull(Pay1Checker.otherParty(map("billerID", "X"), null, null));
		// another facility / another patient
		String biller = Pay1Checker.otherParty(map("billerID", "OTHER"), "655b5bb545910", "1000WY3");
		assertNotNull(biller);
		assertTrue(biller, biller.contains("another facility"));
		String patient = Pay1Checker.otherParty(map("MRN", "9999ZZ9"), "655b5bb545910", "1000WY3");
		assertNotNull(patient);
		assertTrue(patient, patient.contains("another patient"));
	}
}
