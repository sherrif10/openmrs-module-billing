package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * MediHealth: Pay1 reconciliation for a period. It compares what Pay1 says was paid with the Pay1
 * payments recorded on MediHealth bills and lists every difference, per PHC (Biller ID) and in
 * total, so the money Pay1 settles can be matched with MediHealth. Days follow the report time zone
 * (Lagos by default), not the server's.
 */
public class Pay1Reconciliation {
	
	/** Time zone of the report's days and times (Pay1 and the facilities are in Nigeria). */
	public static final String TIME_ZONE = "billing.pay1.reportTimeZone";
	
	public static final String DEFAULT_TIME_ZONE = "Africa/Lagos";
	
	public static final int MAX_DAYS = 92;
	
	public static final int MAX_ROWS = 5000;
	
	/** CSV columns, in order; each row map uses these keys too. */
	public static final String[][] COLUMNS = { { "dateSent", "Sent to Pay1" }, { "datePaid", "Paid on Pay1" },
	        { "phc", "PHC" }, { "billerId", "Biller ID" }, { "receiptNumber", "Bill" }, { "patient", "Patient" },
	        { "patientId", "MediHealth ID" }, { "phone", "Phone" }, { "invoiceId", "Pay1 invoice ID" },
	        { "reference", "Pay1 reference" }, { "status", "Pay1 status" }, { "amount", "Amount (NGN)" },
	        { "paymentMethod", "Paid with" }, { "paymentReference", "Payment reference" },
	        { "billStatus", "Bill status in MediHealth" }, { "recorded", "Pay1 payment on the bill (NGN)" },
	        { "check", "Check" }, { "details", "Details" } };
	
	public static TimeZone timeZone() {
		String id = StringUtils.trimToNull(Context.getAdministrationService().getGlobalProperty(TIME_ZONE));
		return TimeZone.getTimeZone(id != null ? id : DEFAULT_TIME_ZONE);
	}
	
	/** Start of the given day (yyyy-MM-dd) in the zone, or null when it is not a date. */
	public static Date startOfDay(String day, TimeZone zone) {
		if (StringUtils.isBlank(day) || !day.trim().matches("\\d{4}-\\d{2}-\\d{2}")) {
			return null;
		}
		SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
		f.setTimeZone(zone);
		f.setLenient(false);
		try {
			return f.parse(day.trim());
		}
		catch (java.text.ParseException e) {
			return null;
		}
	}
	
	public static Date plusDays(Date d, int days, TimeZone zone) {
		Calendar c = Calendar.getInstance(zone);
		c.setTime(d);
		c.add(Calendar.DAY_OF_MONTH, days);
		return c.getTime();
	}
	
	public static String day(Date d, TimeZone zone) {
		SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd");
		f.setTimeZone(zone);
		return f.format(d);
	}
	
	/**
	 * The checks for one bill sent to Pay1: {code, explanation}, or null when it matches. A Pay1 bill
	 * matches when Pay1 and MediHealth agree it is paid (or both agree it is not) for the same amount.
	 */
	public static String[] check(Pay1Invoice i, Bill b) {
		BigDecimal recorded = recordedPay1(b);
		boolean onBill = recorded.signum() > 0;
		Pay1InvoiceStatus st = i.getStatus();
		if (st == Pay1InvoiceStatus.COMPLETED && !onBill) {
			return new String[] { "PAID_NOT_RECORDED",
			        "Pay1 says paid, but there is no Pay1 payment on the MediHealth bill" };
		}
		if (st != Pay1InvoiceStatus.COMPLETED && onBill) {
			return new String[] { "RECORDED_NOT_PAID", "A Pay1 payment is on the MediHealth bill, but Pay1 says " + st };
		}
		if (onBill && i.getAmount() != null && recorded.compareTo(i.getAmount()) != 0) {
			return new String[] { "AMOUNT_DIFFERS", "Pay1 bill NGN " + plain(i.getAmount())
			        + " but the Pay1 payment on the MediHealth bill is NGN " + plain(recorded) };
		}
		if (b != null && b.getTotal() != null && i.getAmount() != null && b.getTotal().compareTo(i.getAmount()) != 0) {
			return new String[] { "BILL_CHANGED", "The bill total is now NGN " + plain(b.getTotal()) + " but NGN "
			        + plain(i.getAmount()) + " was sent to Pay1" };
		}
		if (StringUtils.isNotBlank(i.getLastError())) {
			return new String[] { "PROBLEM", i.getLastError() };
		}
		return null;
	}
	
