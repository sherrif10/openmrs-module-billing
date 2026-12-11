package org.openmrs.module.billing.advice;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.User;
import org.openmrs.Visit;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.CashPoint;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.pay1.Pay1Sending;
import org.openmrs.module.billing.pay1.Pay1Visits;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;

/**
 * MediHealth (Pay1 gap H, 2026-12-11): the lab tests ordered together for a visit go on one bill,
 * so a patient paying with Pay1 pays once at the terminal instead of once per test.
 * <p>
 * Global property {@value #GP_ONE_BILL}: {@value #PAY1} (default) groups the tests of visits paid
 * with Pay1 only; {@value #ALL} groups the tests of every visit; {@value #OFF} keeps one bill per
 * test, as before.
 * <p>
 * A new test joins an unpaid lab bill of the same visit at the same cash point that Pay1 never
 * received and nobody paid anything on. On a Pay1 visit it joins only while the bill is young
 * enough that the automatic send (billing.pay1.sendDelayMinutes after the bill was made) cannot
 * pick it up in the meantime; a later test gets a bill of its own. A test rejected by the lab (or
 * stopped, or voided) before its bill reached Pay1 or was paid comes off the bill; a bill left with
 * nothing on it is voided. Pay1 cannot change a bill it holds, so a test rejected after that stays
 * on it.
 */
public final class LabBills {
	
	private static final Logger log = LoggerFactory.getLogger(LabBills.class);
	
	public static final String GP_ONE_BILL = "billing.labTestsOnOneBill";
	
	public static final String PAY1 = "pay1";
	
	public static final String ALL = "all";
	
	public static final String OFF = "off";
	
	/** Kept clear before the automatic send may take the bill, so a joining test never races it. */
	static final int SAFETY_SECONDS = 30;
	
	/** A bill "made" a little after now (clocks of the same server) still counts as young. */
	static final long CLOCK_SLACK_MS = 5000;
	
	static final String[] PRIVILEGES = { "View Cashier Bills", "Manage Cashier Bills", "Delete Cashier Bills",
	        "View Cashier Metadata", "Get Global Properties" };
	
	private LabBills() {
	}
	
	/**
	 * The grouping setting: {@value #PAY1} unless the global property says {@value #ALL} or
	 * {@value #OFF}.
	 */
	public static String mode() {
		return mode(Context.getAdministrationService().getGlobalProperty(GP_ONE_BILL));
	}
	
	static String mode(String value) {
		String v = StringUtils.lowerCase(StringUtils.trimToNull(value));
		return ALL.equals(v) || OFF.equals(v) ? v : PAY1;
	}
	
	/** True when the tests of a visit (paid with Pay1 or not) go on one bill under this setting. */
	static boolean groups(String mode, boolean pay1Visit) {
		return ALL.equals(mode) || (PAY1.equals(mode) && pay1Visit);
	}
	
	/**
	 * True when a new test may still join a bill made at {@code billCreated}. Bills of other visits are
	 * not sent by themselves, so they always may; a Pay1 bill only until {@link #SAFETY_SECONDS} before
	 * the automatic send could take it.
	 */
	static boolean mayJoin(boolean pay1Visit, Date billCreated, Date now, int delayMinutes) {
		if (!pay1Visit) {
			return true;
		}
		if (billCreated == null || now == null) {
			return false;
		}
		long window = (Math.max(0, delayMinutes) * 60L - SAFETY_SECONDS) * 1000L;
		long age = now.getTime() - billCreated.getTime();
		return window > 0 && age >= -CLOCK_SLACK_MS && age <= window;
	}
	
	/** The visit the order was placed in, or null. */
	static Visit visitOf(Order order) {
		return order == null || order.getEncounter() == null ? null : order.getEncounter().getVisit();
	}
	
	/**
	 * The open lab bill of the test's visit it should be added to, or null when it gets a bill of its
	 * own. Runs inside the order billing advice (billing privileges already added).
	 */
	static Bill openBillFor(TestOrder order, CashPoint cashPoint, Date now) {
		String mode = mode();
		Visit visit = visitOf(order);
		if (OFF.equals(mode) || cashPoint == null || order.getPatient() == null || visit == null || visit.getId() == null
		        || visit.getStartDatetime() == null) {
			return null;
		}
		boolean pay1 = Pay1Visits.isPay1Visit(visit);
		if (!groups(mode, pay1)) {
			return null;
		}
		int delay = Pay1Sending.load().getDelayMinutes();
		for (Bill bill : Context.getService(Pay1InvoiceService.class).getOpenBills(order.getPatient(), cashPoint,
		    visit.getStartDatetime())) {
			if (bill.getStatus() == BillStatus.PENDING && !hasPayment(bill) && onlyTestsOf(bill, visit)
			        && mayJoin(pay1, bill.getDateCreated(), now, delay)) {
				return bill;
			}
		}
		return null;
	}
	
