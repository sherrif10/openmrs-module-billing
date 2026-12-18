package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (terminal flow, 2026-12-10): what the pharmacy and the lab show about a bill's Pay1
 * payment. The Pay1 bill number the patient gives at the PHC's Pay1 terminal, the amount, the phone
 * the bill is registered to, the PHC, whether it is paid, any problem (with a kind the screen can
 * word plainly) and what the user may do now: send it to Pay1, or ask Pay1 about the payment.
 */
public final class Pay1Status {
	
	private Pay1Status() {
	}
	
	/** Our answer when a bill expired in MediHealth is named (Pay1: cancelling is the EMR's job). */
	public static final String BILL_EXPIRED = "Bill Expired";
	
	/**
	 * Whether a bill sent to Pay1 can still be paid, in words for Pay1: "Pending" (it can), "Completed"
	 * (already paid), "Reversed", "Bill Expired" (voided in MediHealth, not paid within the expiry
	 * days, or already marked EXPIRED) or "Not found" (unknown, or never reached Pay1).
	 */
	public static String payableAnswer(Pay1Invoice inv, boolean billVoided, int expiryDays, java.util.Date now) {
		if (inv == null || inv.getStatus() == null || inv.getStatus() == Pay1InvoiceStatus.FAILED) {
			return "Not found";
		}
		switch (inv.getStatus()) {
			case COMPLETED:
				return "Completed";
			case REVERSED:
				return "Reversed";
			case EXPIRED:
				return BILL_EXPIRED;
			default:
				java.util.Date sent = inv.getDateSent() != null ? inv.getDateSent() : inv.getDateCreated();
				if (billVoided || (sent != null && sent.before(DateUtils.addDays(now, -Math.max(1, expiryDays))))) {
					return BILL_EXPIRED;
				}
				return "Pending";
		}
	}
	
	public static Map<String, Object> of(Bill b) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("bill", b.getUuid());
		m.put("receiptNumber", b.getReceiptNumber());
		m.put("billStatus", String.valueOf(b.getStatus()));
		m.put("billVoided", Boolean.TRUE.equals(b.getVoided()));
		m.put("total", b.getTotal());
		// so the pharmacist can confirm with the patient who the Pay1 bill is for
		Patient p = b.getPatient();
		m.put("patientName", p == null || p.getPersonName() == null ? null : p.getPersonName().getFullName());
		m.put("patientId", Pay1BillBuilder.medihealthId(p));
		m.put("patientPhone", StringUtils.trimToNull(Pay1BillBuilder.phone(p)));
		m.put("phoneIsNextOfKin", Pay1BillBuilder.NEXT_OF_KIN_PHONE_ATTRIBUTE.equals(Pay1BillBuilder.phoneType(p)));
		Location phc = phcOf(b);
		m.put("phc", phc == null ? null : phc.getName());
		m.put("terminalId", phc == null ? null : Pay1Mapping.load().terminalFor(phc));
		PaymentMode mode = Pay1Visits.paymentModeOf(b);
		boolean pay1Visit = mode != null && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(mode.getUuid());
		m.put("visitPaymentMethod", mode == null ? null : mode.getName());
		m.put("pay1Visit", pay1Visit);
		