	/** Sum of the bill's non-voided Pay1 payments. */
	static BigDecimal recordedPay1(Bill b) {
		BigDecimal sum = BigDecimal.ZERO;
		if (b == null || b.getPayments() == null) {
			return sum;
		}
		for (Payment p : b.getPayments()) {
			if (isPay1(p) && p.getAmount() != null) {
				sum = sum.add(p.getAmount());
			}
		}
		return sum;
	}
	
	static boolean isPay1(Payment p) {
		return p != null && !Boolean.TRUE.equals(p.getVoided()) && p.getInstanceType() != null
		        && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(p.getInstanceType().getUuid());
	}
	
	/** True when the bill's PHC is the given location, inside it, or contains it (null = every PHC). */
	static boolean inScope(Location billPhc, Location scope) {
		if (scope == null) {
			return true;
		}
		for (Location l = billPhc; l != null; l = l.getParentLocation()) {
			if (l.equals(scope)) {
				return true;
			}
		}
		for (Location l = scope.getParentLocation(); l != null; l = l.getParentLocation()) {
			if (l.equals(billPhc)) {
				return true;
			}
		}
		return false;
	}
	
	static Location phcOf(Bill b) {
		return b != null && b.getCashPoint() != null ? b.getCashPoint().getLocation() : null;
	}
	
