package org.openmrs.module.billing.pay1;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.GlobalProperty;
import org.openmrs.Location;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-12-17): "Pay1 only (no cash)" per PHC. The client does not allow cash: at a PHC
 * switched to Pay1 only, every new visit is a Pay1 visit (another payment method is refused, a
 * visit started without one gets Pay1), the payment-method lists offer only Pay1, and the cashier
 * cannot record cash, a transfer or a hand-made "Pay1" payment: only Pay1's own confirmation marks
 * a bill paid there. A PHC can only be switched on when its bills can reach Pay1 (it has a Biller
 * ID). Visits that were open (not Pay1) when the PHC was switched keep the old rules, so they can
 * finish.
 * <p>
 * Kept in global property {@value #GP} as JSON {PHC location uuid: switched-on time (ISO, UTC)}.
 */
public final class Pay1OnlyPhcs {
	
	public static final String GP = "billing.pay1.pay1OnlyPhcs";
	
	static final String GET_GLOBAL_PROPERTIES = "Get Global Properties";
	
	static final String GET_VISITS = "Get Visits";
	
	public static final String VISIT_REFUSED = "{phc} takes payment through Pay1 only (no cash). Choose Pay1 as the "
	        + "payment method: the patient pays each bill at the Pay1 terminal.";
	
	public static final String PAYMENT_REFUSED = "{phc} takes payment through Pay1 only (no cash), so no cash or other "
	        + "payment can be recorded here. The patient pays this bill at the Pay1 terminal, and MediHealth marks it paid "
	        + "by itself when Pay1 confirms the payment.";
	
	public static final String NOT_ON_PAY1 = "{phc} takes payment through Pay1 only (no cash), but this bill was made "
	        + "when the patient had no Pay1 visit open, so it cannot go to Pay1. Void it, start the patient's visit "
	        + "(payment method Pay1) and make the bill again.";
	
	/**
	 * Message codes of the payment refusals (their plain text is in the omod's messages.properties).
	 */
	public static final String CODE_PAYMENT_REFUSED = "billing.pay1.pay1Only";
	
	public static final String CODE_NOT_ON_PAY1 = "billing.pay1.pay1OnlyNoVisit";
	
	public static final String CODE_HAND_MADE_PAY1 = "billing.pay1.handMadePay1";
	
	public static final String HAND_MADE_PAY1 = "A Pay1 payment is recorded by MediHealth itself when Pay1 confirms it, "
	        + "not by hand. If the patient has paid at the Pay1 terminal, press \"Check payment now\" on the pharmacy or "
	        + "lab screen.";
	
	public static final String NO_BILLER = "{phc} has no Pay1 Biller ID, so it cannot be Pay1 only: its bills could "
	        + "not reach Pay1 and patients there could not pay at all. Fill in its Biller ID first.";
	
	private static final ObjectMapper JSON = new ObjectMapper();
	
	/** Set while Pay1's own confirmation records a payment (Pay1Checker). */
	private static final ThreadLocal<Boolean> RECORDING_PAY1 = new ThreadLocal<>();
	
	private Pay1OnlyPhcs() {
	}
	
	// ---- settings
	
	/** {PHC uuid: switched-on time}; read with the settings privilege so any user's save can ask. */
	public static Map<String, String> load() {
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			return read(Context.getAdministrationService().getGlobalProperty(GP));
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
	}
	
	public static void save(Map<String, String> phcs) {
		String value;
		try {
			value = JSON.writeValueAsString(phcs == null ? new LinkedHashMap<String, String>() : phcs);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		AdministrationService as = Context.getAdministrationService();
		GlobalProperty gp = as.getGlobalPropertyObject(GP);
		if (gp == null) {
			gp = new GlobalProperty(GP, null,
			        "MediHealth Pay1: PHCs that take payment through Pay1 only, no cash (JSON: location uuid -> since, UTC)");
		}
		gp.setPropertyValue(value);
		as.saveGlobalProperty(gp);
	}
	
	static Map<String, String> read(String json) {
		Map<String, String> out = new LinkedHashMap<>();
		if (StringUtils.isBlank(json)) {
			return out;
		}
		try {
			Map<String, String> parsed = JSON.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
			for (Map.Entry<String, String> e : parsed.entrySet()) {
				if (StringUtils.isNotBlank(e.getKey()) && parse(e.getValue()) != null) {
					out.put(e.getKey().trim(), e.getValue().trim());
				}
			}
		}
		catch (IOException e) {
			// a hand-edited, broken value: no PHC is Pay1 only rather than break visits and billing
		}
		return out;
	}
	
	static Date parse(String iso) {
		if (StringUtils.isBlank(iso)) {
			return null;
		}
		try {
			return Date.from(Instant.parse(iso.trim()));
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}
	
	/**
	 * The new setting after a save that ticks {@code on}: a PHC that stays on keeps its time, a newly
	 * ticked one starts now, an unticked one is dropped.
	 */
	public static Map<String, String> switched(Map<String, String> before, Collection<String> on, Date now) {
		Map<String, String> out = new LinkedHashMap<>();
		if (on != null) {
			for (String uuid : on) {
				if (StringUtils.isBlank(uuid)) {
					continue;
				}
				String u = uuid.trim();
				String kept = before == null ? null : before.get(u);
				out.put(u, parse(kept) != null ? kept : now.toInstant().toString());
			}
		}
		return out;
	}
	
	/** Since when this location's PHC (or a parent) is Pay1 only, or null. */
	public static Date since(Location location) {
		return location == null ? null : sinceIn(load(), location);
	}
	
	static Date sinceIn(Map<String, String> phcs, Location location) {
		for (Location l = location; l != null; l = l.getParentLocation()) {
			Date d = parse(phcs.get(l.getUuid()));
			if (d != null) {
				return d;
			}
		}
		return null;
	}
	
	static String named(String message, Location phc) {
		return message.replace("{phc}", phc != null && phc.getName() != null ? phc.getName() : "This PHC");
	}
	
	// ---- visits
	
	/** Why a visit at this PHC cannot get this payment method, or null (Pay1 is always fine). */
	public static String visitRefusal(Location phc, String paymentModeUuid) {
		if (Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(StringUtils.trimToNull(paymentModeUuid))) {
			return null;
		}
		return since(phc) == null ? null : named(VISIT_REFUSED, phc);
	}
	
	// ---- payments
	
	/** Runs Pay1's own recording of a payment (the only Pay1 payment allowed at a Pay1-only PHC). */
	public static void recordingPay1(Runnable r) {
		Boolean before = RECORDING_PAY1.get();
		RECORDING_PAY1.set(Boolean.TRUE);
		try {
			r.run();
		}
		finally {
			if (before == null) {
				RECORDING_PAY1.remove();
			} else {
				RECORDING_PAY1.set(before);
			}
		}
	}
	
	static boolean isRecordingPay1() {
		return Boolean.TRUE.equals(RECORDING_PAY1.get());
	}
	
	/** The payments this save adds (no id yet, not voided). */
	public static List<Payment> newPayments(Bill bill) {
		List<Payment> out = new ArrayList<>();
		if (bill != null && bill.getPayments() != null) {
			for (Payment p : bill.getPayments()) {
				if (p != null && p.getId() == null && !Boolean.TRUE.equals(p.getVoided())) {
					out.add(p);
				}
			}
		}
		return out;
	}
	
	/** The plain text of a refusal code, naming the PHC. */
	public static String text(String code, Location phc) {
		if (CODE_HAND_MADE_PAY1.equals(code)) {
			return HAND_MADE_PAY1;
		}
		if (CODE_NO_PAY1_VISIT.equals(code)) {
			return named(NO_PAY1_VISIT, phc);
		}
		if (CODE_NO_VISIT.equals(code)) {
			return named(NO_VISIT, phc);
		}
		return named(CODE_NOT_ON_PAY1.equals(code) ? NOT_ON_PAY1 : PAYMENT_REFUSED, phc);
	}
	
	/** Why this save's new payments must be refused (a message code, see {@link #text}), or null. */
	public static String paymentRefusal(Bill bill) {
		List<Payment> fresh = newPayments(bill);
		if (fresh.isEmpty()) {
			return null;
		}
		Map<String, String> phcs = load();
		if (phcs.isEmpty()) {
			return null; // no PHC is Pay1 only: nothing more to look up
		}
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		Context.addProxyPrivilege(GET_VISITS);
		try {
			Location phc = Pay1Status.phcOf(bill);
			Date since = phc == null ? null : sinceIn(phcs, phc);
			if (since == null) {
				return null;
			}
			List<String> modes = new ArrayList<>();
			for (Payment p : fresh) {
				modes.add(p.getInstanceType() != null ? p.getInstanceType().getUuid() : null);
			}
			org.openmrs.Visit visit = Pay1Visits.visitOf(bill);
			boolean pay1Visit = Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(Pay1Visits.paymentModeUuidOf(visit));
			// a visit open when the PHC was switched finishes under the old rules, even for later bills
			Date began = visit != null ? visit.getStartDatetime() : bill.getDateCreated();
			return refusal(phc, since, began, pay1Visit, modes, isRecordingPay1());
		}
		finally {
			Context.removeProxyPrivilege(GET_VISITS);
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
	}
	
	/**
	 * The rule itself, as a message code. {@code began} = when the bill's visit started (or, without a
	 * visit, when the bill was made; null = a new bill). A non-Pay1 visit (or bill) that began before
	 * the PHC was switched keeps the old rules.
	 */
	static String refusal(Location phc, Date since, Date began, boolean pay1Visit, List<String> newModeUuids,
	        boolean recordingPay1) {
		if (since == null || newModeUuids == null || newModeUuids.isEmpty()) {
			return null;
		}
		if (!pay1Visit && began != null && began.before(since)) {
			return null;
		}
		for (String mode : newModeUuids) {
			if (Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(mode)) {
				if (!recordingPay1) {
					return CODE_HAND_MADE_PAY1;
				}
			} else {
				return pay1Visit ? CODE_PAYMENT_REFUSED : CODE_NOT_ON_PAY1;
			}
		}
		return null;
	}
	
	// ---- new bills (2026-12-20)
	
	/**
	 * Global property: "false" lets bills be made at a Pay1-only PHC for a visit that was not started
	 * with Pay1 (default: refused).
	 */
	public static final String GP_BILLS_NEED_PAY1_VISIT = "billing.pay1.billsNeedPay1Visit";
	
	public static final String CODE_NO_PAY1_VISIT = "billing.pay1.noPay1Visit";
	
	public static final String CODE_NO_VISIT = "billing.pay1.noVisit";
	
	public static final String NO_PAY1_VISIT = "No bill can be made: {phc} takes payment through Pay1 only, and this "
	        + "patient's visit was not started with Pay1 as the payment method. End the visit, start a new one with "
	        + "Pay1, then make the bill.";
	
	public static final String NO_VISIT = "No bill can be made: {phc} takes payment through Pay1 only, and this patient "
	        + "has no visit open. Start a visit with Pay1 as the payment method, then make the bill.";
	
	/** Set while MediHealth itself bills an order it has already checked (the order billing advice). */
	private static final ThreadLocal<Boolean> CHECKED = new ThreadLocal<>();
	
	/** True unless the global property {@value #GP_BILLS_NEED_PAY1_VISIT} is "false". */
	public static boolean billsNeedPay1Visit() {
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			return !"false".equalsIgnoreCase(
			    StringUtils.trimToEmpty(Context.getAdministrationService().getGlobalProperty(GP_BILLS_NEED_PAY1_VISIT)));
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
	}
	
	/**
	 * Runs a bill save that was checked beforehand with
	 * {@link #billRefusal(Location, org.openmrs.Visit)}.
	 */
	public static <T> T checkedAlready(java.util.function.Supplier<T> save) {
		Boolean before = CHECKED.get();
		CHECKED.set(Boolean.TRUE);
		try {
			return save.get();
		}
		finally {
			if (before == null) {
				CHECKED.remove();
			} else {
				CHECKED.set(before);
			}
		}
	}
	
	/**
	 * Why a bill cannot be made at this PHC for this visit (a message code, see {@link #text}), or
	 * null. At a Pay1-only PHC every bill needs a visit that was started with Pay1.
	 */
	public static String billRefusal(Location phc, org.openmrs.Visit visit) {
		Map<String, String> phcs = load();
		if (phcs.isEmpty() || phc == null) {
			return null;
		}
		Date since = sinceIn(phcs, phc);
		if (since == null || !billsNeedPay1Visit()) {
			return null;
		}
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			return newBillRule(since, visit != null, visit != null && Pay1Visits.isPay1Visit(visit));
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
	}
	
	/** The rule itself: at a Pay1-only PHC (since != null) a bill needs an open Pay1 visit. */
	public static String newBillRule(Date since, boolean hasVisit, boolean pay1Visit) {
		if (since == null || pay1Visit) {
			return null;
		}
		return hasVisit ? CODE_NO_PAY1_VISIT : CODE_NO_VISIT;
	}
	
	/**
	 * Why this save must not make this new bill (a message code), or null. Existing bills, voided
	 * bills, adjustments of an existing bill and bills MediHealth already checked are never refused.
	 */
	public static String newBillRefusal(Bill bill) {
		if (bill == null || bill.getId() != null || Boolean.TRUE.equals(bill.getVoided()) || bill.getBillAdjusted() != null
		        || Boolean.TRUE.equals(CHECKED.get())) {
			return null;
		}
		if (load().isEmpty()) {
			return null;
		}
		Context.addProxyPrivilege(GET_VISITS);
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			return billRefusal(Pay1Status.phcOf(bill), Pay1Visits.visitOf(bill));
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
			Context.removeProxyPrivilege(GET_VISITS);
		}
	}
	
	// ---- payment-method lists
	
	/**
	 * The payment modes to offer in lists: only Pay1 for a user (not a superuser) logged in at a
	 * Pay1-only PHC, so Start visit and the cashier do not offer cash there.
	 */
	public static List<PaymentMode> offered(List<PaymentMode> modes) {
		if (modes == null || Context.getAuthenticatedUser() == null || Context.getAuthenticatedUser().isSuperUser()) {
			return modes;
		}
		return since(Context.getUserContext().getLocation()) == null ? modes : onlyPay1(modes);
	}
	
	static List<PaymentMode> onlyPay1(List<PaymentMode> modes) {
		List<PaymentMode> out = new ArrayList<>();
		for (PaymentMode m : modes) {
			if (m != null && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(m.getUuid())) {
				out.add(m);
			}
		}
		return out.isEmpty() ? modes : out;
	}
}
