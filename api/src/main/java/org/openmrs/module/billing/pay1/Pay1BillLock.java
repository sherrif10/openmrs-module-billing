package org.openmrs.module.billing.pay1;

import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * MediHealth (Pay1 gap G, 2026-12-11): a bill Pay1 holds (waiting for payment, or paid there) keeps
 * its lines. Pay1 cannot change a bill, so changing ours afterwards made the two disagree and was
 * only noticed in the reconciliation. Payments, status changes and voiding the whole bill stay
 * allowed; a save that changes what the lines add up to is refused with a plain message. A bill
 * that failed to reach Pay1, or whose Pay1 bill expired or was reversed, can be corrected as
 * before.
 */
public final class Pay1BillLock {
	
	static final String LOCKED = "This bill is at Pay1 as %s (NGN %s) and cannot be changed: Pay1 cannot change a bill. "
	        + "Leave it as it is and put anything extra on a new bill; to cancel it, void the whole bill.";
	
	private Pay1BillLock() {
	}
	
	/**
	 * Why this save must be refused, or null. {@code storedTotal} is what the bill's lines added up to
	 * before this save; only a change of that total is refused, so a bill that already differed from
	 * Pay1 can still take payments.
	 */
	public static String refusal(Bill bill, Pay1Invoice invoice, BigDecimal storedTotal) {
		if (bill == null || bill.getId() == null || Boolean.TRUE.equals(bill.getVoided()) || invoice == null
		        || storedTotal == null) {
			return null;
		}
		if (invoice.getStatus() != Pay1InvoiceStatus.PENDING && invoice.getStatus() != Pay1InvoiceStatus.COMPLETED) {
			return null;
		}
		if (cents(linesTotal(bill)).compareTo(cents(storedTotal)) == 0) {
			return null;
		}
		return String.format(LOCKED, invoice.getInvoiceId(),
		    Pay1LabGate.money(invoice.getAmount() != null ? invoice.getAmount() : storedTotal));
	}
	
	/** Price x quantity of the lines that are not voided (a line with no price counts as NGN 0). */
	static BigDecimal linesTotal(Bill bill) {
		BigDecimal sum = BigDecimal.ZERO;
		if (bill.getLineItems() != null) {
			for (BillLineItem line : bill.getLineItems()) {
				if (line == null || Boolean.TRUE.equals(line.getVoided()) || line.getPrice() == null) {
					continue;
				}
				sum = sum.add(
				    line.getPrice().multiply(BigDecimal.valueOf(line.getQuantity() == null ? 0 : line.getQuantity())));
			}
		}
		return sum;
	}
	
	private static BigDecimal cents(BigDecimal a) {
		return a.setScale(2, RoundingMode.HALF_UP);
	}
}
