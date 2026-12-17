package org.openmrs.module.billing.advice;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.Concept;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.TestOrder;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;

/**
 * Pay1, client flow diagram (17 Dec 2026): when a drug can be billed as the doctor signs it, and
 * which open bill it may join.
 */
public class DrugBillsAtSigningTest {
	
	private static Concept unit(String uuid) {
		Concept c = new Concept();
		c.setUuid(uuid);
		return c;
	}
	
	@Test
	public void onByDefault() {
		assertTrue(DrugBillsAtSigning.enabled(null));
		assertTrue(DrugBillsAtSigning.enabled(""));
		assertTrue(DrugBillsAtSigning.enabled("true"));
		assertFalse(DrugBillsAtSigning.enabled(" FALSE "));
	}
	
	@Test
	public void billedOnlyWhenTheAmountIsCertain() {
		Concept tablet = unit("tablet"), sachet = unit("sachet");
		// prescribed in the unit the price is per, a whole number
		assertTrue(DrugBillsAtSigning.billable(tablet, unit("tablet"), 30.0));
		assertTrue(DrugBillsAtSigning.billable(sachet, sachet, 1.0));
		// other unit (30 tablets but price per sachet): only the pharmacy knows how many sachets
		assertFalse(DrugBillsAtSigning.billable(sachet, tablet, 30.0));
		// no quantity, no unit, no price unit, part of a unit, out of range
		assertFalse(DrugBillsAtSigning.billable(tablet, tablet, null));
		assertFalse(DrugBillsAtSigning.billable(tablet, null, 30.0));
		assertFalse(DrugBillsAtSigning.billable(null, tablet, 30.0));
		assertFalse(DrugBillsAtSigning.billable(tablet, tablet, 1.5));
		assertFalse(DrugBillsAtSigning.billable(tablet, tablet, 0.0));
		assertFalse(DrugBillsAtSigning.billable(tablet, tablet, 10000.0));
	}
	
	private static DrugOrder drugIn(Encounter e) {
		DrugOrder o = new DrugOrder();
		o.setEncounter(e);
		return o;
	}
	
	private static Bill billWith(org.openmrs.Order... orders) {
		Bill bill = new Bill();
		for (org.openmrs.Order o : orders) {
			BillLineItem line = new BillLineItem();
			line.setOrder(o);
			bill.addLineItem(line);
		}
		return bill;
	}
	
	@Test
	public void joinsOnlyABillOfDrugsOfTheSamePrescription() {
		Encounter rx = new Encounter(1), other = new Encounter(2);
		assertTrue(DrugBillsAtSigning.onlyDrugsOf(billWith(drugIn(rx), drugIn(rx)), rx));
		assertFalse(DrugBillsAtSigning.onlyDrugsOf(billWith(drugIn(rx), drugIn(other)), rx));
		TestOrder test = new TestOrder();
		test.setEncounter(rx);
		assertFalse(DrugBillsAtSigning.onlyDrugsOf(billWith(drugIn(rx), test), rx));
		assertFalse(DrugBillsAtSigning.onlyDrugsOf(billWith(), rx));
		// a voided line does not count
		Bill withVoided = billWith(drugIn(rx));
		BillLineItem gone = new BillLineItem();
		gone.setOrder(drugIn(other));
		gone.setVoided(true);
		withVoided.addLineItem(gone);
		assertTrue(DrugBillsAtSigning.onlyDrugsOf(withVoided, rx));
	}
}
