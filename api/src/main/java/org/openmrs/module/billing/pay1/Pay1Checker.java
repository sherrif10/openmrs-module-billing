package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.PaymentModeService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.api.model.PaymentMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MediHealth (Pay1 step 4): asks Pay1One whether a bill was paid (POST /emr/initialize/txn/validate
 * with our invoiceID) and, when Pay1 says COMPLETED for the amount we sent, records a "Pay1"
 * payment on the MediHealth bill, which makes it PAID.
 * <p>
 * Never trusts anything but Pay1's own answer (a callback only asks for this check). Problems are
 * flagged in {@link Pay1Invoice#getLastError()} and never settled silently: a different amount, a
 * reversal, or a bill that was already paid in MediHealth (a possible double payment).
 */
public class Pay1Checker {
	
	private static final Logger log = LoggerFactory.getLogger(Pay1Checker.class);
	
	static final String VALIDATE_PATH = "/emr/initialize/txn/validate";
	
	/** Start of the problem text when Pay1's paid amount differs from the bill sent. */
	static final String AMOUNT_MISMATCH = "Pay1 says COMPLETED for ";
	
	/** Start of the problem text when Pay1 could not be asked (kept PENDING, asked again later). */
	static final String CHECK_FAILED = "Could not check with Pay1: ";
	
	public Pay1Invoice check(Pay1Invoice invoice) {
		if (invoice == null || invoice.getStatus() == Pay1InvoiceStatus.FAILED) {
			return invoice;
		}
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		boolean expired = invoice.getStatus() == Pay1InvoiceStatus.EXPIRED;
		Bill bill = invoice.getBill();
		if (!expired && Boolean.TRUE.equals(bill.getVoided())) {
			invoice.setStatus(Pay1InvoiceStatus.EXPIRED);
			invoice.setDateLastChecked(new Date());
			invoice.setLastError(
			    "The bill was voided in MediHealth: no longer payable (Pay1 cannot cancel it; a late payment will be flagged)");
			return service.savePay1Invoice(invoice);
		}
		Map<String, Object> req = new LinkedHashMap<>();
		req.put("paymentType", "INVOICE");
		req.put("reference", invoice.getInvoiceId());
		Pay1Client.Result result = new Pay1Client(Pay1Settings.forBill(bill)).post(VALIDATE_PATH, req);
		invoice.setDateLastChecked(new Date());
		if (!result.ok()) {
			if (StringUtils.containsIgnoreCase(result.pay1Message(), "expired")) {
				invoice.setStatus(Pay1InvoiceStatus.EXPIRED);
				invoice.setLastError("Pay1 says the bill has expired (\"" + result.pay1Message() + "\")");
				return service.savePay1Invoice(invoice);
			}
			// Pay1 unreachable or refused: keep the status, show why, try again next time
			invoice.setLastError(CHECK_FAILED + result.error);
			return service.savePay1Invoice(invoice);
		}
		Map<String, Object> data = Pay1Sender.payload(result.body);
		Pay1InvoiceStatus now = Pay1InvoiceStatus.fromPay1(data.get("status"));
		if (invoice.getReference() == null) {
			invoice.setReference(StringUtils.left(str(data.get("reference")), 64));
		}
		if (now == Pay1InvoiceStatus.PENDING) {
			if (!expired) {
				invoice.setLastError(null);
				int days = Pay1Sending.load().getExpiryDays();
				Date sent = invoice.getDateSent() != null ? invoice.getDateSent() : invoice.getDateCreated();
				if (sent != null && sent.before(org.apache.commons.lang3.time.DateUtils.addDays(new Date(), -days))) {
					invoice.setStatus(Pay1InvoiceStatus.EXPIRED);
					invoice.setLastError("Not paid within " + days
					        + " days: expired in MediHealth (Pay1 cannot cancel it; a late payment will be flagged)");
				}
			}
			return service.savePay1Invoice(invoice);
		}
		invoice.setPaymentMethod(StringUtils.left(str(data.get("paymentMethod")), 64));
		invoice.setPaymentReference(StringUtils.left(str(data.get("paymentReference")), 128));
		if (now == Pay1InvoiceStatus.REVERSED) {
			invoice.setStatus(Pay1InvoiceStatus.REVERSED);
			invoice.setLastError("Pay1 reports this payment was REVERSED: check the bill and the patient");
			log.warn("Pay1 invoice {} reversed", invoice.getInvoiceId());
			return service.savePay1Invoice(invoice);
		}
		// COMPLETED
		BigDecimal paid = Pay1Sender.toAmount(data.get("totalAmount"));
		if (paid != null && invoice.getAmount() != null && paid.compareTo(invoice.getAmount()) != 0) {
			invoice.setLastError(AMOUNT_MISMATCH + "NGN " + paid.toPlainString() + " but the bill sent was NGN "
			        + invoice.getAmount().toPlainString() + ": not marked paid, check it");
			return service.savePay1Invoice(invoice);
		}
		if (invoice.getStatus() != Pay1InvoiceStatus.COMPLETED || invoice.getDatePaid() == null) {
			invoice.setDatePaid(new Date()); // a re-check of a paid bill keeps the day it was paid
		}
		invoice.setStatus(Pay1InvoiceStatus.COMPLETED);
		invoice.setLastError(null);
		if (Boolean.TRUE.equals(bill.getVoided())) {
			invoice.setLastError("Paid on Pay1 after the bill was voided in MediHealth: settle or refund by hand");
		} else if (bill.getStatus() == BillStatus.PAID && hasPay1Payment(bill, invoice.getAmount())) {
			// our own earlier attempt already recorded it (e.g. it failed just after saving the payment)
			invoice.setLastError(null);
		} else if (bill.getStatus() == BillStatus.PAID) {
			invoice.setLastError(
			    "Paid on Pay1, but the bill was already PAID in MediHealth: possible double payment, check it");
		} else {
			BigDecimal recorded = invoice.getAmount() != null ? invoice.getAmount() : paid;
			recordPayment(bill, recorded);
			String changed = Pay1Status.changedAfterPaid(recorded, bill.getTotal());
			if (changed != null) {
				invoice.setLastError(changed); // gap H: the lab bill changed while it was being sent
			} else if (expired) {
				invoice.setLastError(
				    "Paid on Pay1 after it had expired in MediHealth; the payment was recorded on the bill");
			}
		}
		log.info("Pay1 invoice {} COMPLETED ({} {})", invoice.getInvoiceId(), invoice.getPaymentMethod(),
		    invoice.getPaymentReference());
		return service.savePay1Invoice(invoice);
	}
	
	/** A "Pay1" payment for the amount sent; the bill settles itself (PAID when fully covered). */
	static void recordPayment(Bill bill, BigDecimal amount) {
		// unproxied: core's RequiredDataAdvice cannot inspect a lazy Hibernate proxy of PaymentMode
		PaymentMode pay1 = (PaymentMode) org.hibernate.Hibernate.unproxy(
		    Context.getService(PaymentModeService.class).getPaymentModeByUuid(Pay1Visits.PAY1_PAYMENT_MODE_UUID));
		Payment payment = new Payment();
		payment.setInstanceType(pay1);
		payment.setAmount(amount);
		payment.setAmountTendered(amount);
		bill.addPayment(payment);
		// the only Pay1 payment a Pay1-only PHC accepts: Pay1's own confirmation (Pay1OnlyPhcs)
		Pay1OnlyPhcs.recordingPay1(() -> Context.getService(BillService.class).saveBill(bill));
	}
	
	/** True when the bill already holds a (non-voided) Pay1 payment of this amount. */
	static boolean hasPay1Payment(Bill bill, BigDecimal amount) {
		if (bill.getPayments() == null) {
			return false;
		}
		for (Payment p : bill.getPayments()) {
			if (!Boolean.TRUE.equals(p.getVoided()) && p.getInstanceType() != null
			        && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(p.getInstanceType().getUuid())
			        && (amount == null || (p.getAmount() != null && p.getAmount().compareTo(amount) == 0))) {
				return true;
			}
		}
		return false;
	}
	
	private static String str(Object o) {
		return o == null ? null : StringUtils.trimToNull(String.valueOf(o));
	}
}
