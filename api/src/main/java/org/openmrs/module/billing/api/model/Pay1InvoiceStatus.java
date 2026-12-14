package org.openmrs.module.billing.api.model;

/**
 * Where a MediHealth bill stands on Pay1One. PENDING, COMPLETED and REVERSED are Pay1's own words
 * (status 0, 1, 2); FAILED means MediHealth could not hand the bill to Pay1 (it can be sent again);
 * EXPIRED means MediHealth stopped waiting for the payment (Pay1 cannot cancel a bill: cancelling
 * is the EMR's job), because the bill was voided, stayed unpaid too long, or Pay1 answered "Bill
 * Expired".
 */
public enum Pay1InvoiceStatus {
	
	FAILED,
	PENDING,
	COMPLETED,
	REVERSED,
	EXPIRED;
	
	/** Pay1's status word (or number) to ours; anything unknown is treated as still pending. */
	public static Pay1InvoiceStatus fromPay1(Object status) {
		String s = status == null ? "" : String.valueOf(status).trim().toUpperCase();
		if ("1".equals(s) || "COMPLETED".equals(s) || "PAID".equals(s) || "SUCCESS".equals(s) || "SUCCESSFUL".equals(s)) {
			return COMPLETED;
		}
		if ("2".equals(s) || "REVERSED".equals(s)) {
			return REVERSED;
		}
		return PENDING;
	}
}
