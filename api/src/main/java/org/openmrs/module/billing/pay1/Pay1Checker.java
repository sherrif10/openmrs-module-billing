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
	
	public Pay1Invoice check(Pay1Invoice invoice) {
		if (invoice == null || invoice.getStatus() == Pay1InvoiceStatus.FAILED) {
			return invoice;
		}
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Map<String, Object> req = new LinkedHashMap<>();
		req.put("paymentType", "INVOICE");
		req.put("reference", invoice.getInvoiceId());
		Pay1Client.Result result = new Pay1Client(Pay1Settings.load()).post(VALIDATE_PATH, req);
		invoice.setDateLastChecked(new Date());
		if (!result.ok()) {
			// Pay1 unreachable or refused: keep the status, show why, try again next time
			invoice.setLastError("Could not check with Pay1: " + result.error);
			return service.savePay1Invoice(invoice);
		}
		Map<String, Object> data = Pay1Sender.payload(result.body);
		Pay1InvoiceStatus now = Pay1InvoiceStatus.fromPay1(data.get("status"));
		if (invoice.getReference() == null) {
			invoice.setReference(StringUtils.left(str(data.get("reference")), 64));
		}
		if (now == Pay1InvoiceStatus.PENDING) {
			invoice.setLastError(null);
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
			invoice.setLastError("Pay1 says COMPLETED for NGN " + paid.toPlainString() + " but the bill sent was NGN "
			        + invoice.getAmount().toPlainString() + ": not marked paid, check it");
			return service.savePay1Invoice(invoice);
		}
		invoice.setStatus(Pay1InvoiceStatus.COMPLETED);
		invoice.setDatePaid(new Date());
		invoice.setLastError(null);
		Bill bill = invoice.getBill();
		if (bill.getStatus() == BillStatus.PAID) {
			invoice.setLastError(
			    "Paid on Pay1, but the bill was already PAID in MediHealth: possible double payment, check it");
		} else {
			recordPayment(bill, invoice.getAmount() != null ? invoice.getAmount() : paid);
		}
		log.info("Pay1 invoice {} COMPLETED ({} {})", invoice.getInvoiceId(), invoice.getPaymentMethod(),
		    invoice.getPaymentReference());
		return service.savePay1Invoice(invoice);
	}
	
	/** A "Pay1" payment for the amount sent; the bill settles itself (PAID when fully covered). */
	static void recordPayment(Bill bill, BigDecimal amount) {
		PaymentMode pay1 = Context.getService(PaymentModeService.class)
		        .getPaymentModeByUuid(Pay1Visits.PAY1_PAYMENT_MODE_UUID);
		Payment payment = new Payment();
		payment.setInstanceType(pay1);
		payment.setAmount(amount);
		payment.setAmountTendered(amount);
		bill.addPayment(payment);
		Context.getService(BillService.class).saveBill(bill);
	}
	
	private static String str(Object o) {
		return o == null ? null : StringUtils.trimToNull(String.valueOf(o));
	}
}