		Pay1Sending sending = Pay1Sending.load();
		Pay1Invoice i = Context.getService(Pay1InvoiceService.class).getPay1InvoiceByBill(b);
		Pay1InvoiceStatus st = i == null ? null : i.getStatus();
		m.put("invoice", i == null ? null : i.getUuid());
		m.put("pay1Status", st == null ? null : String.valueOf(st));
		m.put("pay1InvoiceId", i == null ? null : i.getInvoiceId());
		m.put("pay1Reference", i == null ? null : i.getReference());
		m.put("pay1Amount", i == null ? null : i.getAmount());
		m.put("dateSent", i == null ? null : i.getDateSent());
		m.put("expiresOn",
		    i == null || i.getDateSent() == null ? null : DateUtils.addDays(i.getDateSent(), sending.getExpiryDays()));
		m.put("dateLastChecked", i == null ? null : i.getDateLastChecked());
		m.put("attempts", i == null ? null : i.getAttempts());
		m.put("datePaid", i == null ? null : i.getDatePaid());
		m.put("paymentMethod", i == null ? null : i.getPaymentMethod());
		m.put("paymentReference", i == null ? null : i.getPaymentReference());
		String problem = i == null ? null : i.getLastError();
		if (StringUtils.isBlank(problem) && st == Pay1InvoiceStatus.PENDING) {
			problem = changedSinceSent(i.getAmount(), b.getTotal());
		}
		m.put("problem", problem);
		m.put("problemKind", problemKind(st, problem));
		m.put("autoSend", sending.isAutoSend());
		boolean connected = Pay1Settings.load().problem() == null;
		m.put("canSend",
		    pay1Visit && connected && Pay1Sender.refusal(b) == null && (st == null || st == Pay1InvoiceStatus.FAILED));
		m.put("canCheck", connected && (st == Pay1InvoiceStatus.PENDING || st == Pay1InvoiceStatus.EXPIRED));
		m.put("items", items(b));
		return m;
	}
	
	/**
	 * A word for the screen to explain the problem plainly: NOT_SENT, AMOUNT_MISMATCH, CHECK_FAILED
	 * (Pay1 could not be reached; asked again later), EXPIRED, REVERSED, PAID_WITH_PROBLEM, OTHER.
	 */
	static String problemKind(Pay1InvoiceStatus status, String problem) {
		if (status == null) {
			return null;
		}
		switch (status) {
			case FAILED:
				return "NOT_SENT";
			case EXPIRED:
				return "EXPIRED";
			case REVERSED:
				return "REVERSED";
			default:
				break;
		}
		if (StringUtils.isBlank(problem)) {
			return null;
		}
		if (status == Pay1InvoiceStatus.COMPLETED) {
			return "PAID_WITH_PROBLEM";
		}
		if (problem.startsWith(Pay1Checker.AMOUNT_MISMATCH)) {
			return "AMOUNT_MISMATCH";
		}
		if (problem.startsWith(Pay1Checker.CHECK_FAILED)) {
			return "CHECK_FAILED";
		}
		return "OTHER";
	}
	
	/** The PHC of the bill: its cash point's location, else the location of the visit. */
	public static Location phcOf(Bill b) {
		Location phc = Pay1Reconciliation.phcOf(b);
		if (phc == null) {
			org.openmrs.Visit v = Pay1Visits.visitOf(b);
			phc = v == null ? null : v.getLocation();
		}
		return phc;
	}
	
	/** True when a user logged in at "scope" may see this bill (null scope = any PHC). */
	public static boolean inScope(Bill b, Location scope) {
		Location phc = phcOf(b);
		return phc == null || Pay1Reconciliation.inScope(phc, scope);
	}
	
	private static List<Map<String, Object>> items(Bill b) {
		List<Map<String, Object>> out = new ArrayList<>();
		if (b.getLineItems() == null) {
			return out;
		}
		for (BillLineItem line : b.getLineItems()) {
			if (Boolean.TRUE.equals(line.getVoided())) {
				continue;
			}
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("name", Pay1PaidNotices.itemName(line));
			item.put("quantity", line.getQuantity());
			BigDecimal price = line.getPrice() == null ? BigDecimal.ZERO : line.getPrice();
			item.put("total", price.multiply(BigDecimal.valueOf(line.getQuantity() == null ? 0 : line.getQuantity())));
			item.put("order", line.getOrder() == null ? null : line.getOrder().getUuid());
			item.put("stopped", stopped(line.getOrder()));
			out.add(item);
		}
		return out;
	}
	
	/**
	 * Why the item's lab test will not be carried out (REJECTED by the lab, STOPPED, VOIDED), or null.
	 * Shown on the bill so staff know the patient may be owed a refund for it.
	 */
	static String stopped(org.openmrs.Order line) {
		org.openmrs.Order order = line == null ? null
		        : org.openmrs.api.db.hibernate.HibernateUtil.getRealObjectFromProxy(line);
		if (!(order instanceof org.openmrs.TestOrder)) {
			return null; // drug orders end when dispensed; only tests are flagged
		}
		if (Boolean.TRUE.equals(order.getVoided())) {
			return "VOIDED";
		}
		if (order.getFulfillerStatus() == org.openmrs.Order.FulfillerStatus.DECLINED) {
			return "REJECTED";
		}
		if (order.getDateStopped() != null && order.getFulfillerStatus() != org.openmrs.Order.FulfillerStatus.COMPLETED) {
			return "STOPPED";
		}
		return null;
	}
	
	/**
	 * Gap H: a lab bill can still gain or lose a test while it is being sent. When the bill no longer
	 * matches what Pay1 holds, says what the patient pays where (null when they match).
	 */
	static String changedSinceSent(BigDecimal sent, BigDecimal now) {
		if (sent == null || now == null || cents(sent).compareTo(cents(now)) == 0) {
			return null;
		}
		String head = "The bill changed after it went to Pay1: Pay1 holds NGN " + Pay1LabGate.money(sent)
		        + ", the bill is now NGN " + Pay1LabGate.money(now) + ". ";
		return now.compareTo(sent) > 0
		        ? head + "The patient pays NGN " + Pay1LabGate.money(sent) + " on Pay1 and the other NGN "
		                + Pay1LabGate.money(now.subtract(sent)) + " at the cashier."
		        : head + "If the patient pays on Pay1, refund NGN " + Pay1LabGate.money(sent.subtract(now)) + ".";
	}
	
	/**
	 * After a Pay1 payment: what is left to collect or refund when the bill changed (null when not).
	 */
	static String changedAfterPaid(BigDecimal paid, BigDecimal total) {
		if (paid == null || total == null || cents(paid).compareTo(cents(total)) == 0) {
			return null;
		}
		String head = "Paid on Pay1 NGN " + Pay1LabGate.money(paid) + ", but the bill is NGN " + Pay1LabGate.money(total)
		        + " in MediHealth (it changed after it went to Pay1): ";
		return total.compareTo(paid) > 0
		        ? head + "collect the other NGN " + Pay1LabGate.money(total.subtract(paid))
		                + " at the cashier before the rest is done."
		        : head + "refund NGN " + Pay1LabGate.money(paid.subtract(total)) + ".";
	}
	
	private static BigDecimal cents(BigDecimal a) {
		return a.setScale(2, java.math.RoundingMode.HALF_UP);
	}
}
