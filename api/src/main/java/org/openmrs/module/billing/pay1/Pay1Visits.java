package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Visit;
import org.openmrs.VisitAttribute;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.PaymentModeService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.PaymentMode;

import java.util.Date;

/**
 * MediHealth: Pay1 is one of the payment methods chosen when a visit is started (it is not the
 * default). The billing app's start-visit form stores the chosen billing payment mode in the visit
 * attribute "Payment Method"; only bills of visits paid with the "Pay1" payment mode go to Pay1
 * automatically (Pay1 bills cannot be cancelled, so cash, exempted or insured visits must never get
 * one).
 */
public class Pay1Visits {
	
	/**
	 * The "Pay1" billing payment mode, the same on every server (Liquibase
	 * medihealth.billing-pay1-002).
	 */
	public static final String PAY1_PAYMENT_MODE_UUID = "4f1c9d2e-7a3b-4e5f-9c1d-2b3a4c5d6e01";
	
	public static final String PAY1_PAYMENT_MODE_NAME = "Pay1";
	
	/** Global property: the visit attribute type holding the payment method (billing app default). */
	public static final String VISIT_PAYMENT_ATTRIBUTE = "billing.pay1.visitPaymentMethodAttributeType";
	
	static final String DEFAULT_VISIT_PAYMENT_ATTRIBUTE = "8553afa0-bdb9-4d3c-8a98-05fa9350aa85";
	
	public static String visitPaymentAttributeType() {
		return StringUtils.defaultIfBlank(Context.getAdministrationService().getGlobalProperty(VISIT_PAYMENT_ATTRIBUTE),
		    DEFAULT_VISIT_PAYMENT_ATTRIBUTE);
	}
	
	/**
	 * The visit of the bill's patient that was open when the bill was made, or null.
	 */
	public static Visit visitOf(Bill bill) {
		if (bill == null || bill.getPatient() == null) {
			return null;
		}
		Date at = bill.getDateCreated() != null ? bill.getDateCreated() : new Date();
		Visit found = null;
		for (Visit v : Context.getVisitService().getVisitsByPatient(bill.getPatient())) {
			if (Boolean.TRUE.equals(v.getVoided()) || v.getStartDatetime() == null || v.getStartDatetime().after(at)) {
				continue;
			}
			if (v.getStopDatetime() != null && v.getStopDatetime().before(at)) {
				continue;
			}
			if (found == null || v.getStartDatetime().after(found.getStartDatetime())) {
				found = v;
			}
		}
		return found;
	}
	
	/** The billing payment mode chosen for the bill's visit, or null. */
	public static PaymentMode paymentModeOf(Bill bill) {
		return paymentModeOf(visitOf(bill));
	}
	
	/** True when the visit's payment method is Pay1. */
	public static boolean isPay1Visit(Visit visit) {
		return PAY1_PAYMENT_MODE_UUID.equals(paymentModeUuidOf(visit));
	}
	
	/** The uuid of the payment mode chosen at Start visit, or null (no lookup). */
	public static String paymentModeUuidOf(Visit visit) {
		if (visit == null) {
			return null;
		}
		String type = visitPaymentAttributeType();
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && type.equals(a.getAttributeType().getUuid())) {
				return StringUtils.trimToNull(a.getValueReference());
			}
		}
		return null;
	}
	
	/** The billing payment mode chosen for the visit, or null. */
	public static PaymentMode paymentModeOf(Visit visit) {
		if (visit == null) {
			return null;
		}
		String type = visitPaymentAttributeType();
		for (VisitAttribute a : visit.getActiveAttributes()) {
			if (a.getAttributeType() != null && type.equals(a.getAttributeType().getUuid())) {
				String value = StringUtils.trimToNull(a.getValueReference());
				return value == null ? null : Context.getService(PaymentModeService.class).getPaymentModeByUuid(value);
			}
		}
		return null;
	}
	
	public static boolean isPay1Visit(Bill bill) {
		PaymentMode mode = paymentModeOf(bill);
		return mode != null && PAY1_PAYMENT_MODE_UUID.equals(mode.getUuid());
	}
}
