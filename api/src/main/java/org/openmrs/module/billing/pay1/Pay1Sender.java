package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * MediHealth (Pay1 step 3): hands one MediHealth bill to Pay1One (POST /emr/initialize/txn/new) and
 * records the result in {@link Pay1Invoice}.
 * <p>
 * Rules: a bill that Pay1 already holds (PENDING, COMPLETED, REVERSED) is never sent again, because
 * a Pay1 invoice cannot be changed (409 for the same invoiceID with other details). A FAILED
 * attempt may be retried: re-sending an identical body is safe on Pay1's side. The amount sent is
 * the bill amount only; Pay1's transaction fee is paid by the patient from their Pay1 account.
 * <p>
 * 2026-12-10 (terminal flow): a bill that is voided or no longer unpaid is never sent (the patient
 * would pay twice); a FAILED attempt is retried by the sync task at growing intervals, at most
 * {@link #MAX_ATTEMPTS} tries in all; a pharmacy bill of a Pay1 visit is sent the moment it is
 * created ({@link #sendNowIfPay1Visit(Bill)}), because the patient walks straight to the terminal.
 */
public class Pay1Sender {
	
	private static final Logger log = LoggerFactory.getLogger(Pay1Sender.class);
	
	static final String INITIALIZE_PATH = "/emr/initialize/txn/new";
	
	/** Tries in all (the first send and the automatic retries) before the sync task gives up. */
	public static final int MAX_ATTEMPTS = 6;
	
	/** Minutes to wait before retry n (after attempt n): 1, 2, 5, 15, then 30. */
	static final int[] RETRY_AFTER_MINUTES = { 1, 2, 5, 15, 30 };
	
	public Pay1Invoice send(Bill bill) {
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Invoice invoice = service.getPay1InvoiceByBill(bill);
		if (invoice != null && invoice.getStatus() != Pay1InvoiceStatus.FAILED) {
			return invoice;
		}
		String refusal = refusal(bill);
		if (refusal != null) {
			if (invoice != null) {
				return invoice;
			}
			throw new IllegalStateException(refusal + ": not sent to Pay1");
		}
		Pay1Settings settings = Pay1Settings.forBill(bill); // the PHC's own Pay1 login when it has one (gap F)
		Pay1BillBuilder.Built built = new Pay1BillBuilder(settings, Pay1Mapping.load()).build(bill);
		if (invoice == null) {
			invoice = new Pay1Invoice();
			invoice.setBill(bill);
			invoice.setInvoiceId(Pay1BillBuilder.invoiceId(bill));
		}
		invoice.setAttempts(invoice.getAttempts() == null ? 1 : invoice.getAttempts() + 1);
		invoice.setAmount(toAmount(built.body.get("totalAmount")));
		invoice.setCustomerId(str(built.body.get("customerID")));
		Object meta = built.body.get("customerMeta");
		if (meta instanceof Map) {
			invoice.setCustomerPhone(StringUtils.left(str(((Map<?, ?>) meta).get("customerPhone")), 32));
		}
		if (!built.ready()) {
			invoice.setStatus(Pay1InvoiceStatus.FAILED);
			invoice.setLastError("Not sent: " + StringUtils.join(built.problems, "; "));
			if (built.nothingToPay) {
				invoice.setAttempts(MAX_ATTEMPTS); // nothing to pay: never tried again
			}
			return service.savePay1Invoice(invoice);
		}
		Pay1Client.Result result = new Pay1Client(settings).post(INITIALIZE_PATH, built.body);
		if (result.ok()) {
			Map<String, Object> data = payload(result.body);
			invoice.setReference(StringUtils.left(str(data.get("reference")), 64));
			invoice.setStatus(Pay1InvoiceStatus.fromPay1(data.get("status")));
			invoice.setDateSent(new Date());
			invoice.setLastError(null);
		} else {
			invoice.setStatus(Pay1InvoiceStatus.FAILED);
			invoice.setLastError(result.error);
		}
		log.info("Pay1 bill {} ({}) -> {}", invoice.getInvoiceId(), bill.getUuid(), invoice.getStatus());
		return service.savePay1Invoice(invoice);
	}
	
	/**
	 * Why this bill must not go to Pay1, or null. Only an unpaid bill that is not voided may go:
	 * anything else would ask the patient to pay again.
	 */
	public static String refusal(Bill bill) {
		if (bill == null) {
			return "No bill";
		}
		if (Boolean.TRUE.equals(bill.getVoided())) {
			return "The bill was voided";
		}
		if (bill.getStatus() == BillStatus.PAID) {
			return "The bill is already paid";
		}
		if (bill.getStatus() != BillStatus.PENDING) {
			return "The bill is " + String.valueOf(bill.getStatus()).toLowerCase() + ", not waiting for payment";
		}
		return null;
	}
	
	/** True when a FAILED invoice has waited long enough for its next automatic try. */
	static boolean dueForRetry(Pay1Invoice invoice, Date now) {
		int attempts = invoice.getAttempts() == null ? 1 : Math.max(1, invoice.getAttempts());
		if (attempts >= MAX_ATTEMPTS) {
			return false;
		}
		int wait = RETRY_AFTER_MINUTES[Math.min(attempts, RETRY_AFTER_MINUTES.length) - 1];
		Date last = invoice.getDateChanged() != null ? invoice.getDateChanged() : invoice.getDateCreated();
		return last == null || now.getTime() - last.getTime() >= TimeUnit.MINUTES.toMillis(wait);
	}
	
	/**
	 * Sends a bill just created at the pharmacy straight to Pay1 when its visit is paid with Pay1 and
	 * automatic sending is on, so it is at the terminal before the patient is. Never throws: a failure
	 * is kept on the invoice (FAILED) and retried by the sync task; null when the bill is not for Pay1
	 * or automatic sending is off.
	 */
	public static Pay1Invoice sendNowIfPay1Visit(final Bill bill) {
		try {
			return Pay1Privileges.run(() -> {
				Pay1Sending sending = Pay1Sending.load();
				if (!sending.isAutoSend() || sending.getSendFrom() == null || Pay1Settings.load().problem() != null) {
					return null;
				}
				if (bill.getDateCreated() != null && bill.getDateCreated().before(sending.getSendFrom())) {
					return null;
				}
				if (!Pay1Visits.isPay1Visit(bill)) {
					return null;
				}
				return new Pay1Sender().send(bill);
			});
		}
		catch (RuntimeException e) {
			log.error("Could not send bill " + bill.getUuid() + " to Pay1 straight away; the sync task will", e);
			return null;
		}
	}
	
	/** Pay1 answers either flat ({reference, status}) or wrapped ({data: {...}}). */
	@SuppressWarnings("unchecked")
	static Map<String, Object> payload(Map<String, Object> body) {
		if (body != null && body.get("data") instanceof Map) {
			return (Map<String, Object>) body.get("data");
		}
		return body;
	}
	
	static BigDecimal toAmount(Object o) {
		try {
			return o == null ? null : new BigDecimal(String.valueOf(o));
		}
		catch (NumberFormatException e) {
			return null;
		}
	}
	
	private static String str(Object o) {
		return o == null ? null : StringUtils.trimToNull(String.valueOf(o));
	}
}
