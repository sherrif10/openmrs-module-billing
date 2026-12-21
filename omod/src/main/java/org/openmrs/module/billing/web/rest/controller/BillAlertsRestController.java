package org.openmrs.module.billing.web.rest.controller;

import org.openmrs.Location;
import org.openmrs.Order;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.HibernateUtil;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.util.PrivilegeConstants;
import org.openmrs.module.billing.pay1.Pay1BillBuilder;
import org.openmrs.module.billing.pay1.Pay1Privileges;
import org.openmrs.module.billing.pay1.Pay1Status;
import org.openmrs.module.billing.pay1.Pay1Visits;
import org.openmrs.module.billing.web.rest.controller.base.CashierResourceController;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.v1_0.controller.BaseRestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-12-20): the new bills of the PHC the user logged in at, for the "new bill"
 * sound. GET /ws/rest/v1/billing/api/bill-alerts : {latest} (where to start); ?after=ID : {latest,
 * bills: [{uuid, receiptNumber, invoiceId, patient, total, kind, createdBy, pay1Visit}]}, bills
 * with something to pay only. For staff who handle bills: cashiers and records ("View/Manage
 * Cashier Bills"), the lab ("App: laboratory") and the pharmacy (dispense privilege).
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + CashierResourceController.BILLING_NAMESPACE
        + "/api/bill-alerts")
public class BillAlertsRestController extends BaseRestController {
	
	static final int MAX = 50;
	
	static final String[] WHO = { PrivilegeConstants.VIEW_BILLS, PrivilegeConstants.MANAGE_BILLS, "App: laboratory",
	        "Task: dispensing.create.dispense" };
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> newBills(@RequestParam(value = "after", required = false) final Integer after) {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!mayHear()) {
			return error(HttpStatus.FORBIDDEN, "Only staff who handle bills get the new bill sound");
		}
		final Location scope = Context.getUserContext().getLocation();
		return Pay1Privileges.run(() -> {
			Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
			Map<String, Object> out = new LinkedHashMap<>();
			List<Map<String, Object>> bills = new ArrayList<>();
			if (after == null || after < 0) {
				out.put("latest", service.getLatestBillId());
				out.put("bills", bills);
				return new ResponseEntity<Object>(out, HttpStatus.OK);
			}
			int latest = after;
			for (Bill b : service.getBillsAfter(after, MAX)) {
				latest = Math.max(latest, b.getId());
				if (scope == null || !Pay1Status.inScope(b, scope) || Pay1Status.phcOf(b) == null) {
					continue;
				}
				BigDecimal total = b.getTotal();
				if (total == null || total.signum() <= 0) {
					continue;
				}
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("uuid", b.getUuid());
				m.put("receiptNumber", b.getReceiptNumber());
				m.put("invoiceId", Pay1BillBuilder.invoiceId(b));
				m.put("patient",
				    b.getPatient() != null && b.getPatient().getPersonName() != null
				            ? b.getPatient().getPersonName().getFullName()
				            : null);
				m.put("total", total);
				m.put("kind", kindOf(b));
				m.put("createdBy",
				    b.getCreator() != null && b.getCreator().getPersonName() != null
				            ? b.getCreator().getPersonName().getFullName()
				            : null);
				m.put("pay1Visit", Pay1Visits.isPay1Visit(b));
				bills.add(m);
			}
			out.put("latest", latest);
			out.put("bills", bills);
			return new ResponseEntity<Object>(out, HttpStatus.OK);
		});
	}
	
	static boolean mayHear() {
		if (Context.getAuthenticatedUser().isSuperUser()) {
			return true;
		}
		for (String p : WHO) {
			if (Context.hasPrivilege(p)) {
				return true;
			}
		}
		return false;
	}
	
	/** "lab", "drugs" or "other" (fees and services). */
	static String kindOf(Bill b) {
		boolean lab = false;
		boolean drugs = false;
		if (b.getLineItems() != null) {
			for (BillLineItem line : b.getLineItems()) {
				if (line == null || Boolean.TRUE.equals(line.getVoided())) {
					continue;
				}
				Order o = line.getOrder() == null ? null : HibernateUtil.getRealObjectFromProxy(line.getOrder());
				if (o instanceof org.openmrs.TestOrder) {
					lab = true;
				} else if (o instanceof org.openmrs.DrugOrder || line.getItem() != null) {
					drugs = true;
				}
			}
		}
		return lab && !drugs ? "lab" : drugs && !lab ? "drugs" : "other";
	}
	
	private static ResponseEntity<Object> error(HttpStatus status, String message) {
		Map<String, Object> err = new LinkedHashMap<>();
		err.put("error", message);
		return new ResponseEntity<Object>(err, status);
	}
}
