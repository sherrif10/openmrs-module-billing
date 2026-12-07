package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.DrugOrder;
import org.openmrs.Location;
import org.openmrs.Order;
import org.openmrs.Patient;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.Pay1Invoice;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth: the Pay1 payments a pharmacy is notified about: bills paid on Pay1 since a time, at
 * the given PHC (null = every PHC), newest first, with the patient, the drugs/services and the
 * amount.
 */
public class Pay1PaidNotices {
	
	public static final int MAX = 50;
	
	public static List<Map<String, Object>> since(Date paidSince, Location scope) {
		List<Map<String, Object>> out = new ArrayList<>();
		for (Pay1Invoice i : Context.getService(Pay1InvoiceService.class).getPaidPay1Invoices(paidSince, MAX * 4)) {
			Bill b = i.getBill();
			if (b == null || Boolean.TRUE.equals(b.getVoided())) {
				continue;
			}
			Location phc = Pay1Reconciliation.phcOf(b);
			if (!Pay1Reconciliation.inScope(phc, scope)) {
				continue;
			}
			out.add(notice(i, b, phc));
			if (out.size() >= MAX) {
				break;
			}
		}
		return out;
	}
	
	static Map<String, Object> notice(Pay1Invoice i, Bill b, Location phc) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("invoiceId", i.getInvoiceId());
		m.put("bill", b.getUuid());
		m.put("receiptNumber", b.getReceiptNumber());
		m.put("billStatus", String.valueOf(b.getStatus()));
		m.put("datePaid", i.getDatePaid());
		m.put("amount", i.getAmount() != null ? i.getAmount() : b.getTotal());
		m.put("paymentMethod", i.getPaymentMethod());
		m.put("problem", i.getLastError());
		m.put("location", phc == null ? null : phc.getName());
		Patient p = b.getPatient();
		m.put("patientUuid", p == null ? null : p.getUuid());
		m.put("patientName", p == null || p.getPersonName() == null ? null : p.getPersonName().getFullName());
		m.put("patientId", Pay1BillBuilder.medihealthId(p));
		List<Map<String, Object>> items = new ArrayList<>();
		boolean allDispensed = true;
		boolean anyOrder = false;
		if (b.getLineItems() != null) {
			for (BillLineItem line : b.getLineItems()) {
				if (Boolean.TRUE.equals(line.getVoided())) {
					continue;
				}
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("name", itemName(line));
				item.put("quantity", line.getQuantity());
				BigDecimal price = line.getPrice() == null ? BigDecimal.ZERO : line.getPrice();
				item.put("total", price.multiply(BigDecimal.valueOf(line.getQuantity() == null ? 0 : line.getQuantity())));
				Order o = line.getOrder();
				item.put("order", o == null ? null : o.getUuid());
				if (o != null) {
					anyOrder = true;
					allDispensed &= o.getFulfillerStatus() == Order.FulfillerStatus.COMPLETED;
				}
				items.add(item);
			}
		}
		m.put("items", items);
		m.put("dispensed", anyOrder && allDispensed);
		return m;
	}
	
	/** The drug prescribed (e.g. "Vitamin C Co 500mg") rather than the price list name, when known. */
	static String itemName(BillLineItem line) {
		Order o = line.getOrder();
		if (o != null && !(o instanceof DrugOrder)) {
			// the line's order is a lazy Hibernate proxy of Order: look at the real object
			o = org.openmrs.api.db.hibernate.HibernateUtil.getRealObjectFromProxy(o);
		}
		if (o instanceof DrugOrder && ((DrugOrder) o).getDrug() != null
		        && StringUtils.isNotBlank(((DrugOrder) o).getDrug().getName())) {
			return ((DrugOrder) o).getDrug().getName();
		}
		return Pay1BillBuilder.description(line);
	}
}
