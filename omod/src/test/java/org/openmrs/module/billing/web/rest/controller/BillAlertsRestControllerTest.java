package org.openmrs.module.billing.web.rest.controller;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.openmrs.DrugOrder;
import org.openmrs.TestOrder;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;

/**
 * 2026-12-20: the kind of a new bill in the "new bill" note (Lab tests / Drugs / Fee or service).
 */
public class BillAlertsRestControllerTest {
	
	private static BillLineItem line(org.openmrs.Order order) {
		BillLineItem l = new BillLineItem();
		l.setOrder(order);
		return l;
	}
	
	@Test
	public void namesTheKindOfBill() {
		Bill lab = new Bill();
		lab.addLineItem(line(new TestOrder()));
		lab.addLineItem(line(new TestOrder()));
		assertEquals("lab", BillAlertsRestController.kindOf(lab));
		
		Bill drugs = new Bill();
		drugs.addLineItem(line(new DrugOrder()));
		assertEquals("drugs", BillAlertsRestController.kindOf(drugs));
		
		Bill fee = new Bill();
		fee.addLineItem(line(null));
		assertEquals("other", BillAlertsRestController.kindOf(fee));
		
		Bill mixed = new Bill();
		mixed.addLineItem(line(new TestOrder()));
		mixed.addLineItem(line(new DrugOrder()));
		assertEquals("other", BillAlertsRestController.kindOf(mixed));
		
		Bill voidedDrug = new Bill();
		voidedDrug.addLineItem(line(new TestOrder()));
		BillLineItem v = line(new DrugOrder());
		v.setVoided(true);
		voidedDrug.addLineItem(v);
		assertEquals("lab", BillAlertsRestController.kindOf(voidedDrug));
	}
}
