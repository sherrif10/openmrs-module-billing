package org.openmrs.module.billing.advice;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Concept;
import org.openmrs.DrugOrder;
import org.openmrs.Encounter;
import org.openmrs.Order;
import org.openmrs.Visit;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.pay1.Pay1Visits;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;

/**
 * MediHealth Pay1 (17 Dec 2026, the client's PHC flow diagram: "Drugs needed? → Pay Drugs Fee → Go
 * to pharmacy → Collect Drugs"): on a Pay1 visit a drug is billed when the doctor signs it, so the
 * patient pays at the Pay1 terminal before going to the pharmacy. The bill goes to Pay1 with the
 * automatic send (billing.pay1.sendDelayMinutes), like a lab bill; drugs signed together go on one
 * bill.
 * <p>
 * Only when the amount is certain: the drug has a price and the doctor's quantity is a whole number
 * in the unit the price is per. Otherwise the drug is left for the pharmacy ("Create Pay1 bill" on
 * the Dispensing screen, quantity entered in the price unit), as before. A drug stopped, changed or
 * voided before its bill reached Pay1 (and before anyone paid on it) comes off the bill.
 * <p>
 * Global property {@value #GP_AT_SIGNING}: "false" turns this off (the pharmacy bills every drug).
 */
public final class DrugBillsAtSigning {
	
	private static final Logger log = LoggerFactory.getLogger(DrugBillsAtSigning.class);
	
	public static final String GP_AT_SIGNING = "billing.pay1.drugBillAtSigning";
	
	static final String STOPPED = "Drug stopped or changed by the doctor";
	
	private DrugBillsAtSigning() {
	}
	
	/** True unless the global property {@value #GP_AT_SIGNING} is "false". */
	public static boolean enabled() {
		return enabled(Context.getAdministrationService().getGlobalProperty(GP_AT_SIGNING));
	}
	
	static boolean enabled(String value) {
		return !"false".equalsIgnoreCase(StringUtils.trimToEmpty(value));
	}
	
	/** True when this drug order's visit is paid with Pay1 and drugs are billed at signing. */
	public static boolean applies(Order order) {
		Visit visit = LabBills.visitOf(order);
		return order instanceof DrugOrder && visit != null && enabled() && Pay1Visits.isPay1Visit(visit);
	}
	
	/**
	 * True when the bill amount is certain: the price is per a unit and the doctor prescribed a whole
	 * number (1 to 9999) of that very unit.
	 */
	static boolean billable(Concept priceUnit, Concept quantityUnits, Double quantity) {
		if (priceUnit == null || quantityUnits == null || quantity == null || priceUnit.getUuid() == null) {
			return false;
		}
		return priceUnit.getUuid().equals(quantityUnits.getUuid()) && quantity >= 1 && quantity <= 9999
		        && quantity == Math.rint(quantity);
	}
	
	/** True when every line still on the bill (at least one) is a drug ordered in this encounter. */
	static boolean onlyDrugsOf(Bill bill, Encounter encounter) {
		if (bill.getLineItems() == null || encounter == null || encounter.getId() == null) {
			return false;
		}
		boolean any = false;
		for (BillLineItem line : bill.getLineItems()) {
			if (line == null || Boolean.TRUE.equals(line.getVoided())) {
				continue;
			}
			Order o = line.getOrder() == null ? null : HibernateUtil.getRealObjectFromProxy(line.getOrder());
			if (!(o instanceof DrugOrder) || o.getEncounter() == null
			        || !encounter.getId().equals(o.getEncounter().getId())) {
				return false;
			}
			any = true;
		}
		return any;
	}
	
	/**
	 * Takes a stopped, changed or voided drug off its bill if that bill has not reached Pay1 and nobody
	 * paid on it; voids a bill left empty. Returns true when the drug is still on a bill that stays
	 * (sent to Pay1, paid, or not one of these bills), false when it is on no bill any more.
	 */
	public static boolean drop(Order order, String reason) {
		for (String p : LabBills.PRIVILEGES) {
			Context.addProxyPrivilege(p);
		}
		try {
			return dropNow(order, reason);
		}
		catch (RuntimeException e) {
			log.error("Could not take the stopped drug off its bill: {}", e.getMessage(), e);
			return true;
		}
		finally {
			for (String p : LabBills.PRIVILEGES) {
				Context.removeProxyPrivilege(p);
			}
		}
	}
	
	private static boolean dropNow(Order order, String reason) {
		Order real = order == null ? null : HibernateUtil.getRealObjectFromProxy(order);
		if (!(real instanceof DrugOrder) || real.getId() == null) {
			return false;
		}
		Pay1InvoiceService pay1 = Context.getService(Pay1InvoiceService.class);
		BillService bills = Context.getService(BillService.class);
		String why = StringUtils.left(StringUtils.defaultIfBlank(reason, STOPPED), 255);
		boolean stays = false;
		for (Bill bill : pay1.getBillsByOrder(real)) {
			if (Boolean.TRUE.equals(bill.getVoided())) {
				continue;
			}
			if (bill.getStatus() != BillStatus.PENDING || LabBills.hasPayment(bill)
			        || pay1.getPay1InvoiceByBill(bill) != null || !onlyDrugsOf(bill, real.getEncounter())
			        || !applies(real)) {
				stays = true;
				continue;
			}
			if (!LabBills.voidLinesOf(bill, real, why, Context.getAuthenticatedUser(), new Date())) {
				continue;
			}
			if (LabBills.hasLines(bill)) {
				bills.saveBill(bill);
			} else {
				bill.setVoided(true);
				bill.setVoidedBy(Context.getAuthenticatedUser());
				bill.setDateVoided(new Date());
				bill.setVoidReason(why);
				bills.voidBill(bill, why);
			}
			log.info("Drug order {} taken off unsent bill {} ({})", real.getUuid(), bill.getUuid(), why);
		}
		return stays;
	}
}
