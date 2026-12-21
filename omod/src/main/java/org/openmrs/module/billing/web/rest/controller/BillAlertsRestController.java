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

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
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
 * <p>
 * 2026-12-21: the sound itself. Both answers above carry "sound": the uploaded sound's version, or
 * null for the app's built-in chime. GET /sound plays it; GET /sound/info describes it; POST /sound
 * (JSON {name, data: the file in base64}) and DELETE /sound (back to the built-in chime) are for
 * the system admin only, as the sound is the same for every PHC.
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
				out.put("sound", BillAlertSound.version());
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
			out.put("sound", BillAlertSound.version());
			return new ResponseEntity<Object>(out, HttpStatus.OK);
		});
	}
	
	/** The uploaded sound, for everyone who hears new bills (404 when the built-in chime is used). */
	@RequestMapping(value = "/sound", method = RequestMethod.GET)
	public void sound(HttpServletResponse response) throws IOException {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!mayHear()) {
			writeError(response, HttpStatus.FORBIDDEN, "Only staff who handle bills get the new bill sound");
			return;
		}
		Map<String, Object> info = BillAlertSound.info();
		if (info == null) {
			writeError(response, HttpStatus.NOT_FOUND, "No sound uploaded: the built-in chime is used");
			return;
		}
		byte[] data = Files.readAllBytes(BillAlertSound.file().toPath());
		String type = BillAlertSound.typeOf(data);
		response.setStatus(HttpServletResponse.SC_OK);
		response.setContentType(type == null ? "application/octet-stream" : type);
		response.setContentLength(data.length);
		response.setHeader("Cache-Control", "private, max-age=86400");
		response.setHeader("X-Content-Type-Options", "nosniff");
		response.getOutputStream().write(data);
		response.flushBuffer();
	}
	
	/** What sound is used now, and whether this user may change it. */
	@RequestMapping(value = "/sound/info", method = RequestMethod.GET)
	@ResponseBody
	public ResponseEntity<Object> soundInfo() {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!mayHear() && !mayChangeSound()) {
			return error(HttpStatus.FORBIDDEN, "Only staff who handle bills get the new bill sound");
		}
		return new ResponseEntity<Object>(describe(BillAlertSound.info()), HttpStatus.OK);
	}
	
	/** The system admin uploads the sound everyone hears: JSON {name, data: the file in base64}. */
	@RequestMapping(value = "/sound", method = RequestMethod.POST)
	@ResponseBody
	public ResponseEntity<Object> uploadSound(HttpServletRequest request) throws IOException {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!mayChangeSound()) {
			return error(HttpStatus.FORBIDDEN, "Only the system admin can change the new bill sound");
		}
		BillAlertSound.Upload up = BillAlertSound.upload(readAtMost(request.getInputStream(), BillAlertSound.MAX_BODY + 1));
		if (up.refusal != null) {
			return error(HttpStatus.BAD_REQUEST, up.refusal);
		}
		Map<String, Object> saved = BillAlertSound.save(up.data, up.name, Context.getAuthenticatedUser());
		return new ResponseEntity<Object>(describe(saved), HttpStatus.CREATED);
	}
	
	/** Back to the app's built-in chime. */
	@RequestMapping(value = "/sound", method = RequestMethod.DELETE)
	@ResponseBody
	public ResponseEntity<Object> removeSound() throws IOException {
		if (!Context.isAuthenticated()) {
			throw new APIAuthenticationException("Log in first");
		}
		if (!mayChangeSound()) {
			return error(HttpStatus.FORBIDDEN, "Only the system admin can change the new bill sound");
		}
		BillAlertSound.remove(Context.getAuthenticatedUser());
		return new ResponseEntity<Object>(describe(null), HttpStatus.OK);
	}
	
	/** The sound is the same for every PHC, so only the system admin may change it. */
	static boolean mayChangeSound() {
		return Context.getAuthenticatedUser().isSuperUser();
	}
	
	private static Map<String, Object> describe(Map<String, Object> info) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("custom", info != null);
		out.put("name", info == null ? null : info.get("name"));
		out.put("type", info == null ? null : info.get("type"));
		out.put("size", info == null ? null : info.get("size"));
		out.put("uploadedBy", info == null ? null : info.get("uploadedBy"));
		out.put("uploadedAt", info == null ? null : info.get("uploadedAt"));
		out.put("version", info == null ? null : info.get("version"));
		out.put("maxBytes", BillAlertSound.MAX_BYTES);
		out.put("canChange", mayChangeSound());
		return out;
	}
	
	/** Reads the body, but no more than {@code limit} bytes (a bigger body is refused as too big). */
	static byte[] readAtMost(InputStream in, int limit) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		int n;
		while (out.size() < limit && (n = in.read(buf, 0, Math.min(buf.length, limit - out.size()))) != -1) {
			out.write(buf, 0, n);
		}
		return out.toByteArray();
	}
	
	private static void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
		response.setStatus(status.value());
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"error\":\"" + message.replace("\"", "'") + "\"}");
		response.flushBuffer();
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
