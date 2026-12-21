package org.openmrs.module.billing.advice;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.Location;
import org.openmrs.Order;
import org.openmrs.Provider;
import org.openmrs.TestOrder;
import org.openmrs.Visit;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.BillableServiceService;
import org.openmrs.module.billing.api.ItemPriceService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.BillableServiceStatus;
import org.openmrs.module.billing.api.model.CashPoint;
import org.openmrs.module.billing.api.model.CashierItemPrice;
import org.openmrs.module.billing.api.model.ExemptionType;
import org.openmrs.module.billing.api.search.BillableServiceSearch;
import org.openmrs.module.billing.pay1.Pay1OnlyPhcs;
import org.openmrs.module.billing.pay1.Pay1Privileges;
import org.openmrs.module.billing.pay1.Pay1Visits;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MediHealth Pay1 (2026-12-20, client request): on a visit paid with Pay1 the lab test bill is no
 * longer made by itself when the doctor orders the tests. The lab attendant sees each test's price
 * and the total in Laboratory > Tests ordered and presses "Create Pay1 bill": one bill for all the
 * visit's tests not billed yet, sent to Pay1 straight away, so the patient pays once at the
 * terminal. A test with a price starts (is picked) only once its bill is paid
 * ({@link org.openmrs.module.billing.pay1.Pay1LabGate}).
 * <p>
 * Global property {@value #GP_BY_LAB}: "false" brings back the automatic lab bill of Pay1 visits.
 * Visits paid another way are billed as before.
 */
public final class LabBillByLab {
	
	public static final String GP_BY_LAB = "billing.pay1.labBillByLab";
	
	/** The lab app's privilege (lab technicians); cashiers ("Manage Cashier Bills") may make it too. */
	public static final String LAB_PRIVILEGE = "App: laboratory";
	
	public static final String NOTHING_TO_BILL = "Nothing to bill: every test of this visit with a price is already on a bill.";
	
	private static final Map<Integer, Object> LOCKS = new ConcurrentHashMap<>();
	
	private LabBillByLab() {
	}
	
	/** True unless the global property {@value #GP_BY_LAB} is "false". */
	public static boolean enabled() {
		return enabled(Context.getAdministrationService().getGlobalProperty(GP_BY_LAB));
	}
	
	static boolean enabled(String value) {
		return !"false".equalsIgnoreCase(StringUtils.trimToEmpty(value));
	}
	
	/** True when this order is a lab test of a Pay1 visit, so the lab makes its bill. */
	public static boolean appliesTo(Order order) {
		Order real = order == null ? null : HibernateUtil.getRealObjectFromProxy(order);
		return real instanceof TestOrder && enabled() && Pay1Visits.isPay1Visit(LabBills.visitOf(real));
	}
	
	/** True when the user may press "Create Pay1 bill". */
	public static boolean mayCreate() {
		return Context.isAuthenticated()
		        && (Context.getAuthenticatedUser().isSuperUser() || Context.hasPrivilege(LAB_PRIVILEGE)
		                || Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.MANAGE_BILLS));
	}
	
	/** A test of the visit waiting for the lab (not picked, rejected, done or stopped). */
	static boolean waiting(Order o) {
		return o instanceof TestOrder && !Boolean.TRUE.equals(o.getVoided()) && o.getAction() != Order.Action.DISCONTINUE
		        && o.isActive()
		        && (o.getFulfillerStatus() == null || o.getFulfillerStatus() == Order.FulfillerStatus.RECEIVED);
	}
	
	/** The visit's tests waiting for the lab, oldest first. */
	static List<TestOrder> testsOf(Visit visit) {
		List<TestOrder> out = new ArrayList<>();
		if (visit == null || visit.getEncounters() == null) {
			return out;
		}
		for (Encounter e : visit.getEncounters()) {
			if (e == null || Boolean.TRUE.equals(e.getVoided()) || e.getOrders() == null) {
				continue;
			}
			for (Order o : e.getOrders()) {
				Order real = HibernateUtil.getRealObjectFromProxy(o);
				if (waiting(real)) {
					out.add((TestOrder) real);
				}
			}
		}
		out.sort(Comparator
		        .comparing((TestOrder o) -> o.getDateActivated() == null ? new java.util.Date(0) : o.getDateActivated())
		        .thenComparing(o -> o.getOrderId() == null ? 0 : o.getOrderId()));
		return out;
	}
	
	/** The bill (not voided, cancelled or replaced) holding a line for this test, or null. */
	static Bill billOf(Order order) {
		for (Bill b : Context.getService(Pay1InvoiceService.class).getBillsByOrder(order)) {
			if (!Boolean.TRUE.equals(b.getVoided()) && b.getStatus() != BillStatus.CANCELLED
			        && b.getStatus() != BillStatus.ADJUSTED) {
				return b;
			}
		}
		return null;
	}
	
	/** The enabled billable service of the test, or null. */
	static BillableService serviceOf(Order order) {
		if (order.getConcept() == null) {
			return null;
		}
		BillableServiceSearch search = new BillableServiceSearch();
		search.setConceptUuid(order.getConcept().getUuid());
		search.setServiceStatus(BillableServiceStatus.ENABLED);
		List<BillableService> found = Context.getService(BillableServiceService.class).getBillableServices(search, null);
		return found.isEmpty() ? null : found.get(0);
	}
	
	/** The service's first price, or null. */
	static CashierItemPrice priceOf(BillableService service) {
		if (service == null) {
			return null;
		}
		List<CashierItemPrice> prices = Context.getService(ItemPriceService.class).getServicePrice(service);
		return prices == null || prices.isEmpty() ? null : prices.get(0);
	}
	
	/** True when the test costs something (an enabled service with a price above 0). */
	public static boolean priced(Order order) {
		CashierItemPrice p = priceOf(serviceOf(order));
		return p != null && p.getPrice() != null && p.getPrice().signum() > 0;
	}
	
	/**
	 * What the lab screen shows for the visit of this test: {visit, pay1Visit, byLab, refusal,
	 * canCreate, tests: [{order, orderNumber, test, price, priced, exempted, billed, bill}],
	 * unbilledCount, unbilledTotal}. unbilled* count the tests with a price that are on no bill
	 * (exempted ones at 0).
	 */
	public static Map<String, Object> preview(Order anyTest) {
		return withPrivileges(() -> previewNow(anyTest));
	}
	
	/** The exemption rules read the patient's programs. */
	static final String[] EXTRA_PRIVILEGES = { "Get Patient Programs", "Get Programs" };
	
	static <T> T withPrivileges(java.util.function.Supplier<T> work) {
		for (String p : EXTRA_PRIVILEGES) {
			Context.addProxyPrivilege(p);
		}
		try {
			return Pay1Privileges.run(work);
		}
		finally {
			for (String p : EXTRA_PRIVILEGES) {
				Context.removeProxyPrivilege(p);
			}
		}
	}
	
	private static Map<String, Object> previewNow(Order anyTest) {
		Order real = HibernateUtil.getRealObjectFromProxy(anyTest);
		Visit visit = LabBills.visitOf(real);
		Map<String, Object> out = new LinkedHashMap<>();
		boolean pay1 = Pay1Visits.isPay1Visit(visit);
		out.put("visit", visit == null ? null : visit.getUuid());
		out.put("pay1Visit", pay1);
		out.put("byLab", enabled());
		String code = Pay1OnlyPhcs.billRefusal(GenerateBillFromOrderAdvice.orderLocation(real), visit);
		Location phc = GenerateBillFromOrderAdvice.orderLocation(real);
		out.put("refusal", code == null ? null : Pay1OnlyPhcs.text(code, phc));
		GenerateBillFromOrderAdvice advice = new GenerateBillFromOrderAdvice();
		List<Map<String, Object>> tests = new ArrayList<>();
		BigDecimal total = BigDecimal.ZERO;
		int unbilled = 0;
		List<TestOrder> list = testsOf(visit);
		if (list.isEmpty() && waiting(real)) {
			list.add((TestOrder) real);
		}
		for (TestOrder o : list) {
			Map<String, Object> t = new LinkedHashMap<>();
			CashierItemPrice price = priceOf(serviceOf(o));
			boolean priced = price != null && price.getPrice() != null && price.getPrice().signum() > 0;
			boolean exempted = priced
			        && advice.checkIfOrderIsExempted(Context.getProgramWorkflowService(), o, ExemptionType.SERVICE);
			Bill bill = billOf(o);
			t.put("order", o.getUuid());
			t.put("orderNumber", o.getOrderNumber());
			t.put("test", o.getConcept() != null ? o.getConcept().getDisplayString() : o.getOrderNumber());
			t.put("price", priced ? price.getPrice() : null);
			t.put("priced", priced);
			t.put("exempted", exempted);
			t.put("billed", bill == null ? null : bill.getReceiptNumber());
			t.put("bill", bill == null ? null : bill.getUuid());
			tests.add(t);
			if (bill == null && priced) {
				unbilled++;
				if (!exempted) {
					total = total.add(price.getPrice());
				}
			}
		}
		out.put("tests", tests);
		out.put("unbilledCount", unbilled);
		out.put("unbilledTotal", total);
		out.put("canCreate", pay1 && enabled() && code == null && unbilled > 0 && mayCreate());
		return out;
	}
	
	/**
	 * "Create Pay1 bill": one PENDING bill for the visit's tests with a price that are on no bill yet
	 * (only those in {@code onlyOrders} when given). Fails without changing anything when there is
	 * nothing to bill or a bill cannot be made for this visit.
	 */
	public static Bill create(Order anyTest, Collection<String> onlyOrders) {
		Order real = HibernateUtil.getRealObjectFromProxy(anyTest);
		Visit visit = LabBills.visitOf(real);
		Object lock = LOCKS.computeIfAbsent(visit == null || visit.getId() == null ? 0 : visit.getId(), k -> new Object());
		synchronized (lock) {
			return withPrivileges(() -> createNow(real, visit, onlyOrders));
		}
	}
	
	private static Bill createNow(Order real, Visit visit, Collection<String> onlyOrders) {
		Location phc = GenerateBillFromOrderAdvice.orderLocation(real);
		String code = Pay1OnlyPhcs.billRefusal(phc, visit);
		if (code != null) {
			throw new IllegalStateException(Pay1OnlyPhcs.text(code, phc));
		}
		if (!Pay1Visits.isPay1Visit(visit)) {
			throw new IllegalStateException("This visit is not paid through Pay1, so the lab bill is made as before.");
		}
		GenerateBillFromOrderAdvice advice = new GenerateBillFromOrderAdvice();
		List<TestOrder> chosen = new ArrayList<>();
		for (TestOrder o : testsOf(visit)) {
			if ((onlyOrders == null || onlyOrders.isEmpty() || onlyOrders.contains(o.getUuid())) && billOf(o) == null
			        && priced(o)) {
				chosen.add(o);
			}
		}
		if (chosen.isEmpty()) {
			throw new IllegalArgumentException(NOTHING_TO_BILL);
		}
		List<Provider> providers = new ArrayList<>(
		        Context.getProviderService().getProvidersByPerson(Context.getAuthenticatedUser().getPerson()));
		if (providers.isEmpty()) {
			throw new IllegalStateException("Your user account is not a provider, so it cannot create bills");
		}
		CashPoint cashPoint = advice.findCashPoint(chosen.get(0));
		Bill bill = new Bill();
		bill.setPatient(real.getPatient());
		bill.setCashier(providers.get(0));
		bill.setCashPoint(cashPoint);
		bill.setStatus(BillStatus.PENDING);
		int position = 0;
		for (TestOrder o : chosen) {
			BillableService service = serviceOf(o);
			CashierItemPrice price = priceOf(service);
			BillLineItem line = new BillLineItem();
			line.setBillableService(service);
			line.setItemPrice(price);
			line.setPrice(price.getPrice());
			line.setPriceName(StringUtils.defaultIfBlank(price.getName(), service.getName()));
			line.setQuantity(1);
			boolean exempted = advice.checkIfOrderIsExempted(Context.getProgramWorkflowService(), o, ExemptionType.SERVICE);
			line.setPaymentStatus(exempted ? BillStatus.EXEMPTED : BillStatus.PENDING);
			line.setLineItemOrder(position++);
			line.setOrder(o);
			bill.addLineItem(line);
		}
		return Context.getService(BillService.class).saveBill(bill);
	}
}
