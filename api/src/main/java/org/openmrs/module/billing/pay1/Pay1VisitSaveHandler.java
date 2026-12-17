package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.PersonAttribute;
import org.openmrs.User;
import org.openmrs.Visit;
import org.openmrs.VisitAttribute;
import org.openmrs.VisitAttributeType;
import org.openmrs.annotation.Handler;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.api.handler.SaveHandler;

import java.util.Date;

/**
 * MediHealth: a visit paid with Pay1 needs a phone number for the patient's Pay1 account (the
 * patient's own, or the next of kin's for children). A new Pay1 payment method on a visit is
 * refused without one, with a message the start-visit form shows; visits that already had it are
 * never blocked.
 */
@Handler(supports = Visit.class)
public class Pay1VisitSaveHandler implements SaveHandler<Visit> {
	
	public static final String NO_PHONE = "Pay1 needs a phone number for the patient's Pay1 account (the patient's own, "
	        + "or the next of kin's for a child). Add it to the patient's details, or choose another payment method.";
	
	public static final String NOT_SET_UP = "Pay1 is not set up at {phc} yet (it has no Pay1 Biller ID), so the patient "
	        + "could not pay at the terminal. Choose another payment method, or ask the administrator to finish the Pay1 set-up.";
	
	static final String GET_GLOBAL_PROPERTIES = "Get Global Properties";
	
	static final String GET_VISIT_ATTRIBUTE_TYPES = "Get Visit Attribute Types";
	
	@Override
	public void handle(Visit visit, User creator, Date dateCreated, String other) {
		if (visit == null || visit.getPatient() == null) {
			return;
		}
		pay1Only(visit);
		if (!newPay1Method(visit)) {
			return;
		}
		if (!hasPhone(visit.getPatient())) {
			throw new APIException(NO_PHONE);
		}
		String notSetUp = notSetUpAt(visit.getLocation());
		if (notSetUp != null) {
			throw new APIException(notSetUp);
		}
	}
	
	/**
	 * Gap F (2026-12-11): why Pay1 cannot be chosen at this PHC (no Pay1 Biller ID, so its bills could
	 * never reach the terminal), or null. Read with the privilege for settings only, so a records
	 * clerk's visit is never refused for lack of it.
	 */
	static String notSetUpAt(Location location) {
		Context.addProxyPrivilege(GET_GLOBAL_PROPERTIES);
		try {
			Pay1Mapping mapping = Pay1Mapping.load();
			if (mapping.billerToUse(location, Pay1Settings.load().getBillerId()) != null) {
				return null;
			}
		}
		finally {
			Context.removeProxyPrivilege(GET_GLOBAL_PROPERTIES);
		}
		return NOT_SET_UP.replace("{phc}", location != null ? location.getName() : "this PHC");
	}
	
	/**
	 * 2026-12-17, "Pay1 only (no cash)" ({@link Pay1OnlyPhcs}): at such a PHC a new visit without a
	 * payment method gets Pay1, and a payment method other than Pay1 given in this save is refused.
	 * Visits started before the PHC was switched keep theirs.
	 */
	static void pay1Only(Visit visit) {
		if (Boolean.TRUE.equals(visit.getVoided())) {
			return;
		}
		VisitAttribute method = paymentMethod(visit);
		if (method == null) {
			// a non-paying (exempted) visit is billed nothing, so it does not become a Pay1 visit
			if (visit.getVisitId() == null && !Pay1VisitFees.isNonPaying(visit)
			        && Pay1OnlyPhcs.since(visit.getLocation()) != null) {
				addPay1Method(visit);
			}
			return;
		}
		if (visit.getVisitId() != null && method.getVisitAttributeId() != null) {
			return; // not changed in this save
		}
		String refusal = Pay1OnlyPhcs.visitRefusal(visit.getLocation(), valueOf(method));
		if (refusal != null) {
			throw new APIException(refusal);
		}
	}
	
	static VisitAttribute paymentMethod(Visit visit) {
		String type = Pay1Visits.visitPaymentAttributeType();
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && type.equals(a.getAttributeType().getUuid())) {
				return a;
			}
		}
		return null;
	}
	
	static String valueOf(VisitAttribute a) {
		String ref = StringUtils.trimToNull(a.getValueReference());
		if (ref != null) {
			return ref;
		}
		try {
			Object v = a.getValue();
			return v == null ? null : StringUtils.trimToNull(String.valueOf(v));
		}
		catch (RuntimeException e) {
			return null;
		}
	}
	
	static void addPay1Method(Visit visit) {
		Context.addProxyPrivilege(GET_VISIT_ATTRIBUTE_TYPES);
		try {
			VisitAttributeType type = Context.getVisitService()
			        .getVisitAttributeTypeByUuid(Pay1Visits.visitPaymentAttributeType());
			if (type == null || Boolean.TRUE.equals(type.getRetired())) {
				return;
			}
			VisitAttribute a = new VisitAttribute();
			a.setAttributeType(type);
			a.setValueReferenceInternal(Pay1Visits.PAY1_PAYMENT_MODE_UUID);
			visit.addAttribute(a);
		}
		finally {
			Context.removeProxyPrivilege(GET_VISIT_ATTRIBUTE_TYPES);
		}
	}
	
	/**
	 * True when the visit gets the Pay1 payment method in this save (a new visit or a new attribute).
	 */
	static boolean newPay1Method(Visit visit) {
		String type = Pay1Visits.visitPaymentAttributeType();
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && type.equals(a.getAttributeType().getUuid())
			        && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(StringUtils.trimToNull(a.getValueReference()))
			        && (visit.getVisitId() == null || a.getVisitAttributeId() == null)) {
				return true;
			}
		}
		return false;
	}
	
	static boolean hasPhone(Patient patient) {
		for (String name : new String[] { Pay1BillBuilder.PHONE_ATTRIBUTE, Pay1BillBuilder.NEXT_OF_KIN_PHONE_ATTRIBUTE }) {
			PersonAttribute a = patient.getAttribute(name);
			if (a != null && StringUtils.isNotBlank(a.getValue()) && a.getValue().replaceAll("\\D", "").length() >= 7) {
				return true;
			}
		}
		return false;
	}
}
