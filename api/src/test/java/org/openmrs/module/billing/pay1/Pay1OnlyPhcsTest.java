package org.openmrs.module.billing.pay1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 2026-12-17: "Pay1 only (no cash)" per PHC. */
public class Pay1OnlyPhcsTest {
	
	private static final String PAY1 = Pay1Visits.PAY1_PAYMENT_MODE_UUID;
	
	private static final String CASH = "cash-mode-uuid";
	
	private static final Date SINCE = new Date(1_800_000_000_000L);
	
	private static final Date BEFORE = new Date(SINCE.getTime() - 3_600_000L);
	
	private static final Date AFTER = new Date(SINCE.getTime() + 3_600_000L);
	
	@Test
	public void theSettingIsReadSafelyAndKeepsTheFirstSwitchOnTime() {
		Map<String, String> read = Pay1OnlyPhcs.read("{\"phc-a\":\"2027-01-15T08:00:00Z\",\"phc-b\":\"not a date\",\" \":\"2027-01-15T08:00:00Z\"}");
		assertEquals(1, read.size());
		assertEquals("2027-01-15T08:00:00Z", read.get("phc-a"));
		assertTrue(Pay1OnlyPhcs.read("{broken").isEmpty());
		assertTrue(Pay1OnlyPhcs.read(null).isEmpty());
		
		Map<String, String> next = Pay1OnlyPhcs.switched(read, Arrays.asList("phc-a", "phc-c", " "), SINCE);
		assertEquals("kept", "2027-01-15T08:00:00Z", next.get("phc-a"));
		assertEquals("new", SINCE.toInstant().toString(), next.get("phc-c"));
		assertEquals(2, next.size());
		assertTrue("unticked = dropped", Pay1OnlyPhcs.switched(read, Collections.<String> emptyList(), SINCE).isEmpty());
	}
	
	@Test
	public void aWardBelongsToItsPhc() {
		Map<String, String> phcs = new LinkedHashMap<>();
		phcs.put("phc-b", SINCE.toInstant().toString());
		Location alafara = location("phc-b", "Alafara PHC", null);
		assertEquals(SINCE, Pay1OnlyPhcs.sinceIn(phcs, location("ward", "Ward", alafara)));
		assertNull(Pay1OnlyPhcs.sinceIn(phcs, location("phc-j", "Jobele PHC", null)));
	}
	
	@Test
	public void cashAndOtherMethodsAreRefusedForBillsOfPay1Visits() {
		Location phc = location("phc-b", "Alafara PHC", null);
		String code = Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, true, Collections.singletonList(CASH), false);
		assertEquals(Pay1OnlyPhcs.CODE_PAYMENT_REFUSED, code);
		String msg = Pay1OnlyPhcs.text(code, phc);
		assertTrue(msg, msg.startsWith("Alafara PHC takes payment through Pay1 only (no cash)"));
		assertNotNull("a new bill paid at once", Pay1OnlyPhcs.refusal(phc, SINCE, null, true, Collections.singletonList(CASH), false));
		assertNotNull("a Pay1 visit started before the switch is still Pay1",
		    Pay1OnlyPhcs.refusal(phc, SINCE, BEFORE, true, Collections.singletonList(CASH), false));
	}
	
	@Test
	public void onlyPay1sOwnConfirmationMayRecordAPay1Payment() {
		Location phc = location("phc-b", "Alafara PHC", null);
		assertEquals(Pay1OnlyPhcs.CODE_HAND_MADE_PAY1,
		    Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, true, Collections.singletonList(PAY1), false));
		assertNull(Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, true, Collections.singletonList(PAY1), true));
		assertNotNull("cash next to it is still refused",
		    Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, true, Arrays.asList(PAY1, CASH), true));
	}
	
	@Test
	public void oldCashBillsFinishAndOtherPhcsAreUntouched() {
		Location phc = location("phc-b", "Alafara PHC", null);
		assertNull("a cash visit's bill made before the switch",
		    Pay1OnlyPhcs.refusal(phc, SINCE, BEFORE, false, Collections.singletonList(CASH), false));
		String code = Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, false, Collections.singletonList(CASH), false);
		assertEquals(Pay1OnlyPhcs.CODE_NOT_ON_PAY1, code);
		assertTrue(Pay1OnlyPhcs.text(code, phc).contains("had no Pay1 visit open"));
		assertNull("PHC not Pay1 only", Pay1OnlyPhcs.refusal(phc, null, AFTER, true, Collections.singletonList(CASH), false));
		assertNull("no new payment", Pay1OnlyPhcs.refusal(phc, SINCE, AFTER, true, Collections.<String> emptyList(), false));
	}
	
	@Test
	public void theRecordingFlagIsOnlySetInsidePay1sOwnRecording() {
		assertTrue(!Pay1OnlyPhcs.isRecordingPay1());
		final boolean[] inside = new boolean[1];
		Pay1OnlyPhcs.recordingPay1(() -> inside[0] = Pay1OnlyPhcs.isRecordingPay1());
		assertTrue(inside[0]);
		assertTrue(!Pay1OnlyPhcs.isRecordingPay1());
	}
	
	@Test
	public void onlyNewPaymentsCount() {
		Bill b = new Bill();
		Payment old = payment(CASH);
		old.setId(5);
		Payment voided = payment(CASH);
		voided.setVoided(true);
		Payment fresh = payment(PAY1);
		b.addPayment(old);
		b.addPayment(voided);
		b.addPayment(fresh);
		List<Payment> out = Pay1OnlyPhcs.newPayments(b);
		assertEquals(1, out.size());
		assertEquals(PAY1, out.get(0).getInstanceType().getUuid());
	}
	
	@Test
	public void theListsOfferOnlyPay1WhenItExists() {
		List<PaymentMode> modes = Arrays.asList(mode(CASH), mode(PAY1), mode("transfer"));
		List<PaymentMode> only = Pay1OnlyPhcs.onlyPay1(modes);
		assertEquals(1, only.size());
		assertEquals(PAY1, only.get(0).getUuid());
		List<PaymentMode> noPay1 = Arrays.asList(mode(CASH));
		assertEquals("never an empty list", noPay1, Pay1OnlyPhcs.onlyPay1(noPay1));
	}
	
	private static Payment payment(String modeUuid) {
		Payment p = new Payment();
		p.setInstanceType(mode(modeUuid));
		p.setAmount(java.math.BigDecimal.TEN);
		p.setAmountTendered(java.math.BigDecimal.TEN);
		return p;
	}
	
	private static PaymentMode mode(String uuid) {
		PaymentMode m = new PaymentMode();
		m.setUuid(uuid);
		return m;
	}
	
	private static Location location(String uuid, String name, Location parent) {
		Location l = new Location();
		l.setUuid(uuid);
		l.setName(name);
		l.setParentLocation(parent);
		return l;
	}
}
