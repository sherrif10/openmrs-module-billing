package org.openmrs.module.billing.pay1;

import org.junit.Test;
import org.openmrs.Concept;
import org.openmrs.ConceptMap;
import org.openmrs.ConceptReferenceTerm;
import org.openmrs.Drug;
import org.openmrs.DrugOrder;
import org.openmrs.Location;
import org.openmrs.MedicationDispense;
import org.openmrs.Order;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pharmacy Pay1 notifications and the pay-before-dispense rule's status check. */
public class Pay1PaidNoticesTest {
	
	private static Concept status(String code) {
		Concept c = new Concept();
		ConceptReferenceTerm term = new ConceptReferenceTerm();
		term.setCode(code);
		ConceptMap map = new ConceptMap();
		map.setConceptReferenceTerm(term);
		map.setConcept(c);
		c.setConceptMappings(new java.util.HashSet<>(java.util.Collections.singleton(map)));
		return c;
	}
	
	private static DrugOrder drugOrder(String drugName, boolean dispensed) throws Exception {
		DrugOrder o = new DrugOrder();
		Drug d = new Drug();
		d.setName(drugName);
		o.setDrug(d);
		if (dispensed) {
			Field f = Order.class.getDeclaredField("fulfillerStatus");
			f.setAccessible(true);
			f.set(o, Order.FulfillerStatus.COMPLETED);
		}
		return o;
	}
	
	private static BillLineItem line(String serviceName, String price, int qty, Order order) {
		BillLineItem line = new BillLineItem();
		BillableService s = new BillableService();
		s.setName(serviceName);
		line.setBillableService(s);
		line.setPrice(new BigDecimal(price));
		line.setQuantity(qty);
		line.setOrder(order);
		line.setVoided(false);
		return line;
	}
	
	@Test
	public void onlyTheCompletedStatusCounts() {
		assertTrue(Pay1DispenseGate.isCompleted(status("completed")));
		assertTrue(Pay1DispenseGate.isCompleted(status("COMPLETED")));
		assertFalse(Pay1DispenseGate.isCompleted(status("declined")));
		assertFalse(Pay1DispenseGate.isCompleted(status("on-hold")));
		assertFalse(Pay1DispenseGate.isCompleted(new Concept()));
		assertFalse(Pay1DispenseGate.isCompleted(null));
	}
	
	@Test
	public void declinedAndEditedDispensesAreNeverBlocked() {
		MedicationDispense declined = new MedicationDispense();
		declined.setStatus(status("declined"));
		assertNull(Pay1DispenseGate.refusal(declined));
		MedicationDispense edit = new MedicationDispense();
		edit.setMedicationDispenseId(5);
		edit.setStatus(status("completed"));
		assertNull(Pay1DispenseGate.refusal(edit));
		MedicationDispense noOrder = new MedicationDispense();
		noOrder.setStatus(status("completed"));
		assertNull(Pay1DispenseGate.refusal(noOrder));
		assertNull(Pay1DispenseGate.refusal(null));
	}
	
	@Test
	public void theNoticeNamesThePrescribedDrugAndTheAmount() throws Exception {
		Bill b = new Bill();
		b.setUuid("bill-1");
		b.setReceiptNumber("0329-3");
		b.addLineItem(line("Vitamin C", "50", 48, drugOrder("Vitamin C Co 500mg", false)));
		b.addLineItem(line("Consultation", "200", 1, null));
		Pay1Invoice i = new Pay1Invoice();
		i.setInvoiceId("MH-0329-3");
		i.setStatus(Pay1InvoiceStatus.COMPLETED);
		i.setAmount(new BigDecimal("2600.00"));
		i.setDatePaid(new Date(0));
		Location phc = new Location(1);
		phc.setName("Odo Ona Elewe PHC");
		
		Map<String, Object> n = Pay1PaidNotices.notice(i, b, phc);
		assertEquals("MH-0329-3", n.get("invoiceId"));
		assertEquals("0329-3", n.get("receiptNumber"));
		assertEquals(new BigDecimal("2600.00"), n.get("amount"));
		assertEquals("Odo Ona Elewe PHC", n.get("location"));
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> items = (List<Map<String, Object>>) n.get("items");
		assertEquals(2, items.size());
		assertEquals("Vitamin C Co 500mg", items.get(0).get("name"));
		assertEquals(48, items.get(0).get("quantity"));
		assertEquals(0, new BigDecimal("2400").compareTo((BigDecimal) items.get(0).get("total")));
		assertEquals("Consultation", items.get(1).get("name"));
		assertEquals(false, n.get("dispensed"));
	}
	
	@Test
	public void dispensedOnceEveryOrderIsHandedOver() throws Exception {
		Bill b = new Bill();
		b.addLineItem(line("Vitamin C", "50", 1, drugOrder("Vitamin C Co 500mg", true)));
		Pay1Invoice i = new Pay1Invoice();
		assertEquals(true, Pay1PaidNotices.notice(i, b, null).get("dispensed"));
		b.addLineItem(line("Amoxil", "800", 1, drugOrder("Amoxicillin 500mg", false)));
		assertEquals(false, Pay1PaidNotices.notice(i, b, null).get("dispensed"));
	}
}
