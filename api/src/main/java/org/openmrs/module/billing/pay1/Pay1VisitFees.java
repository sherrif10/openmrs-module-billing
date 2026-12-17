package org.openmrs.module.billing.pay1;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.GlobalProperty;
import org.openmrs.Location;
import org.openmrs.Provider;
import org.openmrs.Visit;
import org.openmrs.VisitAttribute;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.BillableServiceService;
import org.openmrs.module.billing.api.CashPointService;
import org.openmrs.module.billing.api.base.PagingInfo;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.CashPoint;
import org.openmrs.module.billing.api.model.CashierItemPrice;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MediHealth (2026-12-17), PHC patient flow: at Records a NEW patient pays the registration fee and
 * a RETURNING patient pays the revisit fee, through Pay1, before vital signs. The fee bill of a
 * Pay1 visit is made from the patient chart ("Create Pay1 bill") and sent to Pay1 at once, so the
 * patient can go straight to the terminal. Which fee is decided here: a patient with no earlier
 * visit is new. A walk-in lab patient (registered at the laboratory) pays no registration fee, only
 * the lab test fee, and a non-paying (exempted) visit pays nothing.
 * <p>
 * The two billable services are kept in global property {@value #GP} as JSON {"registration":
 * service uuid, "revisit": service uuid}.
 */
public final class Pay1VisitFees {
	
	public static final String GP = "billing.pay1.visitFees";
	
	public static final String REGISTRATION = "registration";
	
	public static final String REVISIT = "revisit";
	
	/** Visit attribute "Is Walk-In" (laboratory walk-in registration). */
	static final String WALK_IN_ATTRIBUTE = "d83cbc55-2e85-4e36-8b5f-c8ca0c5c1c18";
	
	/** MediHealth module: the visit types of laboratory walk-ins. */
	static final String WALK_IN_VISIT_TYPES = "medihealth.walkInLab.visitTypes";
	
	/** Visit attribute "Patient Type" of the billing app's Start visit form (Paying / Non paying). */
	static final String PATIENT_TYPE_ATTRIBUTE = "fbc0702d-b4c9-4968-be63-af8ad3ad6239";
	
	/** Its "Paying" value. */
	static final String PAYING = "44b34972-6630-4e5a-a9f6-a6eb0f109650";
	
	private static final ObjectMapper JSON = new ObjectMapper();
	
	private Pay1VisitFees() {
	}
	
	// ---- settings
	
	public static Map<String, String> load() {
		Context.addProxyPrivilege(Pay1OnlyPhcs.GET_GLOBAL_PROPERTIES);
		try {
			return read(Context.getAdministrationService().getGlobalProperty(GP));
		}
		finally {
			Context.removeProxyPrivilege(Pay1OnlyPhcs.GET_GLOBAL_PROPERTIES);
		}
	}
	
	static Map<String, String> read(String json) {
		Map<String, String> out = new LinkedHashMap<>();
		if (StringUtils.isBlank(json)) {
			return out;
		}
		try {
			Map<String, String> m = JSON.readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
			for (String k : new String[] { REGISTRATION, REVISIT }) {
				if (StringUtils.isNotBlank(m.get(k))) {
					out.put(k, m.get(k).trim());
				}
			}
		}
		catch (IOException e) {
			// broken by hand: no fees set rather than break the patient chart
		}
		return out;
	}
	
