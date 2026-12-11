package org.openmrs.module.billing.pay1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.math.BigDecimal;
import java.util.Date;

/**
 * Pay1 terminal flow (2026-12-10): which bills may go to Pay1, when a failed send is retried, how a
 * problem is named for the screens, and what a lab test costs on its bill.
 */
public class Pay1TerminalFlowTest {
	
	private static final long MINUTE = 60 * 1000L;
	
	@Test
	public void onlyAnUnpaidBillThatIsNotVoidedGoesToPay1() {
		assertNotNull(Pay1Sender.refusal(null));
		assertNull(Pay1Sender.refusal(bill(BillStatus.PENDING)));
		assertEquals("The bill is already paid", Pay1Sender.refusal(bill(BillStatus.PAID)));
		assertNotNull(Pay1Sender.refusal(bill(BillStatus.ADJUSTED)));
		assertNotNull(Pay1Sender.refusal(bill(BillStatus.EXEMPTED)));
		Bill voided = bill(BillStatus.PENDING);
		voided.setVoided(true);
		assertEquals("The bill was voided", Pay1Sender.refusal(voided));
	}
	
	@Test
	public void failedSendsAreRetriedAfter1_2_5_15_30MinutesThenLeftToStaff() {
		Date now = new Date();
		assertFalse(Pay1Sender.dueForRetry(failed(1, now.getTime() - 30 * 1000L), now));
		assertTrue(Pay1Sender.dueForRetry(failed(1, now.getTime() - MINUTE - 1000), now));
		assertFalse(Pay1Sender.dueForRetry(failed(2, now.getTime() - 90 * 1000L), now));
		assertTrue(Pay1Sender.dueForRetry(failed(2, now.getTime() - 2 * MINUTE), now));
		assertFalse(Pay1Sender.dueForRetry(failed(3, now.getTime() - 4 * MINUTE), now));
		assertTrue(Pay1Sender.dueForRetry(failed(4, now.getTime() - 15 * MINUTE), now));
		assertFalse(Pay1Sender.dueForRetry(failed(5, now.getTime() - 29 * MINUTE), now));
		assertTrue(Pay1Sender.dueForRetry(failed(5, now.getTime() - 30 * MINUTE), now));
		assertFalse(Pay1Sender.dueForRetry(failed(Pay1Sender.MAX_ATTEMPTS, now.getTime() - 600 * MINUTE), now));
		// never saved since it was created: the creation time counts
		Pay1Invoice fresh = new Pay1Invoice();
		fresh.setAttempts(1);
		fresh.setDateCreated(new Date(now.getTime() - 2 * MINUTE));
		assertTrue(Pay1Sender.dueForRetry(fresh, now));
	}
	
	@Test
	public void problemsAreNamedSoScreensCanWordThemPlainly() {
		assertNull(Pay1Status.problemKind(null, "x"));
		assertNull(Pay1Status.problemKind(Pay1InvoiceStatus.PENDING, null));
		assertEquals("NOT_SENT", Pay1Status.problemKind(Pay1InvoiceStatus.FAILED, "HTTP 500"));
		assertEquals("EXPIRED", Pay1Status.problemKind(Pay1InvoiceStatus.EXPIRED, null));
		assertEquals("REVERSED", Pay1Status.problemKind(Pay1InvoiceStatus.REVERSED, "reversed"));
		assertEquals("AMOUNT_MISMATCH", Pay1Status.problemKind(Pay1InvoiceStatus.PENDING,
		    Pay1Checker.AMOUNT_MISMATCH + "NGN 2000 but the bill sent was NGN 2400: not marked paid, check it"));
		assertEquals("CHECK_FAILED",
		    Pay1Status.problemKind(Pay1InvoiceStatus.PENDING, Pay1Checker.CHECK_FAILED + "timeout"));
		assertEquals("PAID_WITH_PROBLEM",
		    Pay1Status.problemKind(Pay1InvoiceStatus.COMPLETED, "possible double payment, check it"));
		assertEquals("OTHER", Pay1Status.problemKind(Pay1InvoiceStatus.PENDING, "something else"));
	}
	
	@Test
	public void aLabTestCostsItsChargeableLinesOnly() {
		Order test = order(5);
		Bill b = bill(BillStatus.PENDING);
		b.addLineItem(line(test, "1000", 1, BillStatus.PENDING, false));
		assertEquals(0, new BigDecimal("1000").compareTo(Pay1LabGate.amountFor(b, test)));
		
		Bill other = bill(BillStatus.PENDING);
		other.addLineItem(line(order(6), "1000", 1, BillStatus.PENDING, false));
		assertNull(Pay1LabGate.amountFor(other, test)); // another test's line
		
		Bill free = bill(BillStatus.PENDING);
		free.addLineItem(line(test, "0", 1, BillStatus.PENDING, false));
		assertNull(Pay1LabGate.amountFor(free, test)); // nothing to pay
		
		Bill exempted = bill(BillStatus.PENDING);
		exempted.addLineItem(line(test, "1000", 1, BillStatus.EXEMPTED, false));
		assertNull(Pay1LabGate.amountFor(exempted, test));
		
		Bill voidedLine = bill(BillStatus.PENDING);
		voidedLine.addLineItem(line(test, "1000", 1, BillStatus.PENDING, true));
		assertNull(Pay1LabGate.amountFor(voidedLine, test));
	}
	
	@Test
	public void moneyReadsLikeAPriceList() {
		assertEquals("1,000", Pay1LabGate.money(new BigDecimal("1000")));
		assertEquals("1,000", Pay1LabGate.money(new BigDecimal("1000.00")));
		assertEquals("1,500.50", Pay1LabGate.money(new BigDecimal("1500.5")));
		assertEquals("0", Pay1LabGate.money(null));
	}
	
