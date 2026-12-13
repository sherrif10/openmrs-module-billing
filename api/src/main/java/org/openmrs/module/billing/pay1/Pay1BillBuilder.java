package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.PatientIdentifierType;
import org.openmrs.PersonAttribute;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.stockmanagement.api.model.StockItem;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-11-25): turns a MediHealth bill into the body of Pay1's "Initialize Single Bill"
 * (POST /emr/initialize/txn/new), and lists what is missing. It only builds; nothing is sent here.
 * <p>
 * Pay1 rules found by testing (25 Nov): totalAmount must equal the sum of the lines ("Lines total
 * mismatch"), and an invoiceID can never be sent again with different details (409), so the body
 * must be complete before it is sent.
 */
public class Pay1BillBuilder {
	
	/** MediHealth ID, the patient number printed on cards. */
	static final String MEDIHEALTH_ID_TYPE = "05a29f94-c0ed-11e2-94be-8c13b969e334";
	
	public static final String PHONE_ATTRIBUTE = "Telephone Number";
	
	/** Children usually have no phone of their own: use the next of kin's. */
	public static final String NEXT_OF_KIN_PHONE_ATTRIBUTE = "Next of Kin Phone";
	
	public static final String INVOICE_PREFIX = "MH-";
	
	/** The result: the body Pay1 would get, blocking problems, and warnings that do not block. */
	public static class Built {
		
		public Map<String, Object> body = new LinkedHashMap<>();
		
		public List<String> problems = new ArrayList<>();
		
		public List<String> warnings = new ArrayList<>();
		
		/** True when every line costs NGN 0: there is nothing to pay, so nothing goes to Pay1. */
		public boolean nothingToPay;
		
		public boolean ready() {
			return problems.isEmpty();
		}
	}
	
	/** What to do with a bill line: send it, leave it off (NGN 0), or refuse the bill (negative). */
	enum LineRule {
		SEND,
		FREE,
		NEGATIVE
	}
	
	static final String NOTHING_TO_PAY = "Nothing to pay on Pay1: every line of this bill costs NGN 0";
	
	static LineRule lineRule(BigDecimal price, int quantity) {
		BigDecimal p = price == null ? BigDecimal.ZERO : price;
		if (p.signum() < 0 || quantity < 0) {
			return LineRule.NEGATIVE;
		}
		return p.signum() == 0 || quantity == 0 ? LineRule.FREE : LineRule.SEND;
	}
	
	private final Pay1Settings settings;
	
	private final Pay1Mapping mapping;
	
	public Pay1BillBuilder(Pay1Settings settings, Pay1Mapping mapping) {
		this.settings = settings;
		this.mapping = mapping;
	}
	
	public static String invoiceId(Bill bill) {
		return INVOICE_PREFIX + StringUtils.defaultIfBlank(bill.getReceiptNumber(), bill.getUuid());
	}
	
	/** The key of a line's service type in the department mapping. */
	public static String typeKey(BillLineItem line) {
		if (line.getItem() != null) {
			return Pay1Mapping.STOCK_ITEM;
		}
		BillableService s = line.getBillableService();
		return s != null && s.getServiceType() != null ? s.getServiceType().getUuid() : Pay1Mapping.NO_TYPE;
	}
	
	public Built build(Bill bill) {
		Built b = new Built();
		Patient patient = bill.getPatient();
		Location phc = bill.getCashPoint() != null ? bill.getCashPoint().getLocation() : null;
		String terminal = mapping.terminalFor(phc);
		String billerId = mapping.billerToUse(phc, settings.getBillerId());
		String customerId = medihealthId(patient);
		
		if (StringUtils.isBlank(billerId)) {
			b.problems.add(Pay1Mapping.notSetUp(phc));
		}
		if (bill.getCashPoint() == null) {
			b.problems.add("The bill has no cash point, so its PHC is unknown");
		} else if (terminal == null) {
			b.warnings.add("No Pay1 terminal ID for " + (phc != null ? phc.getName() : bill.getCashPoint().getName())
			        + " (optional for Pay1; sent without one)");
		}
		if (customerId == null) {
			b.warnings.add("The patient has no MediHealth ID; the patient's system ID is sent instead");
			customerId = patient != null ? patient.getUuid() : null;
		}
		if (bill.getStatus() == BillStatus.PAID) {
			b.problems.add("The bill is already PAID in MediHealth");
		} else if (bill.getTotalPayments() != null && bill.getTotalPayments().signum() > 0) {
			b.warnings.add("Part of this bill is already paid in MediHealth (" + plain(bill.getTotalPayments()) + ")");
		}
		
		List<Map<String, Object>> lines = new ArrayList<>();
		BigDecimal total = BigDecimal.ZERO;
		int skipped = 0;
		if (bill.getLineItems() != null) {
			for (BillLineItem line : bill.getLineItems()) {
				if (line == null || Boolean.TRUE.equals(line.getVoided())) {
					continue;
				}
				String description = description(line);
				String department = mapping.departmentFor(typeKey(line));
				BigDecimal price = line.getPrice() == null ? BigDecimal.ZERO : line.getPrice();
				int qty = line.getQuantity() == null ? 0 : line.getQuantity();
				BigDecimal amount = price.multiply(BigDecimal.valueOf(qty));
				LineRule rule = lineRule(price, qty);
				if (rule == LineRule.FREE) {
					// gap G (2026-12-11): a NGN 0 line (free, or no price yet) is left off; the rest still goes
					b.warnings.add("\"" + description + "\" costs NGN 0 and is left off the Pay1 bill");
					skipped++;
					continue;
				}
				if (rule == LineRule.NEGATIVE) {
					b.problems.add("\"" + description + "\" has quantity " + qty + " and price " + plain(price)
					        + "; Pay1 cannot take a negative amount");
				}
				if (department == null) {
					b.problems.add("No Pay1 department for \"" + description + "\" (" + typeLabel(line) + ")");
				}
				Map<String, Object> l = new LinkedHashMap<>();
				l.put("LineId", line.getUuid());
				l.put("Amount", number(amount));
				l.put("Description", description);
				l.put("ItemCode", itemCode(line));
				l.put("Department", department);
				l.put("Quantity", String.valueOf(qty));
				l.put("UnitPrice", plain(price));
				l.put("Discount", "0");
				lines.add(l);
				total = total.add(amount);
			}
		}
		if (lines.isEmpty()) {
			b.nothingToPay = skipped > 0;
			b.problems.add(skipped > 0 ? NOTHING_TO_PAY : "The bill has no lines");
		}
		
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("customerName",
		    patient != null && patient.getPersonName() != null ? patient.getPersonName().getFullName() : "");
		meta.put("customerEmail", "");
		meta.put("customerPhone", phone(patient));
		meta.put("customerAddress", "");
		meta.put("customerAlternateId", customerId + (terminal != null ? "|" + terminal : ""));
		if (StringUtils.isBlank((String) meta.get("customerPhone"))) {
			b.warnings.add("No telephone number for the patient or the next of kin");
		}
		
		b.body.put("billerID", billerId);
		b.body.put("paymentType", "INVOICE");
		b.body.put("callbackUrl", StringUtils.defaultString(Pay1Sending.callbackUrl()));
		b.body.put("customerID", customerId);
		b.body.put("narrative", "MediHealth bill " + StringUtils.defaultString(bill.getReceiptNumber())
		        + (bill.getCashPoint() != null ? " - " + bill.getCashPoint().getName() : ""));
		b.body.put("terminalID", terminal);
		b.body.put("invoiceID", invoiceId(bill));
		b.body.put("channelName", mapping.getChannelName());
		b.body.put("currency", "NGN");
		b.body.put("totalAmount", number(total));
		b.body.put("customerMeta", meta);
		b.body.put("lines", lines);
		return b;
	}
	
	static String description(BillLineItem line) {
		StockItem item = line.getItem();
		if (item != null) {
			if (item.getDrug() != null) {
				return item.getDrug().getName();
			}
			return StringUtils.defaultIfBlank(item.getCommonName(), "Stock item");
		}
		BillableService s = line.getBillableService();
		return s != null ? StringUtils.defaultIfBlank(s.getName(), s.getShortName()) : "Bill line";
	}
	
	/**
	 * Our own stable code: the drug (stock item lines) or the billable service. Pay1 links it via its
	 * emrCode.
	 */
	static String itemCode(BillLineItem line) {
		StockItem item = line.getItem();
		if (item != null) {
			return item.getDrug() != null ? item.getDrug().getUuid() : item.getUuid();
		}
		return line.getBillableService() != null ? line.getBillableService().getUuid() : null;
	}
	
	static String typeLabel(BillLineItem line) {
		if (line.getItem() != null) {
			return "drug from stock";
		}
		BillableService s = line.getBillableService();
		return s != null && s.getServiceType() != null ? s.getServiceType().getDisplayString() : "no service type";
	}
	
	public static String medihealthId(Patient patient) {
		if (patient == null) {
			return null;
		}
		PatientIdentifierType type = Context.getPatientService().getPatientIdentifierTypeByUuid(MEDIHEALTH_ID_TYPE);
		PatientIdentifier id = type != null ? patient.getPatientIdentifier(type) : null;
		return id != null ? StringUtils.trimToNull(id.getIdentifier()) : null;
	}
	
	public static String phone(Patient patient) {
		String type = phoneType(patient);
		return type == null ? "" : digits(patient.getAttribute(type));
	}
	
	/**
	 * Which phone the bill goes to Pay1 with: {@link #PHONE_ATTRIBUTE},
	 * {@link #NEXT_OF_KIN_PHONE_ATTRIBUTE} or null when the patient has neither.
	 */
	public static String phoneType(Patient patient) {
		if (patient == null) {
			return null;
		}
		for (String type : new String[] { PHONE_ATTRIBUTE, NEXT_OF_KIN_PHONE_ATTRIBUTE }) {
			if (!digits(patient.getAttribute(type)).isEmpty()) {
				return type;
			}
		}
		return null;
	}
	
	private static String digits(PersonAttribute a) {
		return a == null ? "" : StringUtils.defaultString(a.getValue()).replaceAll("[^0-9+]", "");
	}
	
	/** Naira with two decimals, as Pay1 expects (e.g. "52.50"). */
	static String plain(BigDecimal v) {
		return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
	}
	
	/** Naira with two decimals, as Pay1 expects (JSON number 52.50). */
	static Object number(BigDecimal v) {
		return v.setScale(2, java.math.RoundingMode.HALF_UP);
	}
}
