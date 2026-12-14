package org.openmrs.module.billing.pay1;

import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.math.BigDecimal;
import java.util.Date;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pay1 step 5: the reconciliation checks, PHC scope, report days and CSV cells. */
public class Pay1ReconciliationTest {
	
	private static Pay1Invoice invoice(Pay1InvoiceStatus status, String amount) {
		Pay1Invoice i = new Pay1Invoice();
		i.setStatus(status);
		i.setAmount(new BigDecimal(amount));
		return i;
	}
	
	private static Bill bill(String total, String pay1Paid, boolean voided) {
		Bill b = new Bill();
		org.openmrs.module.billing.api.model.BillLineItem line = new org.openmrs.module.billing.api.model.BillLineItem();
		line.setPrice(new BigDecimal(total));
		line.setQuantity(1);
		line.setVoided(false);
		b.addLineItem(line);
		if (pay1Paid != null) {
			PaymentMode mode = new PaymentMode();
			mode.setUuid(Pay1Visits.PAY1_PAYMENT_MODE_UUID);
			Payment p = new Payment();
			p.setInstanceType(mode);
			p.setAmount(new BigDecimal(pay1Paid));
			p.setAmountTendered(new BigDecimal(pay1Paid));
			p.setVoided(voided);
			b.addPayment(p);
		}
		return b;
	}
	
	@Test
	public void matchingBillsHaveNoCheck() {
		assertNull(Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.COMPLETED, "52.50"), bill("52.50", "52.50", false)));
		assertNull(Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.PENDING, "52.50"), bill("52.50", null, false)));
	}
	
	@Test
	public void differencesAreFlagged() {
		assertEquals("PAID_NOT_RECORDED",
		    Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.COMPLETED, "52.50"), bill("52.50", null, false))[0]);
		assertEquals("PAID_NOT_RECORDED",
		    Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.COMPLETED, "52.50"), bill("52.50", "52.50", true))[0]);
		assertEquals("RECORDED_NOT_PAID",
		    Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.REVERSED, "52.50"), bill("52.50", "52.50", false))[0]);
		assertEquals("AMOUNT_DIFFERS",
		    Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.COMPLETED, "52.50"), bill("52.50", "50", false))[0]);
		Pay1Invoice failed = invoice(Pay1InvoiceStatus.EXPIRED, "10");
		failed.setLastError("Bill Expired");
		assertEquals("PROBLEM", Pay1Reconciliation.check(failed, bill("10", null, false))[0]);
		assertEquals("BILL_CHANGED",
		    Pay1Reconciliation.check(invoice(Pay1InvoiceStatus.PENDING, "52.50"), bill("60", null, false))[0]);
	}
	
	@Test
	public void phcScope() {
		Location state = new Location(1), phc = new Location(2), ward = new Location(3), other = new Location(4);
		phc.setParentLocation(state);
		ward.setParentLocation(phc);
		assertTrue(Pay1Reconciliation.inScope(phc, null));
		assertTrue(Pay1Reconciliation.inScope(phc, phc));
		assertTrue(Pay1Reconciliation.inScope(ward, phc));
		assertTrue(Pay1Reconciliation.inScope(phc, ward));
		assertFalse(Pay1Reconciliation.inScope(other, phc));
		assertFalse(Pay1Reconciliation.inScope(null, phc));
	}
	
	@Test
	public void reportDaysFollowLagosTime() {
		TimeZone lagos = TimeZone.getTimeZone("Africa/Lagos");
		Date start = Pay1Reconciliation.startOfDay("2026-12-06", lagos);
		assertEquals(Date.from(java.time.Instant.parse("2026-12-05T23:00:00Z")), start);
		assertEquals("2026-12-07", Pay1Reconciliation.day(Pay1Reconciliation.plusDays(start, 1, lagos), lagos));
		assertNull(Pay1Reconciliation.startOfDay("2026-13-40", lagos));
		assertNull(Pay1Reconciliation.startOfDay("6 Dec", lagos));
	}
	
	@Test
	public void csvCellsCannotBeFormulas() {
		assertEquals("\"'=HYPERLINK(1)\"", Pay1Reconciliation.cell("=HYPERLINK(1)"));
		assertEquals("\"Ada \"\"Mama\"\" Obi\"", Pay1Reconciliation.cell("Ada \"Mama\" Obi"));
		assertEquals("52.50", Pay1Reconciliation.cell(new BigDecimal("52.5")));
		assertEquals("", Pay1Reconciliation.cell(null));
	}
}
