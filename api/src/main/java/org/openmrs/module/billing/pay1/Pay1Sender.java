package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Date;
import java.util.Map;

/**
 * MediHealth (Pay1 step 3): hands one MediHealth bill to Pay1One (POST /emr/initialize/txn/new) and
 * records the result in {@link Pay1Invoice}.
 * <p>
 * Rules: a bill that Pay1 already holds (PENDING, COMPLETED, REVERSED) is never sent again, because
 * a Pay1 invoice cannot be changed (409 for the same invoiceID with other details). A FAILED
 * attempt may be retried: re-sending an identical body is safe on Pay1's side. The amount sent is
 * the bill amount only; Pay1's transaction fee is paid by the patient from their Pay1 account.
 */
public class Pay1Sender {
	
	private static final Logger log = LoggerFactory.getLogger(Pay1Sender.class);
	
	static final String INITIALIZE_PATH = "/emr/initialize/txn/new";
	
	public Pay1Invoice send(Bill bill) {
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Invoice invoice = service.getPay1InvoiceByBill(bill);
		if (invoice != null && invoice.getStatus() != Pay1InvoiceStatus.FAILED) {
			return invoice;
		}
		Pay1Settings settings = Pay1Settings.load();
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
