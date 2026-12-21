package org.openmrs.module.billing.pay1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.module.billing.api.model.Bill;

import java.util.Date;

/** 2026-12-20: at a Pay1-only PHC no bill is made for a visit that was not started with Pay1. */
public class Pay1BillNeedsPay1VisitTest {
	
	@Test
	public void atAPay1OnlyPhcABillNeedsAPay1Visit() {
		Date since = new Date();
		assertNull(Pay1OnlyPhcs.newBillRule(null, false, false)); // not a Pay1-only PHC
		assertNull(Pay1OnlyPhcs.newBillRule(since, true, true)); // Pay1 visit
		assertEquals(Pay1OnlyPhcs.CODE_NO_PAY1_VISIT, Pay1OnlyPhcs.newBillRule(since, true, false));
		assertEquals(Pay1OnlyPhcs.CODE_NO_VISIT, Pay1OnlyPhcs.newBillRule(since, false, false));
		assertTrue(Pay1OnlyPhcs.text(Pay1OnlyPhcs.CODE_NO_PAY1_VISIT, null).contains("not started with Pay1"));
		assertTrue(Pay1OnlyPhcs.text(Pay1OnlyPhcs.CODE_NO_VISIT, null).contains("no visit open"));
	}
	
	@Test
	public void existingAdjustedAndAlreadyCheckedBillsAreNeverRefused() {
		Bill existing = new Bill();
		existing.setId(5);
		assertNull(Pay1OnlyPhcs.newBillRefusal(existing));
		
		Bill adjustment = new Bill();
		adjustment.setBillAdjusted(existing);
		assertNull(Pay1OnlyPhcs.newBillRefusal(adjustment));
		
		Bill voided = new Bill();
		voided.setVoided(true);
		assertNull(Pay1OnlyPhcs.newBillRefusal(voided));
		
		assertNull(Pay1OnlyPhcs.checkedAlready(() -> Pay1OnlyPhcs.newBillRefusal(new Bill())));
		assertNull(Pay1OnlyPhcs.newBillRefusal(null));
	}
}
