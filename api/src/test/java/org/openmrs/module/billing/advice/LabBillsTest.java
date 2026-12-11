package org.openmrs.module.billing.advice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.User;
import org.openmrs.Visit;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Payment;

import java.math.BigDecimal;
import java.util.Date;
import java.util.HashSet;

/**
 * Pay1 gap H (2026-12-11): which lab bill a new test joins, and how a rejected test leaves it.
 */
public class LabBillsTest {
	
	private static final long SECOND = 1000L;
	
	@Test
	public void theSettingDefaultsToPay1VisitsOnly() {
		assertEquals(LabBills.PAY1, LabBills.mode(null));
		assertEquals(LabBills.PAY1, LabBills.mode(""));
		assertEquals(LabBills.PAY1, LabBills.mode("nonsense"));
		assertEquals(LabBills.ALL, LabBills.mode(" ALL "));
		assertEquals(LabBills.OFF, LabBills.mode("off"));
		
		assertTrue(LabBills.groups(LabBills.PAY1, true));
		assertFalse(LabBills.groups(LabBills.PAY1, false));
		assertTrue(LabBills.groups(LabBills.ALL, false));
		assertFalse(LabBills.groups(LabBills.OFF, true));
	}
	
	@Test
	public void aTestJoinsAPay1BillOnlyWhileTheAutomaticSendCannotTakeIt() {
		Date now = new Date();
		// send delay 2 minutes: joining stops 30 s before the send could start
		assertTrue(LabBills.mayJoin(true, ago(now, 0), now, 2));
		assertTrue(LabBills.mayJoin(true, ago(now, 89), now, 2));
		assertTrue(LabBills.mayJoin(true, ago(now, 90), now, 2));
		assertFalse(LabBills.mayJoin(true, ago(now, 91), now, 2));
		assertFalse(LabBills.mayJoin(true, ago(now, 600), now, 2));
		// a longer delay gives a longer window
		assertTrue(LabBills.mayJoin(true, ago(now, 260), now, 5));
		// no delay: every test gets its own bill (the send may take a bill at once)
		assertFalse(LabBills.mayJoin(true, now, now, 0));
		assertFalse(LabBills.mayJoin(true, null, now, 2));
		// bills of other visits are never sent by themselves
		assertTrue(LabBills.mayJoin(false, ago(now, 3600), now, 2));
	}
	
	@Test
	public void onlyABillOfThisVisitsTestsIsJoined() {
		Visit visit = visit(1);
		Bill bill = bill(line(test(10, visit), 1000));
		assertTrue(LabBills.onlyTestsOf(bill, visit));
		
		assertFalse("another visit", LabBills.onlyTestsOf(bill(line(test(11, visit(2)), 600)), visit));
		assertFalse("a drug on it",
		    LabBills.onlyTestsOf(bill(line(test(12, visit), 600), line(drug(13, visit), 50)), visit));
		assertFalse("a line with no order", LabBills.onlyTestsOf(bill(line(null, 600)), visit));
		
		BillLineItem gone = line(test(14, visit), 600);
		gone.setVoided(true);
		assertFalse("nothing left on it", LabBills.onlyTestsOf(bill(gone), visit));
		BillLineItem goneDrug = line(drug(15, visit), 50);
		goneDrug.setVoided(true);
		assertTrue("voided lines do not count", LabBills.onlyTestsOf(bill(line(test(16, visit), 600), goneDrug), visit));
	}
	
	@Test
	public void aBillSomebodyPaidOnIsNeverJoinedOrChanged() {
		Bill bill = bill(line(test(10, visit(1)), 1000));
		assertFalse(LabBills.hasPayment(bill));
		Payment voided = new Payment();
		voided.setVoided(true);
		bill.setPayments(new HashSet<Payment>());
		bill.getPayments().add(voided);
		assertFalse(LabBills.hasPayment(bill));
		Payment paid = new Payment();
		paid.setVoided(false);
		bill.getPayments().add(paid);
		assertTrue(LabBills.hasPayment(bill));
	}
	
