package org.openmrs.module.billing.web.rest.controller;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.BillService;
import org.openmrs.module.billing.api.BillableServiceService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.CashPointService;
import org.openmrs.module.billing.api.base.PagingInfo;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillableService;
import org.openmrs.module.billing.api.model.CashPoint;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.search.BillSearch;
import org.openmrs.module.billing.api.search.BillableServiceSearch;
import org.openmrs.module.billing.api.search.CashPointSearch;
import org.openmrs.module.billing.pay1.Pay1BillBuilder;
import org.openmrs.module.billing.pay1.Pay1Callbacks;
import org.openmrs.module.billing.pay1.Pay1Checker;
import org.openmrs.module.billing.pay1.Pay1Client;
import org.openmrs.module.billing.pay1.Pay1Logins;
import org.openmrs.module.billing.pay1.Pay1Mapping;
import org.openmrs.module.billing.pay1.Pay1OnlyPhcs;
import org.openmrs.module.billing.pay1.Pay1Privileges;
import org.openmrs.module.billing.pay1.Pay1Readiness;
import org.openmrs.module.billing.pay1.Pay1Reconciliation;
import org.openmrs.module.billing.pay1.Pay1Sender;
import org.openmrs.module.billing.pay1.Pay1Sending;
import org.openmrs.module.billing.pay1.Pay1Simulator;
import org.openmrs.module.billing.pay1.Pay1Status;
import org.openmrs.module.billing.pay1.Pay1VisitFees;
import org.openmrs.module.billing.pay1.Pay1Visits;
import org.openmrs.module.billing.api.model.PaymentMode;
import org.openmrs.module.billing.pay1.Pay1Settings;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-11-25): Pay1One connection settings and test, for the page
 * /medihealth/moduleResources/billing/pay1.html. Admins only (privilege "Manage Global
 * Properties").
 * <ul>
 * <li>GET /ws/rest/v1/billing/api/pay1/settings : address, username, billerID, whether a password
 * is saved</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/settings : save (a blank password keeps the saved one)</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/test : test the saved settings, or the typed ones without
 * saving</li>
 * <li>GET /ws/rest/v1/billing/api/pay1/readiness : the go-live check (what still has to change
 * before real use; gap F, 2026-12-11)</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/lookup {"reference"} : the status of one Pay1
 * transaction</li>
 * <li>GET/POST /ws/rest/v1/billing/api/pay1/sending : automatic sending (on/off, from when,
 * delay)</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/send {"bill"} : hand one bill to Pay1 now</li>
 * <li>GET /ws/rest/v1/billing/api/pay1/invoices ?status=&amp;limit= : bills handed to Pay1, newest
 * first</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/check {"invoice"} : ask Pay1 now whether a bill was
 * paid</li>
 * <li>POST /ws/rest/v1/billing/api/pay1/callback : Pay1's payment notice (no login). It only queues
 * a check; the bill is marked paid only after Pay1 itself confirms it.</li>
 * <li>GET /ws/rest/v1/billing/api/pay1/status ?bill= | ?patient= : Pay1 payment status for staff
 * screens (privilege "View Cashier Bills", not admin)</li>
 * <li>GET /ws/rest/v1/billing/api/pay1/reconciliation ?from=&amp;to=&amp;location=&amp;format=csv :
 * Pay1 reconciliation (admin: all PHCs; "View Cashier Bills": the login PHC only)</li>
 * </ul>
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + CashierResourceController.BILLING_NAMESPACE + "/api/pay1")
public class Pay1RestController extends BaseRestController {
	
	static final String PRIVILEGE = "Manage Global Properties";
	
