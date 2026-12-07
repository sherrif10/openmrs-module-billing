package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.ConceptMap;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.MedicationDispense;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.advice.PharmacyBilling;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;

import java.util.List;
import java.util.Map;

/**
 * MediHealth: on a visit paid with Pay1, drugs are handed over only after the patient has paid.
 * <p>
 * A new "completed" dispense of a priced drug on a Pay1 visit is refused until the drug's bill is
 * PAID (the Pay1 payment was confirmed). Drugs without a price, declined/on-hold dispenses, edits
 * of earlier dispenses and visits paid another way are never blocked. Global property
 * {@value #REQUIRE_PAYMENT} = false switches the rule off.
 */
public class Pay1DispenseGate {
	
	public static final String REQUIRE_PAYMENT = "billing.pay1.requirePaymentBeforeDispense";
	
	public static final String NOT_BILLED = "This is a Pay1 visit: create the Pay1 bill for %s (Pick Order) and wait "
	        + "for the payment before handing over the drugs.";
	
	public static final String NOT_PAID = "This is a Pay1 visit: bill %s for %s is not paid yet. Hand over the drugs "
	        + "only after the Pay1 payment is confirmed.";
	
	public static boolean enabled() {
		return !"false".equalsIgnoreCase(
		    StringUtils.trim(Context.getAdministrationService().getGlobalProperty(REQUIRE_PAYMENT, "true")));
	}
	
	/** The reason to refuse this dispense, or null when it may be saved. */
	public static String refusal(MedicationDispense dispense) {
		if (dispense == null || dispense.getMedicationDispenseId() != null || !isCompleted(dispense.getStatus())) {
			return null;
		}
		DrugOrder order = dispense.getDrugOrder();
		Encounter encounter = order == null ? null : order.getEncounter();
		if (encounter == null || !Pay1Visits.isPay1Visit(encounter.getVisit()) || !enabled()) {
			return null;
		}
		String drug = order.getDrug() != null ? order.getDrug().getName()
		        : order.getConcept() != null ? order.getConcept().getDisplayString() : "this drug";
		List<Map<String, Object>> lines = new PharmacyBilling().preview(encounter);
		for (Map<String, Object> line : lines) {
			if (!order.getUuid().equals(line.get("order"))) {
				continue;
			}
			if (!Boolean.TRUE.equals(line.get("priced"))) {
				return null; // nothing to pay for
			}
			String receipt = (String) line.get("billed");
			if (receipt == null) {
				return String.format(NOT_BILLED, drug);
			}
			Bill bill = Context.getService(BillService.class).getBillByReceiptNumber(receipt);
			return bill != null && bill.getStatus() == BillStatus.PAID ? null : String.format(NOT_PAID, receipt, drug);
		}
		return null;
	}
	
	/** True for the "completed" dispense status (the concept fhir2 maps to the FHIR code completed). */
	static boolean isCompleted(Concept status) {
		if (status == null) {
			return false;
		}
		for (ConceptMap m : status.getConceptMappings()) {
			if (m.getConceptReferenceTerm() != null
			        && "completed".equalsIgnoreCase(StringUtils.trim(m.getConceptReferenceTerm().getCode()))) {
				return true;
			}
		}
		return false;
	}
}
