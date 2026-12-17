package org.openmrs.module.billing.pay1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.Visit;
import org.openmrs.VisitAttribute;
import org.openmrs.VisitAttributeType;
import org.openmrs.VisitType;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.CashierItemPrice;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 2026-12-17 PHC patient flow: registration / revisit fee. */
public class Pay1VisitFeesTest {
	
	@Test
	public void theSettingIsReadSafely() {
		assertEquals("svc-r",
		    Pay1VisitFees.read("{\"registration\":\" svc-r \",\"revisit\":\"\",\"x\":\"y\"}").get("registration"));
		assertEquals(1, Pay1VisitFees.read("{\"registration\":\"svc-r\",\"revisit\":\"\"}").size());
		assertTrue(Pay1VisitFees.read("{broken").isEmpty());
		assertTrue(Pay1VisitFees.read(null).isEmpty());
	}
	
	@Test
	public void aLabWalkInPaysNoRegistrationFee() {
		Visit byAttribute = visit("OPD Visit");
		attribute(byAttribute, Pay1VisitFees.WALK_IN_ATTRIBUTE, "true");
		assertTrue(Pay1VisitFees.isWalkIn(byAttribute));
		assertTrue(Pay1VisitFees.isWalkIn(visit("Walk-In Lab Visit")));
	}
	
	@Test
	public void nonPayingIsReadFromThePatientType() {
		Visit paying = visit("OPD Visit");
		attribute(paying, Pay1VisitFees.PATIENT_TYPE_ATTRIBUTE, Pay1VisitFees.PAYING);
		assertFalse(Pay1VisitFees.isNonPaying(paying));
		Visit exempt = visit("OPD Visit");
		attribute(exempt, Pay1VisitFees.PATIENT_TYPE_ATTRIBUTE, "non-paying-concept");
		assertTrue(Pay1VisitFees.isNonPaying(exempt));
		assertFalse("not chosen = paying", Pay1VisitFees.isNonPaying(visit("OPD Visit")));
	}
	
	@Test
	public void thePay1PriceWinsElseTheFirstPriceAboveZero() {
		BillableService s = new BillableService();
		List<CashierItemPrice> prices = new ArrayList<>();
		prices.add(price("Free", "0", "cash"));
		prices.add(price("Bank transfer", "250", "transfer"));
		prices.add(price("Cash", "300", "cash"));
		s.setServicePrices(prices);
		assertEquals("250", Pay1VisitFees.priceOf(s).getPrice().toPlainString());
		prices.add(price("Pay1", "260", Pay1Visits.PAY1_PAYMENT_MODE_UUID));
		assertEquals("260", Pay1VisitFees.priceOf(s).getPrice().toPlainString());
		assertNull(Pay1VisitFees.priceOf(new BillableService()));
	}
	
	private static CashierItemPrice price(String name, String amount, String mode) {
		CashierItemPrice p = new CashierItemPrice();
		p.setName(name);
		p.setPrice(new BigDecimal(amount));
		PaymentMode m = new PaymentMode();
		m.setUuid(mode);
		p.setPaymentMode(m);
		return p;
	}
	
	private static Visit visit(String type) {
		Visit v = new Visit();
		VisitType t = new VisitType();
		t.setName(type);
		v.setVisitType(t);
		return v;
	}
	
	private static void attribute(Visit v, String typeUuid, String value) {
		VisitAttributeType t = new VisitAttributeType();
		t.setUuid(typeUuid);
		VisitAttribute a = new VisitAttribute();
		a.setAttributeType(t);
		a.setValueReferenceInternal(value);
		v.addAttribute(a);
	}
}
