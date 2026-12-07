package org.openmrs.module.billing.pay1;

import org.openmrs.MedicationDispense;
import org.openmrs.User;
import org.openmrs.annotation.Handler;
import org.openmrs.api.APIException;
import org.openmrs.api.handler.SaveHandler;

import java.util.Date;

/** Applies {@link Pay1DispenseGate}: no drugs handed over on a Pay1 visit before the payment. */
@Handler(supports = MedicationDispense.class)
public class Pay1DispenseSaveHandler implements SaveHandler<MedicationDispense> {
	
	@Override
	public void handle(MedicationDispense dispense, User creator, Date dateCreated, String other) {
		String refusal = Pay1DispenseGate.refusal(dispense);
		if (refusal != null) {
			throw new APIException(refusal);
		}
	}
}
