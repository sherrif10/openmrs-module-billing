package org.openmrs.module.billing.web.rest.controller;

import org.openmrs.Encounter;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.advice.PharmacyBilling;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.web.rest.controller.base.CashierResourceController;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.v1_0.controller.BaseRestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-11-10): the pharmacy bill of one prescription, for the Dispensing screen.
 * <ul>
 * <li>GET /ws/rest/v1/billing/api/pharmacy-bill?encounter=UUID : drugs, unit prices, line totals,
 * total</li>
 * <li>POST /ws/rest/v1/billing/api/pharmacy-bill {"encounter": UUID, "orders": [UUID...],
 * "quantities": {orderUuid: n}} : one PENDING bill, each drug at the quantity the pharmacy entered
 * (whole price units; required unless billing.pharmacy.requireDispenseQuantity is false)</li>
 * </ul>
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + CashierResourceController.BILLING_NAMESPACE
        + "/api/pharmacy-bill")
public class PharmacyBillRestController extends BaseRestController {
	
	/**
	 * The dispensing app's "create dispense" privilege: the pharmacy users who see the Dispense button.
	 */
	static final String DISPENSE_PRIVILEGE = "Task: dispensing.create.dispense";
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> preview(@RequestParam("encounter") String encounterUuid) {
		requireAuthenticated();
		Encounter encounter = Context.getEncounterService().getEncounterByUuid(encounterUuid);
		if (encounter == null) {
			return error(HttpStatus.NOT_FOUND, "No encounter " + encounterUuid);
		}
		List<Map<String, Object>> lines = new PharmacyBilling().preview(encounter);
		BigDecimal total = BigDecimal.ZERO;
		for (Map<String, Object> line : lines) {
			if (line.get("total") != null && line.get("billed") == null) {
				total = total.add((BigDecimal) line.get("total"));
			}
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("encounter", encounterUuid);
		out.put("lines", lines);
		out.put("unbilledTotal", total);
		out.put("requireQuantity", PharmacyBilling.quantityRequired());
		// MediHealth Pay1: on a Pay1 visit the drugs are billed at Pick Order and handed over only once paid
		boolean pay1 = org.openmrs.module.billing.pay1.Pay1Visits.isPay1Visit(encounter.getVisit());
		out.put("pay1Visit", pay1);
		out.put("payBeforeDispense", pay1 && org.openmrs.module.billing.pay1.Pay1DispenseGate.enabled());
		Map<String, Object> bills = new LinkedHashMap<>();
		org.openmrs.module.billing.api.BillService billService = Context
		        .getService(org.openmrs.module.billing.api.BillService.class);
		for (Map<String, Object> line : lines) {
			Object receipt = line.get("billed");
			if (receipt != null && !bills.containsKey(receipt)) {
				org.openmrs.module.billing.api.model.Bill b = billService.getBillByReceiptNumber(receipt.toString());
				Map<String, Object> state = new LinkedHashMap<>();
				state.put("billStatus", b == null ? null : String.valueOf(b.getStatus()));
				state.put("paid", b != null && b.getStatus() == org.openmrs.module.billing.api.model.BillStatus.PAID);
				bills.put(receipt.toString(), state);
			}
		}
		out.put("bills", bills);
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	@RequestMapping(method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> generate(@RequestBody Map<String, Object> body) {
		requireAuthenticated();
		if (!Context.getAuthenticatedUser().isSuperUser() && !Context.hasPrivilege(DISPENSE_PRIVILEGE)) {
			return error(HttpStatus.FORBIDDEN, "Only pharmacy (privilege " + DISPENSE_PRIVILEGE + ") can generate the bill");
		}
		Encounter encounter = Context.getEncounterService().getEncounterByUuid(String.valueOf(body.get("encounter")));
		if (encounter == null) {
			return error(HttpStatus.NOT_FOUND, "No encounter " + body.get("encounter"));
		}
		Object orders = body.get("orders");
		if (!(orders instanceof Collection) || ((Collection<?>) orders).isEmpty()) {
			return error(HttpStatus.BAD_REQUEST, "Choose at least one drug to bill");
		}
		List<String> uuids = new ArrayList<>();
		for (Object o : (Collection<?>) orders) {
			uuids.add(String.valueOf(o));
		}
		Map<String, Integer> quantities = new LinkedHashMap<>();
		if (body.get("quantities") instanceof Map) {
			for (Map.Entry<?, ?> e : ((Map<?, ?>) body.get("quantities")).entrySet()) {
				Object v = e.getValue();
				if (v == null || String.valueOf(v).trim().isEmpty()) {
					continue;
				}
				try {
					BigDecimal q = new BigDecimal(String.valueOf(v).trim());
					if (q.scale() > 0 && q.stripTrailingZeros().scale() > 0) {
						return error(HttpStatus.BAD_REQUEST, "Quantities must be whole numbers");
					}
					quantities.put(String.valueOf(e.getKey()), q.intValueExact());
				}
				catch (NumberFormatException | ArithmeticException ex) {
					return error(HttpStatus.BAD_REQUEST, "Quantities must be whole numbers");
				}
			}
		}
		// MediHealth Pay1 (20 Dec 2026): at a Pay1-only PHC no bill for a visit not started with Pay1
		final Encounter enc = encounter;
		String refused = org.openmrs.module.billing.pay1.Pay1Privileges
		        .run(() -> org.openmrs.module.billing.pay1.Pay1OnlyPhcs.billRefusal(enc.getLocation(), enc.getVisit()));
		if (refused != null) {
			return error(HttpStatus.BAD_REQUEST,
			    org.openmrs.module.billing.pay1.Pay1OnlyPhcs.text(refused, enc.getLocation()));
		}
		try {
			Bill bill = new PharmacyBilling().generate(encounter, uuids, quantities);
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("uuid", bill.getUuid());
			out.put("receiptNumber", bill.getReceiptNumber());
			out.put("status", String.valueOf(bill.getStatus()));
			out.put("cashPoint", bill.getCashPoint() != null ? bill.getCashPoint().getName() : null);
			out.put("total", bill.getTotal());
			out.put("lines", bill.getLineItems().size());
			// MediHealth Pay1 (terminal flow): a Pay1 visit's bill goes to Pay1 now, before the patient
			// reaches the terminal; on failure the sync task retries it
			org.openmrs.module.billing.api.model.Pay1Invoice sent = org.openmrs.module.billing.pay1.Pay1Sender
			        .sendNowIfPay1Visit(bill);
			if (sent != null) {
				Map<String, Object> pay1 = new LinkedHashMap<>();
				pay1.put("status", String.valueOf(sent.getStatus()));
				pay1.put("invoiceId", sent.getInvoiceId());
				pay1.put("reference", sent.getReference());
				pay1.put("amount", sent.getAmount());
				pay1.put("problem", sent.getLastError());
				out.put("pay1", pay1);
			}
			return new ResponseEntity<Object>(out, HttpStatus.CREATED);
		}
		catch (IllegalArgumentException | IllegalStateException e) {
			return error(HttpStatus.BAD_REQUEST, e.getMessage());
		}
	}
	
	private static void requireAuthenticated() {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
	}
	
	private static ResponseEntity<Object> error(HttpStatus status, String message) {
		Map<String, Object> err = new LinkedHashMap<>();
		err.put("error", message);
		return new ResponseEntity<Object>(err, status);
	}
}
