package org.openmrs.module.billing.web.rest.controller;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Location;
import org.openmrs.Order;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.advice.LabBillByLab;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.util.PrivilegeConstants;
import org.openmrs.module.billing.pay1.Pay1BillBuilder;
import org.openmrs.module.billing.pay1.Pay1Privileges;
import org.openmrs.module.billing.pay1.Pay1Reconciliation;
import org.openmrs.module.billing.pay1.Pay1Sender;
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

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth Pay1 (2026-12-20): the lab's "Create Pay1 bill" ({@link LabBillByLab}).
 * <ul>
 * <li>GET /ws/rest/v1/billing/api/lab-bill?order=UUID : the tests of that test's visit with their
 * prices, the total not billed yet, and whether the user may create the bill</li>
 * <li>POST /ws/rest/v1/billing/api/lab-bill {"order": UUID} : one bill for those tests, sent to
 * Pay1 straight away</li>
 * </ul>
 * Users see only tests of the PHC they logged in at (superusers: all).
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + CashierResourceController.BILLING_NAMESPACE + "/api/lab-bill")
public class LabBillRestController extends BaseRestController {
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> preview(@RequestParam("order") final String orderUuid) {
		requireLogin();
		if (!Context.getAuthenticatedUser().isSuperUser() && !Context.hasPrivilege(PrivilegeConstants.VIEW_BILLS)
		        && !Context.hasPrivilege("Get Orders")) {
			return error(HttpStatus.FORBIDDEN, "Seeing test prices needs the privilege \"Get Orders\"");
		}
		final Location scope = Context.getAuthenticatedUser().isSuperUser() ? null : Context.getUserContext().getLocation();
		return Pay1Privileges.run(() -> {
			Order order = Context.getOrderService().getOrderByUuid(StringUtils.trimToEmpty(orderUuid));
			ResponseEntity<Object> refused = check(order, scope);
			if (refused != null) {
				return refused;
			}
			return new ResponseEntity<Object>(LabBillByLab.preview(order), HttpStatus.OK);
		});
	}
	
	@RequestMapping(method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> create(@RequestBody Map<String, Object> body) {
		requireLogin();
		if (!LabBillByLab.mayCreate()) {
			return error(HttpStatus.FORBIDDEN,
			    "Only the lab (privilege \"" + LabBillByLab.LAB_PRIVILEGE + "\") or a cashier can create the lab bill");
		}
		final Location scope = Context.getAuthenticatedUser().isSuperUser() ? null : Context.getUserContext().getLocation();
		final String orderUuid = body == null || body.get("order") == null ? "" : String.valueOf(body.get("order")).trim();
		final List<String> only = new ArrayList<>();
		if (body != null && body.get("orders") instanceof Collection) {
			for (Object o : (Collection<?>) body.get("orders")) {
				only.add(String.valueOf(o));
			}
		}
		Order order = Pay1Privileges.run(() -> Context.getOrderService().getOrderByUuid(orderUuid));
		ResponseEntity<Object> refused = Pay1Privileges.run(() -> check(order, scope));
		if (refused != null) {
			return refused;
		}
		try {
			Bill bill = LabBillByLab.create(order, only);
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("uuid", bill.getUuid());
			out.put("receiptNumber", bill.getReceiptNumber());
			out.put("invoiceId", Pay1BillBuilder.invoiceId(bill));
			out.put("status", String.valueOf(bill.getStatus()));
			out.put("total", bill.getTotal());
			out.put("tests", bill.getLineItems().size());
			Pay1Invoice sent = Pay1Sender.sendNowIfPay1Visit(bill);
			if (sent != null) {
				Map<String, Object> pay1 = new LinkedHashMap<>();
				pay1.put("status", String.valueOf(sent.getStatus()));
				pay1.put("invoiceId", sent.getInvoiceId());
				pay1.put("amount", sent.getAmount());
				pay1.put("problem", sent.getLastError());
				out.put("pay1", pay1);
			}
			return new ResponseEntity<Object>(out, HttpStatus.CREATED);
		}
		catch (IllegalArgumentException | IllegalStateException e) {
			return error(HttpStatus.BAD_REQUEST, e.getMessage());
		}
		catch (APIException e) {
			return error(HttpStatus.BAD_REQUEST, plain(e.getMessage()));
		}
	}
	
	/** A validation message without OpenMRS's "failed to validate with reason:" prefix. */
	static String plain(String message) {
		String m = StringUtils.defaultString(message);
		int i = m.indexOf("failed to validate with reason:");
		return (i >= 0 ? m.substring(i + "failed to validate with reason:".length()) : m).trim();
	}
	
	/** A refusal when the order is not a test the user may see, else null. */
	private static ResponseEntity<Object> check(Order order, Location scope) {
		if (order == null || !(org.openmrs.api.db.hibernate.HibernateUtil
		        .getRealObjectFromProxy(order) instanceof org.openmrs.TestOrder)) {
			return error(HttpStatus.NOT_FOUND, "No such lab test");
		}
		Location at = order.getEncounter() != null ? order.getEncounter().getLocation() : null;
		if (scope != null && at != null && !Pay1Reconciliation.inScope(at, scope)) {
			return error(HttpStatus.FORBIDDEN, "This test belongs to another PHC");
		}
		return null;
	}
	
	private static void requireLogin() {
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
