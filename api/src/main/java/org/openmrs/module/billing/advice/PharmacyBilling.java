package org.openmrs.module.billing.advice;

import org.openmrs.Concept;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.Provider;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.ItemPriceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.CashPoint;
import org.openmrs.module.billing.api.model.CashierItemPrice;
import org.openmrs.module.billing.api.model.ExemptionType;
import org.openmrs.module.stockmanagement.api.StockManagementService;
import org.openmrs.module.stockmanagement.api.model.StockItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-11-10): the pharmacy's bill for one prescription (the drug orders of one
 * encounter), priced the same way as the automatic order bill (stock item price, else the drug's
 * billable service price) and put on the same PHC cash point. Used by the Dispensing screen:
 * {@link #preview} lists the drugs with prices and total, {@link #generate} makes one PENDING bill
 * for the drugs the pharmacy kept. Removing a drug only leaves it off the bill; the order itself is
 * never changed.
 */
public class PharmacyBilling {
	
	private final GenerateBillFromOrderAdvice advice = new GenerateBillFromOrderAdvice();
	
	/** GP: the pharmacy must enter the dispensed quantity of every drug it bills (default true). */
	public static final String GP_REQUIRE_QUANTITY = "billing.pharmacy.requireDispenseQuantity";
	
	public static boolean quantityRequired() {
		return !"false".equalsIgnoreCase(Context.getAdministrationService().getGlobalProperty(GP_REQUIRE_QUANTITY));
	}
	
	/**
	 * One line per active drug order of the encounter. MediHealth (2026-12-08): the prescribed quantity
	 * is only for reference; the price is per {@code priceUnit} and the pharmacy enters the dispensed
	 * quantity in that unit ({@code suggestedQuantity} is the prescribed quantity when it is already in
	 * the price unit). Billed lines show the quantity that was billed.
	 */
	public List<Map<String, Object>> preview(Encounter encounter) {
		return withPrivileges(() -> {
			Map<String, Integer> billedQuantities = new LinkedHashMap<>();
			Map<String, String> billed = billedOrders(encounter, billedQuantities);
			List<Map<String, Object>> lines = new ArrayList<>();
			for (DrugOrder order : drugOrders(encounter)) {
				Priced p = price(order);
				Map<String, Object> line = new LinkedHashMap<>();
				line.put("order", order.getUuid());
				line.put("orderNumber", order.getOrderNumber());
				line.put("drug",
				    order.getDrug() != null ? order.getDrug().getDisplayName() : order.getConcept().getDisplayString());
				line.put("quantity", quantity(order));
				line.put("quantityUnits",
				    order.getQuantityUnits() != null ? order.getQuantityUnits().getDisplayString() : null);
				line.put("prescribedQuantity", order.getQuantity());
				line.put("prescribedUnit",
				    order.getQuantityUnits() != null ? order.getQuantityUnits().getDisplayString() : null);
				line.put("priceUnit", p.unit == null ? null : unit(p.unit));
				line.put("priceUnitService", p.unitService == null ? null : p.unitService.getUuid());
				Integer suggested = p.unit != null && order.getQuantity() != null && order.getQuantity() > 0
				        && p.unit.equals(order.getQuantityUnits()) ? quantity(order) : null;
				line.put("suggestedQuantity", suggested);
				Integer billedQuantity = billedQuantities.get(order.getUuid());
				line.put("billedQuantity", billedQuantity);
				line.put("unitPrice", p.price);
				// (Integer, not int: a null suggested quantity must not be unboxed)
				Integer forTotal = billedQuantity != null ? billedQuantity
				        : quantityRequired() ? suggested : Integer.valueOf(quantity(order));
				line.put("total",
				    p.price == null || forTotal == null ? null : p.price.multiply(BigDecimal.valueOf(forTotal)));
				line.put("priced", p.price != null);
				line.put("billed", billed.get(order.getUuid()));
				lines.add(line);
			}
			return lines;
		});
	}
	
	/**
	 * One PENDING bill for the given drug orders of the encounter (skipping any already billed). Fails
	 * without changing anything when an order is not a drug order of this encounter or has no price.
	 */
	public Bill generate(Encounter encounter, Collection<String> orderUuids) {
		return generate(encounter, orderUuids, null);
	}
	
	/**
	 * As {@link #generate(Encounter, Collection)}, billing each drug at the quantity the pharmacy
	 * entered (order uuid -> whole number of price units). When {@link #quantityRequired()} every drug
	 * needs one; otherwise a drug without one is billed at its prescribed quantity.
	 */
	public Bill generate(Encounter encounter, Collection<String> orderUuids, Map<String, Integer> quantities) {
		return withPrivileges(() -> {
			Map<String, String> billed = billedOrders(encounter);
			List<DrugOrder> chosen = new ArrayList<>();
			for (DrugOrder order : drugOrders(encounter)) {
				if (orderUuids.contains(order.getUuid()) && billed.get(order.getUuid()) == null) {
					chosen.add(order);
				}
			}
			if (chosen.isEmpty()) {
				throw new IllegalArgumentException(
				        "Nothing to bill: the selected drugs are already billed or not part of this prescription");
			}
			List<Provider> providers = new ArrayList<>(
			        Context.getProviderService().getProvidersByPerson(Context.getAuthenticatedUser().getPerson()));
			if (providers.isEmpty()) {
				throw new IllegalStateException("Your user account is not a provider, so it cannot create bills");
			}
			Bill bill = new Bill();
			bill.setPatient(encounter.getPatient());
			bill.setCashier(providers.get(0));
			CashPoint cashPoint = advice.findCashPoint(chosen.get(0));
			bill.setCashPoint(cashPoint);
			bill.setStatus(BillStatus.PENDING);
			int position = 0;
			for (DrugOrder order : chosen) {
				Priced p = price(order);
				if (p.price == null) {
					throw new IllegalArgumentException("No price for " + order.getDrug().getDisplayName());
				}
				BillLineItem line = new BillLineItem();
				if (p.stockItem != null) {
					line.setItem(p.stockItem);
				} else {
					line.setBillableService(p.service);
				}
				Integer entered = quantities == null ? null : quantities.get(order.getUuid());
				if (entered == null && quantityRequired()) {
					throw new IllegalArgumentException("Enter the quantity dispensed for " + order.getDrug().getDisplayName()
					        + (p.unit != null ? " (in " + p.unit.getDisplayString() + ")" : ""));
				}
				if (entered != null && (entered < 1 || entered > 9999)) {
					throw new IllegalArgumentException("The quantity for " + order.getDrug().getDisplayName()
					        + " must be a whole number from 1 to 9999");
				}
				line.setPrice(p.price);
				line.setQuantity(entered != null ? entered : quantity(order));
				if (p.unit != null) {
					line.setPriceName("per " + p.unit.getDisplayString());
				}
				boolean exempted = advice.checkIfOrderIsExempted(Context.getProgramWorkflowService(), order,
				    ExemptionType.COMMODITY);
				line.setPaymentStatus(exempted ? BillStatus.EXEMPTED : BillStatus.PENDING);
				line.setLineItemOrder(position++);
				line.setOrder(order);
				bill.addLineItem(line);
			}
			return Context.getService(BillService.class).saveBill(bill);
		});
	}
	
	/**
	 * MediHealth Pay1 ({@link DrugBillsAtSigning}): bills a drug the doctor just signed on a Pay1
	 * visit, at the prescribed quantity, joining the open drug bill of the same prescription
	 * (encounter) while the automatic send cannot have taken it. Returns null, billing nothing, when
	 * the amount is not certain (no price, or the quantity is not a whole number of the price unit),
	 * the drug is already billed, or the signer is not a provider: the pharmacy then bills it.
	 */
	public Bill billAtSigning(DrugOrder order, java.util.Date now) {
		return withPrivileges(() -> {
			Encounter encounter = order.getEncounter();
			org.openmrs.Visit visit = encounter == null ? null : encounter.getVisit();
			if (visit == null || visit.getStartDatetime() == null || order.getPatient() == null) {
				return null;
			}
			Priced p = price(order);
			if (p.price == null || !DrugBillsAtSigning.billable(p.unit, order.getQuantityUnits(), order.getQuantity())) {
				return null;
			}
			if (order.getId() != null && !Context.getService(org.openmrs.module.billing.api.Pay1InvoiceService.class)
			        .getBillsByOrder(order).isEmpty()) {
				return null;
			}
			List<Provider> providers = new ArrayList<>(
			        Context.getProviderService().getProvidersByPerson(Context.getAuthenticatedUser().getPerson()));
			if (providers.isEmpty()) {
				return null;
			}
			CashPoint cashPoint = advice.findCashPoint(order);
			BillLineItem line = new BillLineItem();
			if (p.stockItem != null) {
				line.setItem(p.stockItem);
			} else {
				line.setBillableService(p.service);
			}
			line.setPrice(p.price);
			line.setQuantity(order.getQuantity().intValue());
			line.setPriceName("per " + p.unit.getDisplayString());
			boolean exempted = advice.checkIfOrderIsExempted(Context.getProgramWorkflowService(), order,
			    ExemptionType.COMMODITY);
			line.setPaymentStatus(exempted ? BillStatus.EXEMPTED : BillStatus.PENDING);
			line.setOrder(order);
			int delay = org.openmrs.module.billing.pay1.Pay1Sending.load().getDelayMinutes();
			for (Bill open : Context.getService(org.openmrs.module.billing.api.Pay1InvoiceService.class)
			        .getOpenBills(order.getPatient(), cashPoint, visit.getStartDatetime())) {
				if (open.getStatus() == BillStatus.PENDING && !LabBills.hasPayment(open)
				        && DrugBillsAtSigning.onlyDrugsOf(open, encounter)
				        && LabBills.mayJoin(true, open.getDateCreated(), now, delay)) {
					line.setLineItemOrder(open.getLineItems().size());
					open.addLineItem(line);
					// checked by DrugBillsAtSigning.applies (a Pay1 visit); runs inside the doctor's order save
					return org.openmrs.module.billing.pay1.Pay1OnlyPhcs
					        .checkedAlready(() -> Context.getService(BillService.class).saveBill(open));
				}
			}
			Bill bill = new Bill();
			bill.setPatient(order.getPatient());
			bill.setCashier(providers.get(0));
			bill.setCashPoint(cashPoint);
			bill.setStatus(BillStatus.PENDING);
			line.setLineItemOrder(0);
			bill.addLineItem(line);
			return org.openmrs.module.billing.pay1.Pay1OnlyPhcs
			        .checkedAlready(() -> Context.getService(BillService.class).saveBill(bill));
		});
	}
	
	/** Active (not discontinued, not voided) NEW/REVISE drug orders of the encounter. */
	private List<DrugOrder> drugOrders(Encounter encounter) {
		List<DrugOrder> out = new ArrayList<>();
		for (Order o : encounter.getOrders()) {
			// a bill line loads its order as a lazy Order proxy; unwrap it, or a DrugOrder would not look like one
			Order order = org.openmrs.api.db.hibernate.HibernateUtil.getRealObjectFromProxy(o);
			if (order instanceof DrugOrder && !order.getVoided() && order.getAction() != Order.Action.DISCONTINUE
			        && order.getDateStopped() == null) {
				out.add((DrugOrder) order);
			}
		}
		out.sort((a, b) -> a.getOrderId().compareTo(b.getOrderId()));
		return out;
	}
	
	/**
	 * order uuid -> receipt number of a bill (not voided) that already bills it: a line linked to the
	 * order, or - for bills made before the line's order link was saved (automatic drug bills up to 10
	 * Nov 2026) - an unlinked line of the same patient for the same stock item / billable service,
	 * created on or after the order.
	 */
	private Map<String, String> billedOrders(Encounter encounter) {
		return billedOrders(encounter, new LinkedHashMap<>());
	}
	
	/**
	 * As {@link #billedOrders(Encounter)}, also filling order uuid -> billed quantity (linked lines).
	 */
	private Map<String, String> billedOrders(Encounter encounter, Map<String, Integer> quantities) {
		Map<String, String> billed = new LinkedHashMap<>();
		List<Object[]> unlinked = new ArrayList<>(); // {line, bill}
		for (Bill bill : Context.getService(BillService.class).getBillsByPatientUuid(encounter.getPatient().getUuid(),
		    null)) {
			if (bill.getVoided() || bill.getStatus() == BillStatus.CANCELLED) {
				continue;
			}
			for (BillLineItem line : bill.getLineItems()) {
				if (line.getVoided()) {
					continue;
				}
				if (line.getOrder() != null) {
					billed.put(line.getOrder().getUuid(), bill.getReceiptNumber());
					quantities.put(line.getOrder().getUuid(), line.getQuantity());
				} else {
					unlinked.add(new Object[] { line, bill });
				}
			}
		}
		for (DrugOrder order : drugOrders(encounter)) {
			if (billed.containsKey(order.getUuid())) {
				continue;
			}
			Priced p = price(order);
			for (Object[] lb : unlinked) {
				BillLineItem line = (BillLineItem) lb[0];
				Bill bill = (Bill) lb[1];
				boolean sameItem = (p.stockItem != null && line.getItem() != null
				        && p.stockItem.getId().equals(line.getItem().getId()))
				        || (p.service != null && line.getBillableService() != null
				                && p.service.getId().equals(line.getBillableService().getId()));
				boolean after = bill.getDateCreated() != null && order.getDateActivated() != null
				        && !bill.getDateCreated().before(new java.util.Date(order.getDateActivated().getTime() - 60000));
				if (sameItem && after) {
					billed.put(order.getUuid(), bill.getReceiptNumber());
					unlinked.remove(lb);
					break;
				}
			}
		}
		return billed;
	}
	
	private static int quantity(DrugOrder order) {
		return order.getQuantity() == null ? 1 : Math.max(1, order.getQuantity().intValue());
	}
	
	private static class Priced {
		
		StockItem stockItem;
		
		BillableService service;
		
		/**
		 * what one unit of {@link #price} is: the stock item's dispensing unit or the service's price unit
		 */
		Concept unit;
		
		/** the billable service whose price unit the pharmacy can set (null: the stock item's unit) */
		BillableService unitService;
		
		BigDecimal price;
	}
	
	/**
	 * The drug's stock item (its price, else purchase price); when the stock item has no price, or
	 * there is no stock item, the drug's billable service.
	 */
	private Priced price(DrugOrder order) {
		Priced p = new Priced();
		ItemPriceService prices = Context.getService(ItemPriceService.class);
		Integer drugId = order.getDrug() != null ? order.getDrug().getDrugId() : 0;
		List<StockItem> stockItems = Context.getService(StockManagementService.class).getStockItemByDrug(drugId);
		if (!stockItems.isEmpty()) {
			p.stockItem = stockItems.get(0);
			List<CashierItemPrice> ip = prices.getItemPrice(p.stockItem);
			if (!ip.isEmpty() && ip.get(0).getPrice() != null) {
				p.price = ip.get(0).getPrice();
			} else if (p.stockItem.getPurchasePrice() != null) {
				p.price = p.stockItem.getPurchasePrice();
			}
			if (p.price != null) {
				p.unit = p.stockItem.getDispensingUnit();
				if (p.unit == null) {
					// no dispensing unit on the stock item: the pharmacy sets it on the drug's billable service
					p.unitService = advice.findDrugService(order);
					p.unit = PriceUnits.unitOf(p.unitService);
				}
				return p;
			}
			// MediHealth: a stock item without any price falls back to the drug's billable service price,
			// so prices can be kept in one place (Billable services)
		}
		p.service = advice.findDrugService(order);
		if (p.service != null) {
			List<CashierItemPrice> sp = prices.getServicePrice(p.service);
			if (!sp.isEmpty()) {
				p.price = sp.get(0).getPrice();
			}
			p.unit = PriceUnits.unitOf(p.service);
			p.unitService = p.service;
		}
		return p;
	}
	
	private static Map<String, Object> unit(Concept c) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("uuid", c.getUuid());
		m.put("display", c.getDisplayString());
		return m;
	}
	
	private interface Work<T> {
		
		T run();
	}
	
	private static <T> T withPrivileges(Work<T> work) {
		for (String privilege : GenerateBillFromOrderAdvice.BILLING_PRIVILEGES) {
			Context.addProxyPrivilege(privilege);
		}
		try {
			return work.run();
		}
		finally {
			for (String privilege : GenerateBillFromOrderAdvice.BILLING_PRIVILEGES) {
				Context.removeProxyPrivilege(privilege);
			}
		}
	}
}
