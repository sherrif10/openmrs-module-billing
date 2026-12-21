package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.TestOrder;
import org.openmrs.Visit;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;

import java.math.BigDecimal;
import java.text.DecimalFormat;

/**
 * MediHealth (terminal flow, 2026-12-10): on a visit paid with Pay1, a lab test starts (is picked,
 * fulfiller status IN_PROGRESS) only after its bill is paid, as drugs are handed over only after
 * payment ({@link Pay1DispenseGate}).
 * <p>
 * A test with nothing to pay (no price, exempted) and visits paid another way are never blocked; a
 * bill paid any way (Pay1 or the cashier) unblocks it. Rejecting a test is never blocked. Global
 * property {@value #REQUIRE_PAYMENT} = false switches the rule off. 2026-12-11 (gap H): the visit's
 * tests share one bill, so the message says how many tests the amount covers.
 */
public final class Pay1LabGate {
	
	public static final String REQUIRE_PAYMENT = "billing.pay1.requirePaymentBeforeLab";
	
	static final String NOT_PAID = "Not paid yet: %s is on Pay1 bill %s (NGN %s%s). The patient pays it at the "
	        + "Pay1 terminal or with the Pay1 app; start the test when it shows Paid.";
	
	static final String NOT_BILLED = "Not billed yet: %s has no bill. Press \"Create Pay1 bill\" under the patient's "
	        + "tests (it shows each test's price and the total), let the patient pay at the Pay1 terminal, then start "
	        + "the test when it shows Paid.";
	
	/** True when a bill (any state but voided) holds the test: exempted or replaced ones count. */
	static boolean onAnyBill(Order order) {
		return !Context.getService(Pay1InvoiceService.class).getBillsByOrder(order).isEmpty();
	}
	
	private Pay1LabGate() {
	}
	
	public static boolean enabled() {
		return !"false".equalsIgnoreCase(
		    StringUtils.trim(Context.getAdministrationService().getGlobalProperty(REQUIRE_PAYMENT, "true")));
	}
	
	/** The reason to refuse starting this test, or null when it may start. */
	public static String refusal(Order order) {
		Order real = order == null ? null : HibernateUtil.getRealObjectFromProxy(order);
		if (!(real instanceof TestOrder)) {
			return null;
		}
		Encounter encounter = real.getEncounter();
		Visit visit = encounter == null ? null : encounter.getVisit();
		if (!Pay1Visits.isPay1Visit(visit) || !enabled()) {
			return null;
		}
		Bill unpaid = null;
		for (Bill b : Context.getService(Pay1InvoiceService.class).getBillsByOrder(real)) {
			if (b.getStatus() == BillStatus.CANCELLED || b.getStatus() == BillStatus.ADJUSTED
			        || amountFor(b, real) == null) {
				continue; // replaced, cancelled, or nothing to pay for this test on it
			}
			if (b.getStatus() == BillStatus.PAID || b.getStatus() == BillStatus.EXEMPTED) {
				return null;
			}
			if (unpaid == null) {
				unpaid = b;
			}
		}
		if (unpaid == null) {
			// 20 Dec 2026: the lab makes the bill itself; a test with a price on no bill is not paid either
			if (org.openmrs.module.billing.advice.LabBillByLab.enabled()
			        && org.openmrs.module.billing.advice.LabBillByLab.priced(real) && !onAnyBill(real)) {
				String name = real.getConcept() != null ? real.getConcept().getDisplayString() : "This test";
				return String.format(NOT_BILLED, name);
			}
			return null;
		}
		String test = real.getConcept() != null ? real.getConcept().getDisplayString() : "This test";
		int tests = testsOn(unpaid);
		return String.format(NOT_PAID, test, Pay1BillBuilder.invoiceId(unpaid), money(unpaid.getTotal()),
		    tests > 1 ? " for " + tests + " tests" : "");
	}
	
	/** How many different tests are charged on the bill (lines not voided or exempted). */
	static int testsOn(Bill bill) {
		java.util.Set<Integer> orders = new java.util.HashSet<>();
		if (bill.getLineItems() != null) {
			for (BillLineItem line : bill.getLineItems()) {
				if (line == null || Boolean.TRUE.equals(line.getVoided()) || line.getOrder() == null
				        || line.getPaymentStatus() == BillStatus.EXEMPTED) {
					continue;
				}
				Order o = HibernateUtil.getRealObjectFromProxy(line.getOrder());
				if (o instanceof TestOrder && o.getId() != null) {
					orders.add(o.getId());
				}
			}
		}
		return orders.size();
	}
	
	/**
	 * What the order costs on this bill (price x quantity of its lines that are not voided or
	 * exempted), or null when nothing.
	 */
	static BigDecimal amountFor(Bill bill, Order order) {
		BigDecimal sum = BigDecimal.ZERO;
		if (bill.getLineItems() == null || order.getId() == null) {
			return null;
		}
		for (BillLineItem line : bill.getLineItems()) {
			if (Boolean.TRUE.equals(line.getVoided()) || line.getOrder() == null
			        || !order.getId().equals(line.getOrder().getId()) || line.getPaymentStatus() == BillStatus.EXEMPTED) {
				continue;
			}
			BigDecimal price = line.getPrice() == null ? BigDecimal.ZERO : line.getPrice();
			sum = sum.add(price.multiply(BigDecimal.valueOf(line.getQuantity() == null ? 0 : line.getQuantity())));
		}
		return sum.signum() > 0 ? sum : null;
	}
	
	/** 1000 -> "1,000"; 1500.5 -> "1,500.50". */
	static String money(BigDecimal amount) {
		BigDecimal a = amount == null ? BigDecimal.ZERO : amount;
		return new DecimalFormat(a.stripTrailingZeros().scale() <= 0 ? "#,##0" : "#,##0.00").format(a);
	}
}
