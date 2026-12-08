package org.openmrs.module.billing.web.rest.controller;

import org.openmrs.Concept;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.advice.PriceUnits;
import org.openmrs.module.billing.api.BillableServiceService;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.web.rest.controller.base.CashierResourceController;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.openmrs.module.webservices.rest.web.v1_0.controller.BaseRestController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-12-08): "Price per" unit of billable services.
 * <ul>
 * <li>GET /ws/rest/v1/billing/api/price-units : {units: [{uuid, display}], services: {serviceUuid:
 * {uuid, display}}}</li>
 * <li>POST /ws/rest/v1/billing/api/price-units {"service": UUID, "unit": UUID or null} (Manage
 * Cashier Metadata)</li>
 * </ul>
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + CashierResourceController.BILLING_NAMESPACE
        + "/api/price-units")
public class PriceUnitsRestController extends BaseRestController {
	
	static final String MANAGE = "Manage Cashier Metadata";
	
	@RequestMapping(method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> get() {
		requireAuthenticated();
		List<Map<String, Object>> units = new ArrayList<>();
		for (Concept c : PriceUnits.allowed()) {
			units.add(unit(c));
		}
		Map<String, Object> services = new LinkedHashMap<>();
		for (Map.Entry<String, Concept> e : PriceUnits.all().entrySet()) {
			services.put(e.getKey(), unit(e.getValue()));
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("units", units);
		out.put("services", services);
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	@RequestMapping(method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> set(@RequestBody Map<String, Object> body) {
		requireAuthenticated();
		if (!Context.getAuthenticatedUser().isSuperUser() && !Context.hasPrivilege(MANAGE)
		        && !Context.hasPrivilege(PharmacyBillRestController.DISPENSE_PRIVILEGE)) {
			return error(HttpStatus.FORBIDDEN, "Only pharmacy or billing administrators can set the price unit");
		}
		BillableService service = Context.getService(BillableServiceService.class)
		        .getBillableServiceByUuid(String.valueOf(body.get("service")));
		if (service == null) {
			return error(HttpStatus.NOT_FOUND, "No billable service " + body.get("service"));
		}
		Object u = body.get("unit");
		Concept unit = null;
		if (u != null && !String.valueOf(u).isEmpty()) {
			unit = Context.getConceptService().getConceptByUuid(String.valueOf(u));
			if (unit == null) {
				return error(HttpStatus.BAD_REQUEST, "No unit " + u);
			}
		}
		try {
			PriceUnits.set(service, unit);
		}
		catch (IllegalArgumentException e) {
			return error(HttpStatus.BAD_REQUEST, e.getMessage());
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("service", service.getUuid());
		out.put("unit", unit == null ? null : unit(unit));
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	private static Map<String, Object> unit(Concept c) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("uuid", c.getUuid());
		m.put("display", c.getDisplayString());
		return m;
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
