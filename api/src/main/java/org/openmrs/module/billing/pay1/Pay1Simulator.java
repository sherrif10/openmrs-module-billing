package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.context.Context;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MediHealth: Pay1 TEST MODE (for QA). When the global property billing.pay1.testMode is true,
 * every Pay1 call is answered here instead of by Pay1One, in the same shape as Pay1's answers, and
 * an administrator can make a simulated patient pay, a reversal or a wrong amount from the Pay1
 * page. The rest of MediHealth (sending, notices, checks, the bill becoming PAID, the pharmacy
 * screen) runs exactly as with the real Pay1. Nothing reaches Pay1 while it is on. Bills are held
 * in memory (a restart forgets them; they then look unpaid).
 */
public final class Pay1Simulator {
	
	public static final String TEST_MODE = "billing.pay1.testMode";
	
	private static final Map<String, Map<String, Object>> BILLS = new ConcurrentHashMap<>();
	
	private Pay1Simulator() {
	}
	
	public static boolean isOn() {
		return "true".equalsIgnoreCase(StringUtils.trim(Context.getAdministrationService().getGlobalProperty(TEST_MODE)));
	}
	
	/** The answer Pay1 would give to this call. */
	static Pay1Client.Result answer(String method, String path, Object jsonBody) {
		Pay1Client.Result r = new Pay1Client.Result();
		Map<?, ?> body = jsonBody instanceof Map ? (Map<?, ?>) jsonBody : new LinkedHashMap<>();
		if (path.endsWith("/departments/fetch")) {
			return ok(r, 200, "Departments retrieved (test mode)", list("departmentName", "PHARMACY"));
		}
		if (path.endsWith("/services/fetch")) {
			return ok(r, 200, "Services retrieved (test mode)", list("serviceName", "DRUG"));
		}
		if (path.endsWith("/emr/initialize/txn/new")) {
			String inv = str(body.get("invoiceID"));
			if (inv == null || !(body.get("lines") instanceof List)) {
				return fail(r, 422, "invoiceID and lines are required");
			}
			Map<String, Object> bill = BILLS.get(inv);
			if (bill != null) {
				return ok(r, 200, "Transaction already initialized", summary(bill));
			}
			bill = new LinkedHashMap<>();
			bill.put("reference", "TEST" + RandomStringUtils.randomAlphanumeric(12).toUpperCase());
			bill.put("invoiceID", inv);
			bill.put("customerID", body.get("customerID"));
			bill.put("channelName", body.get("channelName"));
			bill.put("status", "PENDING");
			bill.put("totalAmount", body.get("totalAmount"));
			bill.put("paymentMethod", body.get("channelName"));
			bill.put("paymentReference", null);
			bill.put("currency", "NGN");
			bill.put("createdAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
			bill.put("billerID", body.get("billerID"));
			BILLS.put(inv, bill);
			return ok(r, 201, "Transaction initialized (test mode)", summary(bill));
		}
		if (path.endsWith("/emr/initialize/txn/validate")) {
			Map<String, Object> bill = find(str(body.get("reference")));
			if (bill == null) {
				return fail(r, 404, "Transaction not found");
			}
			// Pay1 (18 Dec 2026): answers carry the BillerID and the MRN (customerID)
			return ok(r, 200, "Transaction retrieved successfully", new LinkedHashMap<>(bill));
		}
		return fail(r, 404, "Resource not found");
	}
	
	/**
	 * A simulated patient action on Pay1: "pay", "reverse", "wrongAmount" (paid, but NGN 1),
	 * "otherBiller" or "otherPatient" (paid, but the answer names another facility / patient). Returns
	 * the bill as Pay1 holds it, or null when Pay1 (simulated) does not know the invoice.
	 */
	public static Map<String, Object> simulate(String invoiceId, String action) {
		Map<String, Object> bill = find(invoiceId);
		if (bill == null) {
			return null;
		}
		String paymentRef = "PAY-TEST-" + RandomStringUtils.randomAlphanumeric(8).toUpperCase();
		if ("reverse".equals(action)) {
			bill.put("status", "REVERSED");
		} else if ("otherBiller".equals(action) || "otherPatient".equals(action)) {
			// paid, but Pay1's answer names another facility / another patient
			bill.put("status", "COMPLETED");
			bill.put("paymentMethod", "CARD");
			bill.put("paymentReference", paymentRef);
			bill.put("otherBiller".equals(action) ? "billerID" : "customerID",
			    "otherBiller".equals(action) ? "OTHER-BILLER-TEST" : "OTHER-MRN-TEST");
		} else if ("wrongAmount".equals(action)) {
			bill.put("status", "COMPLETED");
			bill.put("totalAmount", new BigDecimal("1.00"));
			bill.put("paymentMethod", "TRANSFER");
			bill.put("paymentReference", paymentRef);
		} else {
			bill.put("status", "COMPLETED");
			bill.put("paymentMethod", "CARD");
			bill.put("paymentReference", paymentRef);
		}
		return new LinkedHashMap<>(bill);
	}
	
	private static Map<String, Object> find(String ref) {
		if (ref == null) {
			return null;
		}
		Map<String, Object> bill = BILLS.get(ref);
		if (bill != null) {
			return bill;
		}
		for (Map<String, Object> b : BILLS.values()) {
			if (ref.equals(b.get("reference"))) {
				return b;
			}
		}
		return null;
	}
	
	private static Map<String, Object> summary(Map<String, Object> bill) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("reference", bill.get("reference"));
		m.put("invoiceID", bill.get("invoiceID"));
		m.put("status", bill.get("status"));
		return m;
	}
	
	private static Object list(String key, String value) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put(key, value);
		return java.util.Collections.singletonList(m);
	}
	
	private static Pay1Client.Result ok(Pay1Client.Result r, int status, String message, Object data) {
		r.httpStatus = status;
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("success", true);
		body.put("message", message);
		body.put("data", data);
		r.body = body;
		return r;
	}
	
	private static Pay1Client.Result fail(Pay1Client.Result r, int status, String message) {
		r.httpStatus = status;
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("success", false);
		body.put("message", message);
		r.body = body;
		r.error = Pay1Client.explainStatus(status, message);
		return r;
	}
	
	private static String str(Object o) {
		return o == null ? null : StringUtils.trimToNull(String.valueOf(o));
	}
}