	/** The report for [from, to) limited to one PHC (null = all). */
	public static Map<String, Object> build(Date from, Date to, Location scope, TimeZone zone) {
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Mapping mapping = Pay1Mapping.load();
		String defaultBiller = Pay1Settings.load().getBillerId();
		SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm");
		time.setTimeZone(zone);
		
		List<Map<String, Object>> rows = new ArrayList<>();
		Map<String, Map<String, Object>> byPhc = new LinkedHashMap<>();
		Map<String, Map<String, Object>> byMethod = new LinkedHashMap<>();
		Map<String, Integer> statusCounts = new LinkedHashMap<>();
		int sentCount = 0, paidCount = 0, problems = 0;
		BigDecimal sentAmount = BigDecimal.ZERO, paidAmount = BigDecimal.ZERO, pendingAmount = BigDecimal.ZERO;
		Set<Integer> billsWithInvoice = new HashSet<>();
		
		List<Pay1Invoice> invoices = service.getPay1InvoicesInPeriod(from, to, MAX_ROWS);
		for (Pay1Invoice i : invoices) {
			Bill b = i.getBill();
			if (b != null) {
				billsWithInvoice.add(b.getId());
			}
			Location phc = phcOf(b);
			if (!inScope(phc, scope)) {
				continue;
			}
			BigDecimal amount = i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO;
			Date sent = i.getDateSent() != null ? i.getDateSent() : i.getDateCreated();
			boolean sentInPeriod = sent != null && !sent.before(from) && sent.before(to);
			boolean paidInPeriod = i.getStatus() == Pay1InvoiceStatus.COMPLETED && i.getDatePaid() != null
			        && !i.getDatePaid().before(from) && i.getDatePaid().before(to);
			Map<String, Object> p = phcTotals(byPhc, phc, mapping, defaultBiller);
			if (sentInPeriod) {
				sentCount++;
				sentAmount = sentAmount.add(amount);
				add(p, "sentCount", "sentAmount", amount);
				String st = String.valueOf(i.getStatus());
				statusCounts.put(st, statusCounts.getOrDefault(st, 0) + 1);
				if (i.getStatus() == Pay1InvoiceStatus.PENDING) {
					pendingAmount = pendingAmount.add(amount);
				}
			}
			if (paidInPeriod) {
				paidCount++;
				paidAmount = paidAmount.add(amount);
				add(p, "paidCount", "paidAmount", amount);
				String method = StringUtils.defaultIfBlank(i.getPaymentMethod(), "Not given");
				Map<String, Object> m = byMethod.computeIfAbsent(method, k -> totals("method", k));
				add(m, "count", "amount", amount);
			}
			String[] check = check(i, b);
			if (check != null) {
				problems++;
				p.put("problems", (Integer) p.get("problems") + 1);
			}
			Map<String, Object> r = row(b, phc, mapping, defaultBiller);
			r.put("dateSent", sent == null ? null : time.format(sent));
			r.put("datePaid", i.getDatePaid() == null ? null : time.format(i.getDatePaid()));
			r.put("phone", StringUtils.defaultIfBlank(i.getCustomerPhone(), (String) r.get("phone")));
			r.put("invoiceId", i.getInvoiceId());
			r.put("reference", i.getReference());
			r.put("status", String.valueOf(i.getStatus()));
			r.put("amount", amount);
			r.put("paymentMethod", i.getPaymentMethod());
			r.put("paymentReference", i.getPaymentReference());
			r.put("check", check == null ? "OK" : check[0]);
			r.put("details", check == null ? null : check[1]);
			r.put("uuid", i.getUuid());
			rows.add(r);
		}
		
		// Pay1 payments recorded in MediHealth in the period, and those not confirmed by Pay1 (typed in by hand)
		BigDecimal recordedAmount = BigDecimal.ZERO;
		int recordedCount = 0;
		for (Payment pay : service.getPaymentsByMode(Pay1Visits.PAY1_PAYMENT_MODE_UUID, from, to, MAX_ROWS)) {
			Bill b = pay.getBill();
			Location phc = phcOf(b);
			if (!inScope(phc, scope) || pay.getAmount() == null) {
				continue;
			}
			recordedCount++;
			recordedAmount = recordedAmount.add(pay.getAmount());
			Map<String, Object> p = phcTotals(byPhc, phc, mapping, defaultBiller);
			add(p, "recordedCount", "recordedAmount", pay.getAmount());
			if (b != null && !billsWithInvoice.contains(b.getId()) && service.getPay1InvoiceByBill(b) == null) {
				problems++;
				p.put("problems", (Integer) p.get("problems") + 1);
				Map<String, Object> r = row(b, phc, mapping, defaultBiller);
				r.put("datePaid", time.format(pay.getDateCreated()));
				r.put("status", "NOT SENT");
				r.put("amount", pay.getAmount());
				r.put("check", "NOT_FROM_PAY1");
				r.put("details", "Payment type \"Pay1\" was chosen by hand at the cashier; this bill was never sent to"
				        + " Pay1, so Pay1 will not settle it");
				rows.add(r);
			}
		}
		
		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("sentCount", sentCount);
		summary.put("sentAmount", sentAmount);
		summary.put("paidCount", paidCount);
		summary.put("paidAmount", paidAmount);
		summary.put("recordedCount", recordedCount);
		summary.put("recordedAmount", recordedAmount);
		summary.put("difference", paidAmount.subtract(recordedAmount));
		summary.put("pendingAmount", pendingAmount);
		summary.put("statusCounts", statusCounts);
		summary.put("problems", problems);
		
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("from", day(from, zone));
		out.put("to", day(plusDays(to, -1, zone), zone));
		out.put("timeZone", zone.getID());
		out.put("scope", scope == null ? null : scope.getName());
		out.put("scopeUuid", scope == null ? null : scope.getUuid());
		out.put("summary", summary);
		out.put("byPhc", new ArrayList<Object>(byPhc.values()));
		out.put("byMethod", new ArrayList<Object>(byMethod.values()));
		out.put("rows", rows);
		out.put("truncated", invoices.size() >= MAX_ROWS);
		return out;
	}
	
	private static Map<String, Object> row(Bill b, Location phc, Pay1Mapping mapping, String defaultBiller) {
		Patient pt = b == null ? null : b.getPatient();
		Map<String, Object> r = new LinkedHashMap<>();
		r.put("phc", phc == null ? null : phc.getName());
		r.put("billerId", StringUtils.defaultIfBlank(mapping.billerFor(phc), defaultBiller));
		r.put("bill", b == null ? null : b.getUuid());
		r.put("receiptNumber", b == null ? null : b.getReceiptNumber());
		r.put("patient", pt == null || pt.getPersonName() == null ? null : pt.getPersonName().getFullName());
		r.put("patientId", Pay1BillBuilder.medihealthId(pt));
		r.put("phone", StringUtils.trimToNull(Pay1BillBuilder.phone(pt)));
		r.put("billStatus", b == null ? null : String.valueOf(b.getStatus()));
		BigDecimal rec = recordedPay1(b);
		r.put("recorded", rec.signum() > 0 ? rec : null);
		return r;
	}
	
