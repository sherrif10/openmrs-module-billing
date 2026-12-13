package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.PersonAttribute;
import org.openmrs.User;
import org.openmrs.Visit;
import org.openmrs.VisitAttribute;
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
	
	@Override
	public void handle(Visit visit, User creator, Date dateCreated, String other) {
		if (visit == null || visit.getPatient() == null || !newPay1Method(visit)) {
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
