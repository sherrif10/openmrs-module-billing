package org.openmrs.module.billing.advice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.Visit;

import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 2026-12-20: the lab makes the lab bill of a Pay1 visit ("Create Pay1 bill"), and at a Pay1-only
 * PHC no bill is made for a visit that was not started with Pay1.
 */
public class LabBillByLabTest {
	
	private static TestOrder test(int id, long activatedAgoMs, Order.FulfillerStatus status) {
		TestOrder o = new TestOrder();
		o.setOrderId(id);
		o.setAction(Order.Action.NEW);
		o.setDateActivated(new Date(System.currentTimeMillis() - activatedAgoMs));
		o.setFulfillerStatus(status);
		return o;
	}
	
	@Test
	public void theLabMakesTheBillUnlessSwitchedOff() {
		assertTrue(LabBillByLab.enabled(null));
		assertTrue(LabBillByLab.enabled(""));
		assertTrue(LabBillByLab.enabled("true"));
		assertFalse(LabBillByLab.enabled(" FALSE "));
	}
	
	@Test
	public void onlyTestsWaitingForTheLabCount() {
		assertTrue(LabBillByLab.waiting(test(1, 60000, null)));
		assertTrue(LabBillByLab.waiting(test(2, 60000, Order.FulfillerStatus.RECEIVED)));
		assertFalse(LabBillByLab.waiting(test(3, 60000, Order.FulfillerStatus.IN_PROGRESS)));
		assertFalse(LabBillByLab.waiting(test(4, 60000, Order.FulfillerStatus.DECLINED)));
		assertFalse(LabBillByLab.waiting(test(5, 60000, Order.FulfillerStatus.COMPLETED)));
		
		TestOrder voided = test(6, 60000, null);
		voided.setVoided(true);
		assertFalse(LabBillByLab.waiting(voided));
		
		TestOrder stop = test(7, 60000, null);
		stop.setAction(Order.Action.DISCONTINUE);
		assertFalse(LabBillByLab.waiting(stop));
		
		DrugOrder drug = new DrugOrder();
		drug.setAction(Order.Action.NEW);
		drug.setDateActivated(new Date(System.currentTimeMillis() - 60000));
		assertFalse(LabBillByLab.waiting(drug));
		assertFalse(LabBillByLab.waiting(null));
	}
	
	@Test
	public void theVisitsTestsAreListedOldestFirstAcrossEncounters() {
		Visit visit = new Visit(1);
		Encounter first = new Encounter(1);
		Encounter second = new Encounter(2);
		TestOrder older = test(10, 600000, null);
		TestOrder newer = test(11, 60000, null);
		TestOrder picked = test(12, 300000, Order.FulfillerStatus.IN_PROGRESS);
		first.setOrders(new LinkedHashSet<Order>(java.util.Arrays.<Order> asList(newer, picked)));
		second.setOrders(new LinkedHashSet<Order>(java.util.Collections.<Order> singletonList(older)));
		Encounter voided = new Encounter(3);
		voided.setVoided(true);
		voided.setOrders(new LinkedHashSet<Order>(java.util.Collections.<Order> singletonList(test(13, 1000, null))));
		visit.setEncounters(new LinkedHashSet<Encounter>(java.util.Arrays.asList(first, second, voided)));
		
		List<TestOrder> tests = LabBillByLab.testsOf(visit);
		assertEquals(2, tests.size());
		assertEquals(Integer.valueOf(10), tests.get(0).getOrderId());
		assertEquals(Integer.valueOf(11), tests.get(1).getOrderId());
		assertTrue(LabBillByLab.testsOf(null).isEmpty());
	}
}