	private static Map<String, Object> phcTotals(Map<String, Map<String, Object>> byPhc, Location phc, Pay1Mapping mapping,
	        String defaultBiller) {
		String key = phc == null ? "" : phc.getUuid();
		return byPhc.computeIfAbsent(key, k -> {
			Map<String, Object> t = new LinkedHashMap<>();
			t.put("phc", phc == null ? "No PHC" : phc.getName());
			t.put("billerId", StringUtils.defaultIfBlank(mapping.billerFor(phc), defaultBiller));
			t.put("sentCount", 0);
			t.put("sentAmount", BigDecimal.ZERO);
			t.put("paidCount", 0);
			t.put("paidAmount", BigDecimal.ZERO);
			t.put("recordedCount", 0);
			t.put("recordedAmount", BigDecimal.ZERO);
			t.put("problems", 0);
			return t;
		});
	}
	
	private static Map<String, Object> totals(String nameKey, String name) {
		Map<String, Object> t = new LinkedHashMap<>();
		t.put(nameKey, name);
		t.put("count", 0);
		t.put("amount", BigDecimal.ZERO);
		return t;
	}
	
	private static void add(Map<String, Object> t, String countKey, String amountKey, BigDecimal amount) {
		t.put(countKey, (Integer) t.getOrDefault(countKey, 0) + 1);
		t.put(amountKey, ((BigDecimal) t.getOrDefault(amountKey, BigDecimal.ZERO)).add(amount));
	}
	
	static String plain(BigDecimal v) {
		return Pay1BillBuilder.plain(v);
	}
	
	/** The rows as CSV (Excel-friendly: UTF-8 BOM, quoted, no formula injection). */
	@SuppressWarnings("unchecked")
	public static String csv(Map<String, Object> report) {
		StringBuilder sb = new StringBuilder("﻿");
		Map<String, Object> s = (Map<String, Object>) report.get("summary");
		line(sb, "Pay1 reconciliation", report.get("from") + " to " + report.get("to") + " (" + report.get("timeZone") + ")",
		    report.get("scope") == null ? "All PHCs" : (String) report.get("scope"));
		line(sb, "Paid on Pay1 (NGN)", s.get("paidAmount"), s.get("paidCount") + " bills");
		line(sb, "Pay1 payments on MediHealth bills (NGN)", s.get("recordedAmount"), s.get("recordedCount") + " payments");
		line(sb, "Difference (NGN)", s.get("difference"), "");
		line(sb, "Bills to check", s.get("problems"), "");
		sb.append("\r\n");
		Object[] head = new Object[COLUMNS.length];
		for (int c = 0; c < COLUMNS.length; c++) {
			head[c] = COLUMNS[c][1];
		}
		line(sb, head);
		for (Map<String, Object> r : (List<Map<String, Object>>) report.get("rows")) {
			Object[] cells = new Object[COLUMNS.length];
			for (int c = 0; c < COLUMNS.length; c++) {
				cells[c] = r.get(COLUMNS[c][0]);
			}
			line(sb, cells);
		}
		return sb.toString();
	}
	
	private static void line(StringBuilder sb, Object... cells) {
		for (int c = 0; c < cells.length; c++) {
			if (c > 0) {
				sb.append(',');
			}
			sb.append(cell(cells[c]));
		}
		sb.append("\r\n");
	}
	
	static String cell(Object v) {
		if (v == null) {
			return "";
		}
		if (v instanceof BigDecimal) {
			return plain((BigDecimal) v);
		}
		String s = String.valueOf(v);
		if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) {
			s = "'" + s; // a spreadsheet must not run it as a formula
		}
		return "\"" + s.replace("\"", "\"\"") + "\"";
	}
}
