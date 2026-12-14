package org.openmrs.module.billing.pay1;

import org.junit.Test;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;

/** Pay1 step 3: status words, Pay1's answer shapes, amounts and the "send from" time. */
public class Pay1SendStepTest {
	
	@Test
	public void pay1StatusWordsAndNumbers() {
		assertEquals(Pay1InvoiceStatus.PENDING, Pay1InvoiceStatus.fromPay1("PENDING"));
		assertEquals(Pay1InvoiceStatus.PENDING, Pay1InvoiceStatus.fromPay1(0));
		assertEquals(Pay1InvoiceStatus.COMPLETED, Pay1InvoiceStatus.fromPay1("completed"));
		assertEquals(Pay1InvoiceStatus.COMPLETED, Pay1InvoiceStatus.fromPay1(1));
		assertEquals(Pay1InvoiceStatus.REVERSED, Pay1InvoiceStatus.fromPay1("2"));
		assertEquals(Pay1InvoiceStatus.PENDING, Pay1InvoiceStatus.fromPay1(null));
	}
	
	@Test
	public void pay1AnswerFlatOrWrapped() {
		Map<String, Object> flat = new HashMap<>();
		flat.put("reference", "ABC");
		assertEquals("ABC", Pay1Sender.payload(flat).get("reference"));
		Map<String, Object> wrapped = new HashMap<>();
		wrapped.put("data", Collections.singletonMap("reference", "XYZ"));
		assertEquals("XYZ", Pay1Sender.payload(wrapped).get("reference"));
	}
	
	@Test
	public void amounts() {
		assertEquals(new BigDecimal("650"), Pay1Sender.toAmount(650));
		assertEquals(new BigDecimal("12.5"), Pay1Sender.toAmount("12.5"));
		assertNull(Pay1Sender.toAmount("x"));
	}
	
	@Test
	public void sendFromTime() {
		assertNotNull(Pay1Sending.parse("2026-12-05 14:30"));
		assertNull(Pay1Sending.parse("5 Dec"));
		assertNull(Pay1Sending.parse(" "));
	}
}