	@Test
	public void aRejectedTestLeavesTheBillAndTheTotalDrops() {
		Visit visit = visit(1);
		TestOrder rbs = test(10, visit);
		TestOrder rdt = test(11, visit);
		Bill bill = bill(line(rbs, 1000), line(rdt, 600));
		assertEquals(0, new BigDecimal(1600).compareTo(bill.getTotal()));
		
		User by = new User(1);
		Date when = new Date();
		assertTrue(LabBills.voidLinesOf(bill, rdt, "Rejected by the lab", by, when));
		BillLineItem line = bill.getLineItems().get(1);
		assertTrue(line.getVoided());
		assertSame(by, line.getVoidedBy());
		assertEquals(when, line.getDateVoided());
		assertEquals("Rejected by the lab", line.getVoidReason());
		assertEquals(0, new BigDecimal(1000).compareTo(bill.getTotal()));
		assertTrue(LabBills.hasLines(bill));
		
		assertFalse("already off", LabBills.voidLinesOf(bill, rdt, "again", by, when));
		assertTrue(LabBills.voidLinesOf(bill, rbs, "Rejected by the lab", by, when));
		assertFalse("nothing left: the bill is voided", LabBills.hasLines(bill));
	}
	
	@Test
	public void theLabsRejectAndStoppingATestAreNoticed() {
		TestOrder test = test(10, visit(1));
		assertSame(test, LabTestStoppedAdvice.stoppedOrder("updateOrderFulfillerStatus",
		    new Object[] { test, Order.FulfillerStatus.DECLINED, "haemolysed" }));
		assertNull(LabTestStoppedAdvice.stoppedOrder("updateOrderFulfillerStatus",
		    new Object[] { test, Order.FulfillerStatus.IN_PROGRESS, null }));
		assertNull(LabTestStoppedAdvice.stoppedOrder("updateOrderFulfillerStatus",
		    new Object[] { test, Order.FulfillerStatus.COMPLETED, null }));
		assertSame(test, LabTestStoppedAdvice.stoppedOrder("discontinueOrder", new Object[] { test, "x" }));
		assertSame(test, LabTestStoppedAdvice.stoppedOrder("voidOrder", new Object[] { test, "x" }));
		
		TestOrder stop = test(20, visit(1));
		stop.setAction(Order.Action.DISCONTINUE);
		stop.setPreviousOrder(test);
		assertSame(test, LabTestStoppedAdvice.stoppedOrder("saveOrder", new Object[] { stop, null }));
		TestOrder fresh = test(21, visit(1));
		fresh.setAction(Order.Action.NEW);
		assertNull(LabTestStoppedAdvice.stoppedOrder("saveOrder", new Object[] { fresh, null }));
		assertNull(LabTestStoppedAdvice.stoppedOrder("getOrder", new Object[] { test }));
		assertNull(LabTestStoppedAdvice.stoppedOrder("voidOrder", new Object[0]));
		
		assertEquals("Rejected by the lab", LabTestStoppedAdvice.reasonFor("updateOrderFulfillerStatus"));
		assertEquals("Test order voided", LabTestStoppedAdvice.reasonFor("voidOrder"));
		assertEquals("Test stopped", LabTestStoppedAdvice.reasonFor("discontinueOrder"));
	}
	
	private static Date ago(Date now, int seconds) {
		return new Date(now.getTime() - seconds * SECOND);
	}
	
	static Visit visit(int id) {
		Visit v = new Visit(id);
		v.setStartDatetime(new Date(System.currentTimeMillis() - 3600 * SECOND));
		return v;
	}
	
	static TestOrder test(int id, Visit visit) {
		TestOrder o = new TestOrder();
		o.setOrderId(id);
		o.setEncounter(encounter(visit));
		return o;
	}
	
	static DrugOrder drug(int id, Visit visit) {
		DrugOrder o = new DrugOrder();
		o.setOrderId(id);
		o.setEncounter(encounter(visit));
		return o;
	}
	
	private static Encounter encounter(Visit visit) {
		Encounter e = new Encounter();
		e.setVisit(visit);
		return e;
	}
	
	static BillLineItem line(Order order, int price) {
		BillLineItem line = new BillLineItem();
		line.setOrder(order);
		line.setPrice(new BigDecimal(price));
		line.setQuantity(1);
		line.setPaymentStatus(BillStatus.PENDING);
		line.setVoided(false);
		return line;
	}
	
	static Bill bill(BillLineItem... lines) {
		Bill bill = new Bill();
		bill.setStatus(BillStatus.PENDING);
		for (BillLineItem line : lines) {
			line.setLineItemOrder(bill.getLineItems() == null ? 0 : bill.getLineItems().size());
			bill.addLineItem(line);
		}
		return bill;
	}
}