	private static Bill bill(BillStatus status) {
		Bill b = new Bill();
		b.setStatus(status);
		b.setVoided(false);
		return b;
	}
	
	private static Order order(int id) {
		Order o = new TestOrder();
		o.setOrderId(id);
		return o;
	}
	
	private static BillLineItem line(Order order, String price, int quantity, BillStatus status, boolean voided) {
		BillLineItem line = new BillLineItem();
		line.setOrder(order);
		line.setPrice(new BigDecimal(price));
		line.setQuantity(quantity);
		line.setPaymentStatus(status);
		line.setVoided(voided);
		return line;
	}
	
	private static Pay1Invoice failed(int attempts, long lastTry) {
		Pay1Invoice i = new Pay1Invoice();
		i.setStatus(Pay1InvoiceStatus.FAILED);
		i.setAttempts(attempts);
		i.setDateCreated(new Date(lastTry - 3600 * 1000L));
		i.setDateChanged(new Date(lastTry));
		return i;
	}
	
	@Test
	public void theNotPaidMessageSaysHowManyTestsTheBillCovers() {
		Bill bill = new Bill();
		bill.setStatus(BillStatus.PENDING);
		assertEquals(0, Pay1LabGate.testsOn(bill));
		bill.addLineItem(labLine(1, 1000, false, BillStatus.PENDING));
		assertEquals(1, Pay1LabGate.testsOn(bill));
		bill.addLineItem(labLine(2, 600, false, BillStatus.PENDING));
		bill.addLineItem(labLine(2, 600, false, BillStatus.PENDING)); // same test twice counts once
		bill.addLineItem(labLine(3, 2000, true, BillStatus.PENDING)); // taken off
		bill.addLineItem(labLine(4, 500, false, BillStatus.EXEMPTED)); // nothing to pay
		assertEquals(2, Pay1LabGate.testsOn(bill));
	}
	
	@Test
	public void aRejectedOrStoppedTestIsFlaggedOnTheBill() {
		assertNull(Pay1Status.stopped(null));
		TestOrder test = new TestOrder();
		assertNull(Pay1Status.stopped(test));
		test.setFulfillerStatus(Order.FulfillerStatus.DECLINED);
		assertEquals("REJECTED", Pay1Status.stopped(test));
		
		TestOrder done = new TestOrder();
		done.setFulfillerStatus(Order.FulfillerStatus.COMPLETED);
		setDateStopped(done);
		assertNull("finished tests are not flagged", Pay1Status.stopped(done));
		TestOrder stopped = new TestOrder();
		setDateStopped(stopped);
		assertEquals("STOPPED", Pay1Status.stopped(stopped));
		TestOrder voided = new TestOrder();
		voided.setVoided(true);
		assertEquals("VOIDED", Pay1Status.stopped(voided));
		
		org.openmrs.DrugOrder drug = new org.openmrs.DrugOrder();
		setDateStopped(drug);
		assertNull("drugs end when dispensed", Pay1Status.stopped(drug));
	}
	
	private static void setDateStopped(Order order) {
		try {
			java.lang.reflect.Field f = Order.class.getDeclaredField("dateStopped");
			f.setAccessible(true);
			f.set(order, new Date());
		}
		catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
	
	private static BillLineItem labLine(int orderId, int price, boolean voided, BillStatus status) {
		TestOrder order = new TestOrder();
		order.setOrderId(orderId);
		BillLineItem line = new BillLineItem();
		line.setOrder(order);
		line.setPrice(new BigDecimal(price));
		line.setQuantity(1);
		line.setVoided(voided);
		line.setPaymentStatus(status);
		return line;
	}
	
	@Test
	public void aBillThatChangedAfterItWentToPay1SaysWhatToCollectOrRefund() {
		assertNull(Pay1Status.changedSinceSent(new BigDecimal("1600"), new BigDecimal("1600.00")));
		assertNull(Pay1Status.changedSinceSent(null, new BigDecimal("1600")));
		assertEquals(
		    "The bill changed after it went to Pay1: Pay1 holds NGN 1,000, the bill is now NGN 1,600. "
		            + "The patient pays NGN 1,000 on Pay1 and the other NGN 600 at the cashier.",
		    Pay1Status.changedSinceSent(new BigDecimal("1000"), new BigDecimal("1600")));
		assertEquals(
		    "The bill changed after it went to Pay1: Pay1 holds NGN 3,600, the bill is now NGN 1,600. "
		            + "If the patient pays on Pay1, refund NGN 2,000.",
		    Pay1Status.changedSinceSent(new BigDecimal("3600"), new BigDecimal("1600")));
		
		assertNull(Pay1Status.changedAfterPaid(new BigDecimal("1600.00"), new BigDecimal("1600")));
		assertEquals(
		    "Paid on Pay1 NGN 1,000, but the bill is NGN 1,600 in MediHealth (it changed after it went to "
		            + "Pay1): collect the other NGN 600 at the cashier before the rest is done.",
		    Pay1Status.changedAfterPaid(new BigDecimal("1000"), new BigDecimal("1600")));
		assertEquals(
		    "Paid on Pay1 NGN 3,600, but the bill is NGN 1,600 in MediHealth (it changed after it went to "
		            + "Pay1): refund NGN 2,000.",
		    Pay1Status.changedAfterPaid(new BigDecimal("3600"), new BigDecimal("1600")));
	}
}