	/** True when every line still on the bill (at least one) is a test ordered in this visit. */
	static boolean onlyTestsOf(Bill bill, Visit visit) {
		if (bill.getLineItems() == null || visit == null || visit.getId() == null) {
			return false;
		}
		boolean any = false;
		for (BillLineItem line : bill.getLineItems()) {
			if (line == null || Boolean.TRUE.equals(line.getVoided())) {
				continue;
			}
			Order o = line.getOrder() == null ? null : HibernateUtil.getRealObjectFromProxy(line.getOrder());
			Visit v = visitOf(o);
			if (!(o instanceof TestOrder) || v == null || !visit.getId().equals(v.getId())) {
				return false;
			}
			any = true;
		}
		return any;
	}
	
	static boolean hasPayment(Bill bill) {
		if (bill.getPayments() == null) {
			return false;
		}
		for (Payment p : bill.getPayments()) {
			if (p != null && !Boolean.TRUE.equals(p.getVoided())) {
				return true;
			}
		}
		return false;
	}
	
	/** True when the bill still has a line that is not voided. */
	static boolean hasLines(Bill bill) {
		if (bill.getLineItems() != null) {
			for (BillLineItem line : bill.getLineItems()) {
				if (line != null && !Boolean.TRUE.equals(line.getVoided())) {
					return true;
				}
			}
		}
		return false;
	}
	
	/**
	 * Takes a rejected or stopped test off its lab bills that Pay1 never received and nobody paid on
	 * (only where tests are grouped); a bill left empty is voided. Returns how many bills changed.
	 * Never throws: the lab's action must not fail because of billing.
	 */
	public static int dropTest(Order order, String reason) {
		for (String p : PRIVILEGES) {
			Context.addProxyPrivilege(p);
		}
		try {
			return dropTestNow(order, reason);
		}
		catch (RuntimeException e) {
			log.error("Could not take the stopped test off its bill: {}", e.getMessage(), e);
			return 0;
		}
		finally {
			for (String p : PRIVILEGES) {
				Context.removeProxyPrivilege(p);
			}
		}
	}
	
	private static int dropTestNow(Order order, String reason) {
		Order real = order == null ? null : HibernateUtil.getRealObjectFromProxy(order);
		if (!(real instanceof TestOrder) || real.getId() == null) {
			return 0;
		}
		Visit visit = visitOf(real);
		String mode = mode();
		if (visit == null || !groups(mode, Pay1Visits.isPay1Visit(visit))) {
			return 0;
		}
		Pay1InvoiceService pay1 = Context.getService(Pay1InvoiceService.class);
		BillService bills = Context.getService(BillService.class);
		String why = StringUtils.left(StringUtils.defaultIfBlank(reason, "Test stopped"), 255);
		int changed = 0;
		for (Bill bill : pay1.getBillsByOrder(real)) {
			if (Boolean.TRUE.equals(bill.getVoided()) || bill.getStatus() != BillStatus.PENDING || hasPayment(bill)
			        || pay1.getPay1InvoiceByBill(bill) != null || !onlyTestsOf(bill, visit)) {
				continue;
			}
			if (!voidLinesOf(bill, real, why, Context.getAuthenticatedUser(), new Date())) {
				continue;
			}
			if (hasLines(bill)) {
				bills.saveBill(bill);
			} else {
				bill.setVoided(true);
				bill.setVoidedBy(Context.getAuthenticatedUser());
				bill.setDateVoided(new Date());
				bill.setVoidReason(why);
				bills.voidBill(bill, why);
			}
			log.info("Lab test {} taken off unsent bill {} ({})", real.getUuid(), bill.getUuid(), why);
			changed++;
		}
		return changed;
	}
	
	/** Voids the bill's lines for the order; true when one changed. */
	static boolean voidLinesOf(Bill bill, Order order, String reason, User by, Date when) {
		boolean changed = false;
		if (bill.getLineItems() == null || order.getId() == null) {
			return false;
		}
		for (BillLineItem line : bill.getLineItems()) {
			if (line == null || Boolean.TRUE.equals(line.getVoided()) || line.getOrder() == null
			        || !order.getId().equals(line.getOrder().getId())) {
				continue;
			}
			line.setVoided(true);
			line.setVoidedBy(by);
			line.setDateVoided(when);
			line.setVoidReason(reason);
			changed = true;
		}
		return changed;
	}
}