	public static void save(String registrationService, String revisitService) {
		Map<String, String> m = new LinkedHashMap<>();
		if (StringUtils.isNotBlank(registrationService)) {
			m.put(REGISTRATION, registrationService.trim());
		}
		if (StringUtils.isNotBlank(revisitService)) {
			m.put(REVISIT, revisitService.trim());
		}
		String value;
		try {
			value = JSON.writeValueAsString(m);
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		AdministrationService as = Context.getAdministrationService();
		GlobalProperty gp = as.getGlobalPropertyObject(GP);
		if (gp == null) {
			gp = new GlobalProperty(GP, null,
			        "MediHealth Pay1: billable services of the registration fee (new patient) and the revisit fee (returning patient), JSON");
		}
		gp.setPropertyValue(value);
		as.saveGlobalProperty(gp);
	}
	
	// ---- which fee
	
	/**
	 * A laboratory walk-in: the "Is Walk-In" attribute, a walk-in visit type, or "walk-in" in the
	 * type's name.
	 */
	public static boolean isWalkIn(Visit visit) {
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && WALK_IN_ATTRIBUTE.equals(a.getAttributeType().getUuid())
			        && "true".equalsIgnoreCase(StringUtils.trim(a.getValueReference()))) {
				return true;
			}
		}
		if (visit.getVisitType() == null) {
			return false;
		}
		String name = StringUtils.defaultString(visit.getVisitType().getName()).toLowerCase(Locale.ROOT);
		if (name.contains("walk-in") || name.contains("walk in") || name.contains("walkin")) {
			return true;
		}
		String types = Context.getAdministrationService().getGlobalProperty(WALK_IN_VISIT_TYPES);
		for (String t : StringUtils.defaultString(types).split("[,;\\s]+")) {
			if (StringUtils.isNotBlank(t) && (t.equalsIgnoreCase(visit.getVisitType().getUuid())
			        || t.equalsIgnoreCase(visit.getVisitType().getName()))) {
				return true;
			}
		}
		return false;
	}
	
	/** "Non paying" chosen at Start visit (the billing app bills nothing for such a visit). */
	public static boolean isNonPaying(Visit visit) {
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && PATIENT_TYPE_ATTRIBUTE.equals(a.getAttributeType().getUuid())) {
				String v = StringUtils.trimToNull(a.getValueReference());
				return v != null && !PAYING.equals(v);
			}
		}
		return false;
	}
	
	/** {@link #REGISTRATION} when the patient has no earlier visit, else {@link #REVISIT}. */
	public static String kindOf(Visit visit) {
		for (Visit other : Context.getVisitService().getVisitsByPatient(visit.getPatient(), true, false)) {
			if (other.equals(visit) || Boolean.TRUE.equals(other.getVoided()) || other.getStartDatetime() == null) {
				continue;
			}
			if (visit.getStartDatetime() == null || other.getStartDatetime().before(visit.getStartDatetime())) {
				return REVISIT;
			}
		}
		return REGISTRATION;
	}
	
	/** Why this visit pays no registration or revisit fee, or null when it does. */
	public static String notDue(Visit visit) {
		if (!Pay1Visits.isPay1Visit(visit)) {
			return "NOT_PAY1";
		}
		if (isWalkIn(visit)) {
			return "WALK_IN";
		}
		if (isNonPaying(visit)) {
			return "NON_PAYING";
		}
		return null;
	}
	
	/** The visit's registration or revisit fee bill (not voided), or null. */
	public static Bill feeBill(Visit visit, Map<String, String> fees) {
		if (fees.isEmpty()) {
			return null;
		}
		for (Bill b : Context.getService(BillService.class).getBillsByPatientUuid(visit.getPatient().getUuid(),
		    new PagingInfo(1, 50))) {
			if (Boolean.TRUE.equals(b.getVoided()) || b.getLineItems() == null) {
				continue;
			}
			boolean fee = false;
			for (BillLineItem line : b.getLineItems()) {
				if (!Boolean.TRUE.equals(line.getVoided()) && line.getBillableService() != null
				        && fees.containsValue(line.getBillableService().getUuid())) {
					fee = true;
				}
			}
			Visit of = fee ? Pay1Visits.visitOf(b) : null;
			if (of != null && of.getId() != null && of.getId().equals(visit.getId())) {
				return b;
			}
		}
		return null;
	}
	
	/** The price to bill: the Pay1 price if the service has one, else its first price above NGN 0. */
	static CashierItemPrice priceOf(BillableService service) {
		CashierItemPrice first = null;
		if (service.getServicePrices() != null) {
			for (CashierItemPrice p : service.getServicePrices()) {
				if (p == null || Boolean.TRUE.equals(p.getRetired()) || p.getPrice() == null) {
					continue;
				}
				if (p.getPaymentMode() != null && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(p.getPaymentMode().getUuid())) {
					return p;
				}
				if (first == null && p.getPrice().compareTo(BigDecimal.ZERO) > 0) {
					first = p;
				}
			}
		}
		return first;
	}
	
	/** The fee due at this visit: {kind, service, serviceName, price} (service null when not set). */
	public static Map<String, Object> due(Visit visit, Map<String, String> fees) {
		Map<String, Object> out = new LinkedHashMap<>();
		String kind = kindOf(visit);
		out.put("kind", kind);
		BillableService service = StringUtils.isBlank(fees.get(kind)) ? null
		        : Context.getService(BillableServiceService.class).getBillableServiceByUuid(fees.get(kind));
		out.put("service", service != null ? service.getUuid() : null);
		out.put("serviceName", service != null ? service.getName() : null);
		CashierItemPrice price = service != null ? priceOf(service) : null;
		out.put("price", price != null ? price.getPrice() : null);
		return out;
	}
	
	/** Makes the visit's fee bill (once) and returns it; the caller sends it to Pay1. */
	public static Bill create(Visit visit) {
		String why = notDue(visit);
		if (why != null) {
			throw new IllegalArgumentException("NOT_PAY1".equals(why) ? "This visit is not paid through Pay1"
			        : "WALK_IN".equals(why) ? "A walk-in lab patient pays only the lab test fee"
			                : "This visit is non-paying: nothing to bill");
		}
		Map<String, String> fees = load();
		Bill existing = feeBill(visit, fees);
		if (existing != null) {
			return existing;
		}
		String kind = kindOf(visit);
		String label = REGISTRATION.equals(kind) ? "registration fee" : "revisit fee";
		BillableService service = StringUtils.isBlank(fees.get(kind)) ? null
		        : Context.getService(BillableServiceService.class).getBillableServiceByUuid(fees.get(kind));
		if (service == null) {
			throw new IllegalStateException("The " + label
			        + " is not set up: choose its service in Administration > Pay1 (MediHealth) > Registration and revisit fees");
		}
		CashierItemPrice price = priceOf(service);
		if (price == null) {
			throw new IllegalStateException(service.getName() + " has no price: give it one in Billing > Services");
		}
		List<Provider> providers = new ArrayList<>(
		        Context.getProviderService().getProvidersByPerson(Context.getAuthenticatedUser().getPerson()));
		if (providers.isEmpty()) {
			throw new IllegalStateException("Your user account is not a provider, so it cannot create bills");
		}
		CashPoint cashPoint = cashPointAt(visit.getLocation());
		if (cashPoint == null) {
			throw new IllegalStateException("No cash point at " + visit.getLocation().getName());
		}
		Bill bill = new Bill();
		bill.setPatient(visit.getPatient());
		bill.setCashier(providers.get(0));
		bill.setCashPoint(cashPoint);
		bill.setStatus(BillStatus.PENDING);
		BillLineItem line = new BillLineItem();
		line.setBillableService(service);
		line.setItemPrice(price);
		line.setPrice(price.getPrice());
		line.setPriceName(StringUtils.defaultIfBlank(price.getName(), service.getName()));
		line.setQuantity(1);
		line.setPaymentStatus(BillStatus.PENDING);
		line.setLineItemOrder(0);
		bill.addLineItem(line);
		return Context.getService(BillService.class).saveBill(bill);
	}
	
	/** The visit PHC's Records cash point, else any of its cash points (walking up to the PHC). */
	static CashPoint cashPointAt(Location location) {
		List<CashPoint> all = Context.getService(CashPointService.class).getAllCashPoints(false);
		for (Location l = location; l != null; l = l.getParentLocation()) {
			CashPoint any = null;
			for (CashPoint cp : all) {
				if (cp.getLocation() == null || !cp.getLocation().getLocationId().equals(l.getLocationId())) {
					continue;
				}
				if (StringUtils.containsIgnoreCase(cp.getName(), "records")) {
					return cp;
				}
				if (any == null) {
					any = cp;
				}
			}
			if (any != null) {
				return any;
			}
		}
		return null;
	}
}