	@RequestMapping(value = "/settings", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> getSettings() {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		return new ResponseEntity<Object>(describe(Pay1Settings.load()), HttpStatus.OK);
	}
	
	@RequestMapping(value = "/settings", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> saveSettings(@RequestBody Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1Settings s = merged(body);
		if (StringUtils.isBlank(s.getBaseUrl()) || !s.getBaseUrl().toLowerCase().startsWith("https://")) {
			return error(HttpStatus.BAD_REQUEST, "The Pay1 address must start with https://");
		}
		Pay1Settings toSave = new Pay1Settings();
		toSave.setBaseUrl(s.getBaseUrl());
		toSave.setUsername(s.getUsername());
		toSave.setBillerId(s.getBillerId());
		toSave.setPassword(str(body.get("password")));
		toSave.save();
		if (body.containsKey("testMode")) {
			setGlobal(Pay1Simulator.TEST_MODE, String.valueOf(Boolean.parseBoolean(String.valueOf(body.get("testMode")))),
			    "MediHealth: true = Pay1 TEST MODE (QA only): Pay1 calls are simulated, nothing reaches Pay1");
		}
		return new ResponseEntity<Object>(describe(Pay1Settings.load()), HttpStatus.OK);
	}
	
	@RequestMapping(value = "/test", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> test(@RequestBody(required = false) Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Map<String, Object> typed = body == null ? Collections.<String, Object> emptyMap() : body;
		if (str(typed.get("phc")) != null) {
			return testPhcLogin(typed);
		}
		Pay1Settings saved = Pay1Settings.load();
		Pay1Settings s = merged(typed);
		boolean otherPlace = !StringUtils.equalsIgnoreCase(s.getBaseUrl(), saved.getBaseUrl())
		        || !StringUtils.equals(s.getUsername(), saved.getUsername());
		if (otherPlace && str(typed.get("password")) == null) {
			// never send the saved password to an address or account it was not saved for
			return error(HttpStatus.BAD_REQUEST, "You changed the address or username: type the password too");
		}
		return tested(s);
	}
	
	/**
	 * Gap F: tests one PHC's own Pay1 login (body {phc, username?, password?}); a blank password uses
	 * the saved one, but only for the same username.
	 */
	private ResponseEntity<Object> testPhcLogin(Map<String, Object> typed) {
		org.openmrs.Location phc = Context.getLocationService().getLocationByUuid(str(typed.get("phc")));
		if (phc == null) {
			return error(HttpStatus.BAD_REQUEST, "Unknown PHC");
		}
		Pay1Logins logins = Pay1Logins.load();
		String savedUser = logins.usernameOf(phc.getUuid());
		String user = typed.containsKey("username") ? str(typed.get("username")) : savedUser;
		String password = str(typed.get("password"));
		if (user == null) {
			return error(HttpStatus.BAD_REQUEST, "Type " + phc.getName() + "'s Pay1 username first");
		}
		if (password == null) {
			String[] own = logins.ownLogin(phc.getUuid());
			if (own == null || !user.equals(own[0])) {
				return error(HttpStatus.BAD_REQUEST, "Type " + phc.getName() + "'s Pay1 password too");
			}
			password = own[1];
		}
		Pay1Settings s = Pay1Settings.load();
		s.setUsername(user);
		s.setPassword(password);
		s.setBillerId(Pay1Mapping.load().billerToUse(phc, s.getBillerId()));
		ResponseEntity<Object> r = tested(s);
		@SuppressWarnings("unchecked")
		Map<String, Object> out = (Map<String, Object>) r.getBody();
		out.put("phc", phc.getName());
		return r;
	}
	
	private static ResponseEntity<Object> tested(Pay1Settings s) {
		Pay1Client client = new Pay1Client(s);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("address", s.getBaseUrl());
		out.put("merchant", s.merchantCode());
		out.put("billerId", s.getBillerId());
		
		Pay1Client.Result depts = client.get("/departments/fetch");
		out.put("connected", depts.ok());
		out.put("check", Pay1Client.summary(depts));
		if (depts.ok()) {
			out.put("departments", pick(depts, "departmentName"));
			Pay1Client.Result services = client.get("/services/fetch");
			out.put("services", services.ok() ? pick(services, "serviceName") : null);
			out.put("servicesCheck", Pay1Client.summary(services));
		}
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	@RequestMapping(value = "/lookup", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> lookup(@RequestBody Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		String reference = str(body.get("reference"));
		if (reference == null) {
			return error(HttpStatus.BAD_REQUEST, "Type a Pay1 reference or an invoice ID");
		}
		Map<String, Object> req = new LinkedHashMap<>();
		req.put("paymentType", "INVOICE");
		req.put("reference", reference);
		Pay1Client.Result r = new Pay1Client(Pay1Settings.load()).post("/emr/initialize/txn/validate", req);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("reference", reference);
		out.put("check", Pay1Client.summary(r));
		out.put("transaction", r.ok() && r.body != null ? r.body.get("data") : null);
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/**
	 * The saved settings with whatever the page typed on top; a blank password means "use the saved
	 * one".
	 */
	private static Pay1Settings merged(Map<String, Object> body) {
		Pay1Settings s = Pay1Settings.load();
		if (body.containsKey("baseUrl")) {
			s.setBaseUrl(str(body.get("baseUrl")));
		}
		if (body.containsKey("username")) {
			s.setUsername(str(body.get("username")));
		}
		if (body.containsKey("billerId")) {
			s.setBillerId(str(body.get("billerId")));
		}
		if (str(body.get("password")) != null) {
			s.setPassword(str(body.get("password")));
		}
		return s;
	}
	
	private static Map<String, Object> describe(Pay1Settings s) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("baseUrl", s.getBaseUrl());
		out.put("username", s.getUsername());
		out.put("billerId", s.getBillerId());
		out.put("passwordSaved", StringUtils.isNotBlank(s.getPassword()));
		out.put("merchant", s.merchantCode());
		out.put("problem", s.problem());
		out.put("testMode", Pay1Simulator.isOn());
		return out;
	}
	
	@SuppressWarnings("unchecked")
	private static List<String> pick(Pay1Client.Result r, String field) {
		List<String> names = new ArrayList<>();
		Object data = r.body == null ? null : r.body.get("data");
		if (data instanceof List) {
			for (Object row : (List<Object>) data) {
				if (row instanceof Map && ((Map<String, Object>) row).get(field) != null) {
					names.add(String.valueOf(((Map<String, Object>) row).get(field)));
				}
			}
		}
		return names;
	}
	
	// ---- Step 2: mapping (service type -> Pay1 department, PHC -> terminal) and bill preview ----
	
	@RequestMapping(value = "/mapping", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> getMapping() {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1Mapping m = Pay1Mapping.load();
		Map<String, Object> out = new LinkedHashMap<>();
		List<Map<String, Object>> typeList = serviceTypes();
		for (Map<String, Object> t : typeList) {
			t.put("pay1Department", m.getDepartments().get(t.get("key")));
		}
		out.put("types", typeList);
		
		Pay1Logins logins = Pay1Logins.load();
		Map<String, String> pay1Only = Pay1OnlyPhcs.load();
		List<Map<String, Object>> phcList = new ArrayList<>();
		for (Map.Entry<org.openmrs.Location, List<String>> e : phcsWithCashPoints().entrySet()) {
			String uuid = e.getKey().getUuid();
			Map<String, Object> p = new LinkedHashMap<>();
			p.put("uuid", uuid);
			p.put("name", e.getKey().getName());
			p.put("cashPoints", e.getValue());
			p.put("terminalId", m.getTerminals().get(uuid));
			p.put("billerId", m.getBillers().get(uuid));
			// gap F: the PHC's own Pay1 login; the password itself never leaves the server
			p.put("loginUsername", logins.usernameOf(uuid));
			p.put("loginPasswordSaved", logins.passwordSaved(uuid));
			// 2026-12-17: Pay1 only (no cash) at this PHC, since when (UTC)
			p.put("pay1OnlySince", pay1Only.get(uuid));
			phcList.add(p);
		}
		out.put("phcs", phcList);
		out.put("defaultDepartment", m.getDefaultDepartment());
		out.put("channelName", m.getChannelName());
		out.put("useGeneralBiller", m.isUseGeneralBiller());
		// 2026-12-17: registration / revisit fees paid at Records through Pay1
		out.put("visitFees", Pay1VisitFees.load());
		List<Map<String, Object>> feeServices = new ArrayList<>();
		for (BillableService s : Context.getService(BillableServiceService.class)
		        .getBillableServices(new BillableServiceSearch(), null)) {
			Map<String, Object> f = new LinkedHashMap<>();
			f.put("uuid", s.getUuid());
			f.put("name", s.getName());
			f.put("type", s.getServiceType() != null ? s.getServiceType().getDisplayString() : null);
			feeServices.add(f);
		}
		out.put("feeServices", feeServices);
		
		// Pay1's own departments, to pick from (needs a working connection)
		Pay1Client.Result depts = new Pay1Client(Pay1Settings.load()).get("/departments/fetch");
		out.put("pay1Departments", depts.ok() ? pick(depts, "departmentName") : null);
		out.put("pay1Check", Pay1Client.summary(depts));
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/** Our service types (drugs from stock first), each {key, label, services}. */
	private static List<Map<String, Object>> serviceTypes() {
		Map<String, Map<String, Object>> types = new LinkedHashMap<>();
		Map<String, Object> stock = new LinkedHashMap<>();
		stock.put("key", Pay1Mapping.STOCK_ITEM);
		stock.put("label", "Drugs billed from stock");
		stock.put("services", null);
		types.put(Pay1Mapping.STOCK_ITEM, stock);
		BillableServiceSearch search = new BillableServiceSearch();
		for (BillableService s : Context.getService(BillableServiceService.class).getBillableServices(search, null)) {
			String key = s.getServiceType() != null ? s.getServiceType().getUuid() : Pay1Mapping.NO_TYPE;
			Map<String, Object> t = types.get(key);
			if (t == null) {
				t = new LinkedHashMap<>();
				t.put("key", key);
				t.put("label", s.getServiceType() != null ? s.getServiceType().getDisplayString() : "Services with no type");
				t.put("services", 0);
				types.put(key, t);
			}
			t.put("services", (Integer) t.get("services") + 1);
		}
		return new ArrayList<>(types.values());
	}
	
	/** PHCs = the locations of the cash points, each with its cash point names. */
	private static Map<org.openmrs.Location, List<String>> phcsWithCashPoints() {
		Map<org.openmrs.Location, List<String>> phcs = new LinkedHashMap<>();
		for (CashPoint cp : Context.getService(CashPointService.class).getCashPoints(CashPointSearch.builder().build(),
		    null)) {
			if (cp.getLocation() != null) {
				phcs.computeIfAbsent(cp.getLocation(), k -> new ArrayList<>()).add(cp.getName());
			}
		}
		return phcs;
	}
	
	/** Gap F (2026-12-11): the go-live check: what still has to change before real patients pay. */
	@RequestMapping(value = "/readiness", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> readiness() {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1Settings settings = Pay1Settings.load();
		Pay1Mapping m = Pay1Mapping.load();
		Pay1Logins logins = Pay1Logins.load();
		Map<String, String> pay1Only = Pay1OnlyPhcs.load();
		Pay1Readiness.Inputs in = new Pay1Readiness.Inputs();
		in.testMode = Pay1Simulator.isOn();
		in.settingsProblem = settings.problem();
		in.baseUrl = settings.getBaseUrl();
		in.callbackUrl = Pay1Sending.callbackUrl();
		in.autoSend = Pay1Sending.load().isAutoSend();
		in.useGeneralBiller = m.isUseGeneralBiller();
		in.generalBillerId = settings.getBillerId();
		for (Map<String, Object> t : serviceTypes()) {
			in.types.put(String.valueOf(t.get("key")), String.valueOf(t.get("label")));
		}
		in.departments.putAll(m.getDepartments());
		in.defaultDepartment = m.getDefaultDepartment();
		for (org.openmrs.Location phc : phcsWithCashPoints().keySet()) {
			Pay1Readiness.Phc row = new Pay1Readiness.Phc(phc.getUuid(), phc.getName(), m.billerFor(phc), m.terminalFor(phc),
			        logins.hasOwnLogin(phc));
			row.pay1Only = pay1Only.containsKey(phc.getUuid());
			in.phcs.add(row);
		}
		return new ResponseEntity<Object>(Pay1Readiness.check(in), HttpStatus.OK);
	}
	
	@RequestMapping(value = "/mapping", method = RequestMethod.POST)
	@ResponseBody
	@SuppressWarnings("unchecked")
	public ResponseEntity<Object> saveMapping(@RequestBody Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1Mapping m = Pay1Mapping.load();
		if (body.get("departments") instanceof Map) {
			m.setDepartments(strings((Map<String, Object>) body.get("departments")));
		}
		if (body.get("terminals") instanceof Map) {
			m.setTerminals(strings((Map<String, Object>) body.get("terminals")));
		}
		if (body.get("billers") instanceof Map) {
			m.setBillers(strings((Map<String, Object>) body.get("billers")));
		}
		if (body.containsKey("defaultDepartment")) {
			m.setDefaultDepartment(str(body.get("defaultDepartment")));
		}
		if (body.containsKey("channelName")) {
			m.setChannelName(str(body.get("channelName")));
		}
		if (body.get("useGeneralBiller") instanceof Boolean) {
			m.setUseGeneralBiller((Boolean) body.get("useGeneralBiller"));
		}
		// 2026-12-17: PHCs that take payment through Pay1 only (no cash); checked before anything is saved
		Map<String, String> pay1Only = null;
		if (body.get("pay1Only") instanceof List) {
			List<String> on = new ArrayList<>();
			for (Object o : (List<Object>) body.get("pay1Only")) {
				String uuid = str(o);
				if (uuid == null) {
					continue;
				}
				org.openmrs.Location phc = Context.getLocationService().getLocationByUuid(uuid);
				if (phc == null) {
					return error(HttpStatus.BAD_REQUEST, "Unknown PHC");
				}
				if (m.billerToUse(phc, Pay1Settings.load().getBillerId()) == null) {
					return error(HttpStatus.BAD_REQUEST, Pay1OnlyPhcs.NO_BILLER.replace("{phc}", phc.getName()));
				}
				on.add(uuid);
			}
			pay1Only = Pay1OnlyPhcs.switched(Pay1OnlyPhcs.load(), on, new java.util.Date());
		} else if (!Pay1OnlyPhcs.load().isEmpty()) {
			// the Biller IDs changed without the ticks: a Pay1-only PHC must keep a Biller ID
			for (String uuid : Pay1OnlyPhcs.load().keySet()) {
				org.openmrs.Location phc = Context.getLocationService().getLocationByUuid(uuid);
				if (phc != null && m.billerToUse(phc, Pay1Settings.load().getBillerId()) == null) {
					return error(HttpStatus.BAD_REQUEST, Pay1OnlyPhcs.NO_BILLER.replace("{phc}", phc.getName()));
				}
			}
		}
		String[] fees = null;
		if (body.get("visitFees") instanceof Map) {
			Map<String, Object> vf = (Map<String, Object>) body.get("visitFees");
			fees = new String[] { str(vf.get(Pay1VisitFees.REGISTRATION)), str(vf.get(Pay1VisitFees.REVISIT)) };
			for (String uuid : fees) {
				if (uuid != null
				        && Context.getService(BillableServiceService.class).getBillableServiceByUuid(uuid) == null) {
					return error(HttpStatus.BAD_REQUEST, "Unknown fee service");
				}
			}
		}
		m.save();
		if (pay1Only != null) {
			Pay1OnlyPhcs.save(pay1Only);
		}
		if (fees != null) {
			Pay1VisitFees.save(fees[0], fees[1]);
		}
		if (body.get("logins") instanceof Map) {
			// gap F: {phc uuid: {username, password}}; a blank password keeps the saved one for the same username
			Pay1Logins logins = Pay1Logins.load();
			for (Map.Entry<String, Object> e : ((Map<String, Object>) body.get("logins")).entrySet()) {
				Map<String, Object> v = e.getValue() instanceof Map ? (Map<String, Object>) e.getValue()
				        : Collections.<String, Object> emptyMap();
				logins.set(e.getKey(), str(v.get("username")), str(v.get("password")));
			}
			logins.save();
		}
		return getMapping();
	}
	
	/** Recent bills to preview, newest first; ?q= a receipt number or part of a patient name. */
	@RequestMapping(value = "/bills", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> bills(@RequestParam(value = "q", required = false) String q) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		final org.openmrs.Location scope = seesAllPhcs() ? null : Context.getUserContext().getLocation();
		if (scope == null && !seesAllPhcs()) {
			return error(HttpStatus.FORBIDDEN, "Log in at your PHC to see its bills");
		}
		BillService service = Context.getService(BillService.class);
		List<Bill> found = new ArrayList<>();
		String query = StringUtils.trimToNull(q);
		if (query != null) {
			Bill byReceipt = service.getBillByReceiptNumber(query);
			if (byReceipt != null) {
				found.add(byReceipt);
			} else {
				BillSearch search = new BillSearch();
				search.setPatientName(query);
				found.addAll(service.getBills(search, new PagingInfo(1, 25)));
			}
		} else {
			found.addAll(service.getBills(new BillSearch(), new PagingInfo(1, 25)));
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (Bill b : found) {
			if (scope != null && !Pay1Privileges.run(() -> Pay1Status.inScope(b, scope))) {
				continue;
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("uuid", b.getUuid());
			row.put("receiptNumber", b.getReceiptNumber());
			row.put("patient",
			    b.getPatient() != null && b.getPatient().getPersonName() != null
			            ? b.getPatient().getPersonName().getFullName()
			            : null);
			row.put("cashPoint", b.getCashPoint() != null ? b.getCashPoint().getName() : null);
			row.put("status", String.valueOf(b.getStatus()));
			row.put("total", b.getTotal());
			row.put("dateCreated", b.getDateCreated());
			out.add(row);
		}
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/** What would be sent to Pay1 for one bill, with problems and warnings. Nothing is sent. */
	@RequestMapping(value = "/preview", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> preview(@RequestParam("bill") String billUuid) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Bill bill = Context.getService(BillService.class).getBillByUuid(billUuid);
		if (bill == null) {
			return error(HttpStatus.NOT_FOUND, "No bill " + billUuid);
		}
		if (!seesAllPhcs()) {
			ResponseEntity<Object> outside = Pay1Privileges.run(() -> checkPhc(bill));
			if (outside != null) {
				return outside;
			}
		}
		Pay1BillBuilder.Built built = new Pay1BillBuilder(Pay1Settings.load(), Pay1Mapping.load()).build(bill);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("bill", billUuid);
		out.put("receiptNumber", bill.getReceiptNumber());
		out.put("billTotal", bill.getTotal());
		out.put("ready", built.ready());
		out.put("problems", built.problems);
		out.put("warnings", built.warnings);
		out.put("pay1Request", built.body);
		PaymentMode visitMode = Pay1Visits.paymentModeOf(bill);
		out.put("visitPaymentMethod", visitMode == null ? null : visitMode.getName());
		out.put("pay1Visit", visitMode != null && Pay1Visits.PAY1_PAYMENT_MODE_UUID.equals(visitMode.getUuid()));
		Pay1Invoice sent = Context.getService(Pay1InvoiceService.class).getPay1InvoiceByBill(bill);
		out.put("pay1Invoice", sent == null ? null : invoice(sent));
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/** Automatic sending: on/off, from when (old bills are never sent) and how long a bill waits. */
	@RequestMapping(value = "/sending", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> getSending() {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		return new ResponseEntity<Object>(describe(Pay1Sending.load()), HttpStatus.OK);
	}
	
	@RequestMapping(value = "/sending", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> saveSending(@RequestBody Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1Sending s = Pay1Sending.load();
		if (body.containsKey("autoSend")) {
			s.setAutoSend(Boolean.parseBoolean(String.valueOf(body.get("autoSend"))));
		}
		if (body.containsKey("sendFrom")) {
			String from = str(body.get("sendFrom"));
			if (from != null && from.contains("T")) {
				from = from.replace('T', ' ');
			}
			if (from != null && Pay1Sending.parse(from) == null) {
				return error(HttpStatus.BAD_REQUEST, "\"Send bills created from\" must look like 2026-12-05 14:30");
			}
			s.setSendFrom(from == null ? null : Pay1Sending.parse(from));
		}
		if (body.containsKey("delayMinutes")) {
			try {
				s.setDelayMinutes(Integer.parseInt(String.valueOf(body.get("delayMinutes")).trim()));
			}
			catch (NumberFormatException e) {
				return error(HttpStatus.BAD_REQUEST, "The waiting time must be a whole number of minutes");
			}
		}
		if (body.containsKey("expiryDays")) {
			try {
				s.setExpiryDays(Integer.parseInt(String.valueOf(body.get("expiryDays")).trim()));
			}
			catch (NumberFormatException e) {
				return error(HttpStatus.BAD_REQUEST, "Expiry must be a whole number of days");
			}
		}
		if (body.containsKey("callbackUrl")) {
			String cb = str(body.get("callbackUrl"));
			if (cb != null && !cb.toLowerCase().startsWith("https://")) {
				return error(HttpStatus.BAD_REQUEST, "The callback address must start with https://");
			}
			Pay1Sending.saveCallbackUrl(cb);
		}
		if (s.isAutoSend() && Pay1Settings.load().problem() != null) {
			return error(HttpStatus.BAD_REQUEST, "Save working connection settings first: " + Pay1Settings.load().problem());
		}
		s.save();
		return new ResponseEntity<Object>(describe(Pay1Sending.load()), HttpStatus.OK);
	}
	
	/**
	 * Hands one bill to Pay1 now (or returns what Pay1 already holds for it). Administrators may send
	 * any bill (of their login PHC, unless superuser); pharmacy and lab users ("View Cashier Bills", or
	 * "Get Orders" for the lab) only an unpaid bill of a Pay1 visit at the PHC they logged in at ("Send
	 * to Pay1 now" / "Send again").
	 */
	@RequestMapping(value = "/send", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> send(@RequestBody Map<String, Object> body) {
		requireLogin();
		final boolean admin = isAdmin();
		if (!admin && !canUseStaffActions()) {
			return error(HttpStatus.FORBIDDEN, "Sending a bill to Pay1 needs the privilege \"View Cashier Bills\"");
		}
		final Bill bill = admin ? Context.getService(BillService.class).getBillByUuid(str(body.get("bill")))
		        : Pay1Privileges.run(() -> Context.getService(BillService.class).getBillByUuid(str(body.get("bill"))));
		if (bill == null) {
			return error(HttpStatus.NOT_FOUND, "No bill " + body.get("bill"));
		}
		if (admin) {
			if (!seesAllPhcs()) {
				ResponseEntity<Object> denied = Pay1Privileges.run(() -> checkPhc(bill));
				if (denied != null) {
					return denied;
				}
			}
			try {
				return new ResponseEntity<Object>(invoice(new Pay1Sender().send(bill)), HttpStatus.OK);
			}
			catch (IllegalStateException e) {
				return error(HttpStatus.BAD_REQUEST, e.getMessage());
			}
		}
		return Pay1Privileges.run(() -> {
			ResponseEntity<Object> denied = checkPhc(bill);
			if (denied != null) {
				return denied;
			}
			if (!Pay1Visits.isPay1Visit(bill)) {
				return error(HttpStatus.BAD_REQUEST, "This visit is not paid with Pay1, so its bills do not go to Pay1");
			}
			if (Pay1Settings.load().problem() != null) {
				return error(HttpStatus.BAD_REQUEST, "Pay1 is not connected yet: ask the administrator");
			}
			Pay1Invoice existing = Context.getService(Pay1InvoiceService.class).getPay1InvoiceByBill(bill);
			if (existing != null && existing.getStatus() == Pay1InvoiceStatus.FAILED
			        && recently(existing.getDateChanged())) {
				return new ResponseEntity<Object>(invoice(existing), HttpStatus.OK); // just tried: no double click
			}
			try {
				return new ResponseEntity<Object>(invoice(new Pay1Sender().send(bill)), HttpStatus.OK);
			}
			catch (IllegalStateException e) {
				return error(HttpStatus.BAD_REQUEST, e.getMessage());
			}
		});
	}
	
	@RequestMapping(value = "/invoices", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> invoices(@RequestParam(value = "status", required = false) String status,
	        @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		Pay1InvoiceStatus st = null;
		if (StringUtils.isNotBlank(status)) {
			try {
				st = Pay1InvoiceStatus.valueOf(status.trim().toUpperCase());
			}
			catch (IllegalArgumentException e) {
				return error(HttpStatus.BAD_REQUEST, "Unknown status " + status);
			}
		}
		final org.openmrs.Location scope = seesAllPhcs() ? null : Context.getUserContext().getLocation();
		if (scope == null && !seesAllPhcs()) {
			return error(HttpStatus.FORBIDDEN, "Log in at your PHC to see its Pay1 bills");
		}
		final Pay1InvoiceStatus wanted = st;
		return Pay1Privileges.run(() -> {
			List<Map<String, Object>> out = new ArrayList<>();
			for (Pay1Invoice i : Context.getService(Pay1InvoiceService.class).getPay1Invoices(wanted, null,
			    Math.max(1, Math.min(limit, 500)))) {
				if (scope == null || Pay1Status.inScope(i.getBill(), scope)) {
					out.add(invoice(i));
				}
			}
			return new ResponseEntity<Object>(out, HttpStatus.OK);
		});
	}
	
	/**
	 * Asks Pay1 now whether one bill was paid ("Check payment now"). Administrators may check any bill
	 * (of their login PHC, unless superuser); pharmacy and lab users a bill of the PHC they logged in
	 * at, at most once every {@value #RECHECK_SECONDS} seconds per bill.
	 */
	@RequestMapping(value = "/check", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> check(@RequestBody Map<String, Object> body) {
		requireLogin();
		final boolean admin = isAdmin();
		if (!admin && !canUseStaffActions()) {
			return error(HttpStatus.FORBIDDEN, "Checking a Pay1 payment needs the privilege \"View Cashier Bills\"");
		}
		final String ref = str(body.get("invoice"));
		final Pay1Invoice invoice = admin ? findInvoice(ref) : Pay1Privileges.run(() -> findInvoice(ref));
		if (invoice == null) {
			return error(HttpStatus.NOT_FOUND, "No Pay1 bill " + body.get("invoice"));
		}
		if (admin) {
			if (!seesAllPhcs()) {
				ResponseEntity<Object> denied = Pay1Privileges.run(() -> checkPhc(invoice.getBill()));
				if (denied != null) {
					return denied;
				}
			}
			return new ResponseEntity<Object>(invoice(new Pay1Checker().check(invoice)), HttpStatus.OK);
		}
		return Pay1Privileges.run(() -> {
			ResponseEntity<Object> denied = checkPhc(invoice.getBill());
			if (denied != null) {
				return denied;
			}
			if (recently(invoice.getDateLastChecked())) {
				return new ResponseEntity<Object>(invoice(invoice), HttpStatus.OK); // asked moments ago
			}
			return new ResponseEntity<Object>(invoice(new Pay1Checker().check(invoice)), HttpStatus.OK);
		});
	}
	
	private static Pay1Invoice findInvoice(String ref) {
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Invoice invoice = service.getPay1InvoiceByUuid(ref);
		return invoice != null ? invoice : service.getPay1InvoiceByInvoiceId(ref);
	}
	
	/**
	 * Pay1's payment notice. No login: it only queues the invoiceID/reference it names for the sync
	 * task, which then asks Pay1 itself; nothing in the notice is trusted or stored. Always answered in
	 * JSON (also to a browser) with HTTP 200 (Pay1 retries a notice that is not acknowledged). When a
	 * bill it names has expired in MediHealth the answer also says "Bill Expired" (Pay1: cancelling
	 * unpaid bills is the EMR's job).
	 */
	@RequestMapping(value = "/callback", method = { RequestMethod.POST, RequestMethod.GET }, produces = "application/json")
	@ResponseBody
	public ResponseEntity<Object> callback(@RequestBody(required = false) Map<String, Object> body,
	        @RequestParam(value = "invoiceID", required = false) String invoiceIdParam,
	        @RequestParam(value = "reference", required = false) String referenceParam) {
		List<String> candidates = new ArrayList<>();
		for (String p : new String[] { invoiceIdParam, referenceParam }) {
			if (StringUtils.isNotBlank(p) && !candidates.contains(p.trim())) {
				candidates.add(p.trim());
			}
		}
		for (String c : Pay1Callbacks.referencesIn(body)) {
			if (!candidates.contains(c)) {
				candidates.add(c);
			}
		}
		int queued = 0;
		for (String c : candidates) {
			if (Pay1Callbacks.request(c)) {
				queued++;
			}
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("received", true);
		out.put("queued", queued);
		String answer = candidates.isEmpty() ? null : payableAnswer(candidates);
		if (Pay1Status.BILL_EXPIRED.equals(answer)) {
			out.put("status", answer);
			out.put("message", answer);
		}
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/**
	 * For Pay1 before it takes a payment: can this bill still be paid? No login; answers only a status
	 * word ("Pending", "Completed", "Reversed", "Bill Expired", "Not found"), never patient details.
	 * ?invoiceID= (our bill, e.g. MH-0495-2) or ?reference= (Pay1's), or the same in a JSON body.
	 */
	@RequestMapping(value = "/validate", method = { RequestMethod.POST, RequestMethod.GET }, produces = "application/json")
	@ResponseBody
	public ResponseEntity<Object> validateForPay1(@RequestBody(required = false) Map<String, Object> body,
	        @RequestParam(value = "invoiceID", required = false) String invoiceIdParam,
	        @RequestParam(value = "reference", required = false) String referenceParam) {
		List<String> candidates = new ArrayList<>();
		for (String p : new String[] { invoiceIdParam, referenceParam }) {
			if (StringUtils.isNotBlank(p)) {
				candidates.add(p.trim());
			}
		}
		candidates.addAll(Pay1Callbacks.referencesIn(body));
		Map<String, Object> out = new LinkedHashMap<>();
		if (candidates.isEmpty()) {
			out.put("status", "Not found");
			out.put("message", "Give the invoiceID");
			return new ResponseEntity<Object>(out, HttpStatus.BAD_REQUEST);
		}
		String answer = payableAnswer(candidates);
		out.put("invoiceID", candidates.get(0).length() > 64 ? candidates.get(0).substring(0, 64) : candidates.get(0));
		out.put("status", answer);
		out.put("payable", "Pending".equals(answer));
		out.put("message", Pay1Status.BILL_EXPIRED.equals(answer) ? answer
		        : "Pending".equals(answer) ? "Bill can be paid" : "Bill cannot be paid (" + answer + ")");
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/**
	 * The answer for the first named bill MediHealth knows (by invoiceID, else Pay1's reference), or
	 * "Not found". Read-only; runs without a login, so it lends itself only the two read privileges
	 * (bills, and the expiry-days setting).
	 */
	private static final String[] ANSWER_PRIVILEGES = { org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS,
	        org.openmrs.util.PrivilegeConstants.GET_GLOBAL_PROPERTIES };
	
	private static String payableAnswer(List<String> candidates) {
		for (String p : ANSWER_PRIVILEGES) {
			Context.addProxyPrivilege(p);
		}
		try {
			Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
			int days = Pay1Sending.load().getExpiryDays();
			for (String c : candidates) {
				if (c == null || c.length() > 64 || !c.matches("[A-Za-z0-9_.|-]+")) {
					continue;
				}
				Pay1Invoice inv = service.getPay1InvoiceByInvoiceId(c);
				if (inv == null) {
					inv = service.getPay1InvoiceByReference(c);
				}
				if (inv != null) {
					Bill bill = inv.getBill();
					return Pay1Status.payableAnswer(inv, bill != null && Boolean.TRUE.equals(bill.getVoided()), days,
					    new Date());
				}
			}
			return "Not found";
		}
		catch (RuntimeException e) {
			org.slf4j.LoggerFactory.getLogger(Pay1RestController.class).warn("Pay1 bill answer failed: {}", e.getMessage());
			return "Not found";
		}
		finally {
			for (String p : ANSWER_PRIVILEGES) {
				Context.removeProxyPrivilege(p);
			}
		}
	}
	
	/**
	 * Pay1 payment status of a bill (?bill= uuid or receipt number), of a lab test's bill (?order=) or
	 * of a patient's recent bills (?patient=), for the pharmacy and lab screens. Needs "View Cashier
	 * Bills" ("Get Orders" is enough for ?order=, so the lab sees its tests' bills). Users see only
	 * bills of the PHC they logged in at.
	 */
	@RequestMapping(value = "/status", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> status(@RequestParam(value = "bill", required = false) final String billRef,
	        @RequestParam(value = "order", required = false) final String orderUuid,
	        @RequestParam(value = "patient", required = false) final String patientUuid) {
		requireLogin();
		boolean viewBills = Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS);
		if (!viewBills && !(StringUtils.isNotBlank(orderUuid) && Context.hasPrivilege("Get Orders"))) {
			return error(HttpStatus.FORBIDDEN, "Viewing bills needs the privilege \"View Cashier Bills\"");
		}
		final org.openmrs.Location scope = seesAllPhcs() ? null : Context.getUserContext().getLocation();
		if (scope == null && !seesAllPhcs()) {
			return error(HttpStatus.FORBIDDEN, "Log in at your PHC to see its Pay1 bills");
		}
		return Pay1Privileges.run(() -> {
			BillService bills = Context.getService(BillService.class);
			List<Bill> found = new ArrayList<>();
			if (StringUtils.isNotBlank(billRef)) {
				Bill b = bills.getBillByUuid(billRef.trim());
				if (b == null) {
					b = bills.getBillByReceiptNumber(billRef.trim());
				}
				if (b != null) {
					found.add(b);
				}
			} else if (StringUtils.isNotBlank(orderUuid)) {
				org.openmrs.Order order = Context.getOrderService().getOrderByUuid(orderUuid.trim());
				if (order == null) {
					return error(HttpStatus.NOT_FOUND, "No order " + orderUuid);
				}
				found.addAll(Context.getService(Pay1InvoiceService.class).getBillsByOrder(order));
			} else if (StringUtils.isNotBlank(patientUuid)) {
				org.openmrs.Patient patient = Context.getPatientService().getPatientByUuid(patientUuid.trim());
				if (patient == null) {
					return error(HttpStatus.NOT_FOUND, "No patient " + patientUuid);
				}
				found.addAll(bills.getBillsByPatientUuid(patient.getUuid(), new PagingInfo(1, 20)));
			} else {
				return error(HttpStatus.BAD_REQUEST, "Give ?bill=, ?order= or ?patient=");
			}
			List<Map<String, Object>> out = new ArrayList<>();
			for (Bill b : found) {
				if (Pay1Status.inScope(b, scope)) {
					out.add(Pay1Status.of(b));
				}
			}
			return new ResponseEntity<Object>(out, HttpStatus.OK);
		});
	}
	
	/**
	 * 2026-12-17, PHC patient flow: the registration fee (new patient) or revisit fee (returning
	 * patient) of the patient's open visit, and the visit's other Pay1 bills (lab, drugs), for the
	 * patient chart. {visit, due, reason, canCreate, kind, service, serviceName, price, bill, bills}.
	 * Needs "View Cashier Bills"; canCreate = may make the fee bill ("Manage Cashier Bills").
	 */
	@RequestMapping(value = "/visit-fee", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> visitFee(@RequestParam("patient") final String patientUuid) {
		requireLogin();
		if (!Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS)) {
			return error(HttpStatus.FORBIDDEN, "Viewing bills needs the privilege \"View Cashier Bills\"");
		}
		final boolean canCreate = Context.getAuthenticatedUser().isSuperUser()
		        || Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.MANAGE_BILLS);
		final org.openmrs.Location scope = seesAllPhcs() ? null : Context.getUserContext().getLocation();
		return Pay1Privileges.run(() -> {
			org.openmrs.Patient patient = Context.getPatientService().getPatientByUuid(StringUtils.trim(patientUuid));
			if (patient == null) {
				return error(HttpStatus.NOT_FOUND, "No patient " + patientUuid);
			}
			org.openmrs.Visit visit = openVisit(patient);
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("visit", visit != null ? visit.getUuid() : null);
			out.put("canCreate", canCreate);
			if (visit == null) {
				out.put("due", false);
				out.put("reason", "NO_VISIT");
				out.put("bills", Collections.emptyList());
				return new ResponseEntity<Object>(out, HttpStatus.OK);
			}
			Map<String, String> fees = Pay1VisitFees.load();
			String why = Pay1VisitFees.notDue(visit);
			out.put("due", why == null);
			out.put("reason", why);
			Bill feeBill = null;
			if (why == null) {
				out.putAll(Pay1VisitFees.due(visit, fees));
				feeBill = Pay1VisitFees.feeBill(visit, fees);
				out.put("bill", feeBill != null && Pay1Status.inScope(feeBill, scope) ? Pay1Status.of(feeBill) : null);
			}
			List<Map<String, Object>> others = new ArrayList<>();
			if (Pay1Visits.isPay1Visit(visit)) {
				for (Bill b : Context.getService(BillService.class).getBillsByPatientUuid(patient.getUuid(),
				    new PagingInfo(1, 50))) {
					if (Boolean.TRUE.equals(b.getVoided()) || (feeBill != null && feeBill.getId().equals(b.getId()))
					        || !Pay1Status.inScope(b, scope)) {
						continue;
					}
					org.openmrs.Visit of = Pay1Visits.visitOf(b);
					if (of != null && of.getId().equals(visit.getId())) {
						others.add(Pay1Status.of(b));
					}
				}
			}
			out.put("bills", others);
			return new ResponseEntity<Object>(out, HttpStatus.OK);
		});
	}
	
	/**
	 * 2026-12-17: makes the open visit's registration or revisit fee bill (once) and sends it to Pay1
	 * at once, so the patient can pay at the terminal. Body {visit}. Needs "Manage Cashier Bills" and,
	 * for a user who is not a superuser, a visit at the PHC the user logged in at.
	 */
	@RequestMapping(value = "/visit-fee", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> createVisitFee(@RequestBody Map<String, Object> body) {
		requireLogin();
		if (!Context.getAuthenticatedUser().isSuperUser()
		        && !Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.MANAGE_BILLS)) {
			return error(HttpStatus.FORBIDDEN, "Only Records (privilege \"Manage Cashier Bills\") can create the fee bill");
		}
		final org.openmrs.Location scope = seesAllPhcs() ? null : Context.getUserContext().getLocation();
		final String visitUuid = str(body.get("visit"));
		try {
			Object made = Pay1Privileges.run(() -> {
				org.openmrs.Visit visit = visitUuid == null ? null : Context.getVisitService().getVisitByUuid(visitUuid);
				if (visit == null || visit.getStopDatetime() != null || Boolean.TRUE.equals(visit.getVoided())) {
					return error(HttpStatus.NOT_FOUND, "No open visit " + visitUuid);
				}
				if (scope != null && !Pay1Reconciliation.inScope(visit.getLocation(), scope)) {
					return error(HttpStatus.FORBIDDEN, "This visit is at another PHC");
				}
				return Pay1VisitFees.create(visit);
			});
			if (made instanceof ResponseEntity) {
				return (ResponseEntity<Object>) made;
			}
			final Bill bill = (Bill) made;
			Pay1Sender.sendNowIfPay1Visit(bill);
			return new ResponseEntity<Object>(
			        Pay1Privileges
			                .run(() -> Pay1Status.of(Context.getService(BillService.class).getBillByUuid(bill.getUuid()))),
			        HttpStatus.CREATED);
		}
		catch (IllegalArgumentException | IllegalStateException e) {
			return error(HttpStatus.BAD_REQUEST, e.getMessage());
		}
	}
	
	/** The patient's open visit (the latest one started), or null. */
	private static org.openmrs.Visit openVisit(org.openmrs.Patient patient) {
		org.openmrs.Visit found = null;
		for (org.openmrs.Visit v : Context.getVisitService().getActiveVisitsByPatient(patient)) {
			if (Boolean.TRUE.equals(v.getVoided()) || v.getStartDatetime() == null) {
				continue;
			}
			if (found == null || v.getStartDatetime().after(found.getStartDatetime())) {
				found = v;
			}
		}
		return found;
	}
	
	/**
	 * Pharmacy notifications: bills paid on Pay1 at the PHC the user logged in at (every PHC for a
	 * superuser logged in nowhere), newest first. since = epoch milliseconds (default: the last 24
	 * hours, at most 7 days back). Needs "View Cashier Bills".
	 */
	@RequestMapping(value = "/paid", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> paid(@RequestParam(value = "since", required = false) Long since) {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS)) {
			return error(HttpStatus.FORBIDDEN, "Pay1 payment notifications need the privilege \"View Cashier Bills\"");
		}
		org.openmrs.Location scope = Context.getUserContext().getLocation();
		if (scope == null && !Context.getAuthenticatedUser().isSuperUser()) {
			return error(HttpStatus.FORBIDDEN, "Log in at your PHC to see its Pay1 payments");
		}
		long now = System.currentTimeMillis();
		long earliest = now - 7L * 24 * 3600 * 1000;
		long from = since == null ? now - 24L * 3600 * 1000 : Math.max(since, earliest);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("location", scope == null ? null : scope.getName());
		out.put("since", new Date(from));
		out.put("serverTime", new Date(now));
		out.put("payments", org.openmrs.module.billing.pay1.Pay1PaidNotices.since(new Date(from), scope));
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	/**
	 * Pay1 reconciliation for a period (days in the report time zone, "to" included): what Pay1 says
	 * was paid against the Pay1 payments on MediHealth bills, per PHC, with every difference.
	 * Administrators see every PHC (or the one asked for); other staff with "View Cashier Bills" see
	 * only the PHC they logged in at. format=csv downloads it.
	 */
	@RequestMapping(value = "/reconciliation", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> reconciliation(@RequestParam(value = "from", required = false) String fromDay,
	        @RequestParam(value = "to", required = false) String toDay,
	        @RequestParam(value = "location", required = false) String locationUuid,
	        @RequestParam(value = "format", required = false) String format) {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		boolean admin = seesAllPhcs();
		if (!admin && !Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS)
		        && !Context.hasPrivilege(PRIVILEGE)) {
			return error(HttpStatus.FORBIDDEN, "The Pay1 reconciliation needs the privilege \"View Cashier Bills\"");
		}
		org.openmrs.Location scope;
		if (admin) {
			scope = StringUtils.isBlank(locationUuid) ? null
			        : Context.getLocationService().getLocationByUuid(locationUuid.trim());
			if (StringUtils.isNotBlank(locationUuid) && scope == null) {
				return error(HttpStatus.BAD_REQUEST, "No location " + locationUuid);
			}
		} else {
			scope = Context.getUserContext().getLocation();
			if (scope == null) {
				return error(HttpStatus.FORBIDDEN, "Log in at your PHC to see its Pay1 reconciliation");
			}
		}
		java.util.TimeZone zone = Pay1Reconciliation.timeZone();
		String today = Pay1Reconciliation.day(new Date(), zone);
		Date from = Pay1Reconciliation.startOfDay(StringUtils.defaultIfBlank(fromDay, today), zone);
		Date toStart = Pay1Reconciliation
		        .startOfDay(StringUtils.defaultIfBlank(toDay, StringUtils.defaultIfBlank(fromDay, today)), zone);
		if (from == null || toStart == null) {
			return error(HttpStatus.BAD_REQUEST, "Dates must look like 2026-12-06");
		}
		if (toStart.before(from)) {
			return error(HttpStatus.BAD_REQUEST, "\"To\" is before \"From\"");
		}
		Date to = Pay1Reconciliation.plusDays(toStart, 1, zone);
		if (to.getTime() - from.getTime() > Pay1Reconciliation.MAX_DAYS * 24L * 3600 * 1000 + 3600 * 1000) {
			return error(HttpStatus.BAD_REQUEST, "Choose at most " + Pay1Reconciliation.MAX_DAYS + " days");
		}
		Map<String, Object> report = Pay1Reconciliation.build(from, to, scope, zone);
		report.put("limitedToLoginLocation", !admin);
		if ("csv".equalsIgnoreCase(StringUtils.trim(format))) {
			org.springframework.http.HttpHeaders h = new org.springframework.http.HttpHeaders();
			h.set("Content-Type", "text/csv; charset=UTF-8");
			String name = "pay1-reconciliation-" + report.get("from") + "-to-" + report.get("to")
			        + (scope == null ? "" : "-" + scope.getName().replaceAll("[^A-Za-z0-9]+", "-")) + ".csv";
			h.set("Content-Disposition", "attachment; filename=\"" + name + "\"");
			h.set("Cache-Control", "no-store");
			return new ResponseEntity<Object>(
			        Pay1Reconciliation.csv(report).getBytes(java.nio.charset.StandardCharsets.UTF_8), h, HttpStatus.OK);
		}
		return new ResponseEntity<Object>(report, HttpStatus.OK);
	}
	
	/**
	 * QA test mode only: a simulated patient action on Pay1 ("pay", "reverse", "wrongAmount"), followed
	 * by the payment notice Pay1 would send, so the whole confirmation path runs as with the real Pay1.
	 */
	@RequestMapping(value = "/simulate", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> simulate(@RequestBody Map<String, Object> body) {
		ResponseEntity<Object> denied = checkAccess();
		if (denied != null) {
			return denied;
		}
		if (!Pay1Simulator.isOn()) {
			return error(HttpStatus.BAD_REQUEST, "Only in Pay1 test mode (Connection settings)");
		}
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Invoice invoice = service.getPay1InvoiceByUuid(str(body.get("invoice")));
		if (invoice == null) {
			return error(HttpStatus.NOT_FOUND, "No Pay1 bill " + body.get("invoice"));
		}
		String action = StringUtils.defaultIfBlank(str(body.get("action")), "pay");
		Map<String, Object> atPay1 = Pay1Simulator.simulate(invoice.getInvoiceId(), action);
		if (atPay1 == null) {
			return error(HttpStatus.CONFLICT,
			    "The test-mode Pay1 does not hold this bill (it was sent with the real Pay1, or "
			            + "before a restart): send a new bill in test mode");
		}
		boolean queued = Pay1Callbacks.request(invoice.getInvoiceId());
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("action", action);
		out.put("atPay1", atPay1);
		out.put("noticeQueued", queued);
		out.put("message",
		    "Simulated on Pay1; Pay1's payment notice was sent to MediHealth. The bill updates within a minute.");
		return new ResponseEntity<Object>(out, HttpStatus.OK);
	}
	
	private static void setGlobal(String name, String value, String description) {
		org.openmrs.api.AdministrationService as = Context.getAdministrationService();
		org.openmrs.GlobalProperty gp = as.getGlobalPropertyObject(name);
		if (gp == null) {
			gp = new org.openmrs.GlobalProperty(name, null, description);
		}
		gp.setPropertyValue(value);
		as.saveGlobalProperty(gp);
	}
	
	static Map<String, Object> invoice(Pay1Invoice i) {
		Map<String, Object> m = new LinkedHashMap<>();
		Bill b = i.getBill();
		m.put("uuid", i.getUuid());
		m.put("invoiceId", i.getInvoiceId());
		m.put("reference", i.getReference());
		m.put("status", String.valueOf(i.getStatus()));
		m.put("amount", i.getAmount());
		m.put("customerId", i.getCustomerId());
		m.put("customerPhone", i.getCustomerPhone());
		m.put("attempts", i.getAttempts());
		m.put("lastError", i.getLastError());
		m.put("dateCreated", i.getDateCreated());
		m.put("dateSent", i.getDateSent());
		m.put("dateLastChecked", i.getDateLastChecked());
		m.put("datePaid", i.getDatePaid());
		m.put("paymentMethod", i.getPaymentMethod());
		m.put("paymentReference", i.getPaymentReference());
		m.put("bill", b == null ? null : b.getUuid());
		m.put("receiptNumber", b == null ? null : b.getReceiptNumber());
		m.put("billStatus", b == null ? null : String.valueOf(b.getStatus()));
		m.put("billTotal", b == null ? null : b.getTotal());
		m.put("patient",
		    b != null && b.getPatient() != null && b.getPatient().getPersonName() != null
		            ? b.getPatient().getPersonName().getFullName()
		            : null);
		m.put("cashPoint", b != null && b.getCashPoint() != null ? b.getCashPoint().getName() : null);
		PaymentMode mode = b == null ? null : Pay1Visits.paymentModeOf(b);
		m.put("visitPaymentMethod", mode == null ? null : mode.getName());
		return m;
	}
	
	private static Map<String, Object> describe(Pay1Sending s) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("autoSend", s.isAutoSend());
		m.put("sendFrom",
		    s.getSendFrom() == null ? null : new SimpleDateFormat(Pay1Sending.DATE_FORMAT).format(s.getSendFrom()));
		m.put("delayMinutes", s.getDelayMinutes());
		m.put("callbackUrl", Pay1Sending.callbackUrl());
		m.put("expiryDays", s.getExpiryDays());
		return m;
	}
	
	private static Map<String, String> strings(Map<String, Object> in) {
		Map<String, String> out = new LinkedHashMap<>();
		for (Map.Entry<String, Object> e : in.entrySet()) {
			String v = str(e.getValue());
			if (v != null) {
				out.put(e.getKey(), v);
			}
		}
		return out;
	}
	
	private static String str(Object o) {
		return o == null ? null : StringUtils.trimToNull(String.valueOf(o));
	}
	
	/**
	 * Seconds within which a second "Check payment now" / "Send again" is answered without asking Pay1.
	 */
	static final int RECHECK_SECONDS = 10;
	
	private static boolean recently(Date when) {
		return when != null && System.currentTimeMillis() - when.getTime() < RECHECK_SECONDS * 1000L;
	}
	
	private static void requireLogin() {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
	}
	
	private static boolean isAdmin() {
		return Context.getAuthenticatedUser().isSuperUser() || Context.hasPrivilege(PRIVILEGE);
	}
	
	/**
	 * Bills and patients of every PHC: a superuser only. Everyone else, even with "Manage Global
	 * Properties" (the shared "Privilege Level: High" logins have it), sees the PHC they logged in at.
	 */
	private static boolean seesAllPhcs() {
		return Context.getAuthenticatedUser().isSuperUser();
	}
	
	/**
	 * Pharmacy (View Cashier Bills) and lab (Get Orders) users may send and check their PHC's bills.
	 */
	private static boolean canUseStaffActions() {
		return Context.hasPrivilege(org.openmrs.module.billing.api.util.PrivilegeConstants.VIEW_BILLS)
		        || Context.hasPrivilege("Get Orders");
	}
	
	/**
	 * null when the user is logged in at the bill's PHC (any PHC for a superuser logged in nowhere).
	 */
	private static ResponseEntity<Object> checkPhc(Bill bill) {
		org.openmrs.Location scope = Context.getUserContext().getLocation();
		if (scope == null && !Context.getAuthenticatedUser().isSuperUser()) {
			return error(HttpStatus.FORBIDDEN, "Log in at your PHC first");
		}
		if (!Pay1Status.inScope(bill, scope)) {
			return error(HttpStatus.FORBIDDEN, "This bill belongs to another PHC");
		}
		return null;
	}
	
	private static ResponseEntity<Object> checkAccess() {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!Context.getAuthenticatedUser().isSuperUser() && !Context.hasPrivilege(PRIVILEGE)) {
			return error(HttpStatus.FORBIDDEN, "Only administrators can see or change the Pay1 connection");
		}
		return null;
	}
	
	private static ResponseEntity<Object> error(HttpStatus status, String message) {
		Map<String, Object> err = new LinkedHashMap<>();
		err.put("error", message);
		return new ResponseEntity<Object>(err, status);
	}
}
