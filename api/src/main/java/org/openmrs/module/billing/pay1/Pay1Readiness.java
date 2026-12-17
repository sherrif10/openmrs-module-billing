package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MediHealth (Pay1 gap F, 2026-12-11): the go-live check of Administration > Pay1. It lists what
 * still has to change before real patients pay through Pay1: test mode, connection, automatic
 * sending, the payment notice address, departments (on QA every service type goes to the test
 * department PHARMACY) and, per PHC, its own Biller ID, login and terminal ID (QA terminal IDs are
 * "MH-...-TEST" values). It only reads; it never changes a setting.
 * <p>
 * The check works on plain values ({@link Inputs}) so it can be tested without a server.
 */
public class Pay1Readiness {
	
	public static final String BAD = "bad";
	
	public static final String WARN = "warn";
	
	/** What the check looks at. */
	public static class Inputs {
		
		public boolean testMode;
		
		public String settingsProblem;
		
		public String baseUrl;
		
		public String callbackUrl;
		
		public boolean autoSend;
		
		public boolean useGeneralBiller;
		
		public String generalBillerId;
		
		/** our service types in use: key -> label */
		public Map<String, String> types = new LinkedHashMap<>();
		
		/** service type key -> Pay1 department */
		public Map<String, String> departments = new LinkedHashMap<>();
		
		public String defaultDepartment;
		
		public List<Phc> phcs = new ArrayList<>();
	}
	
	/** One PHC (a location with cash points). */
	public static class Phc {
		
		public String uuid;
		
		public String name;
		
		public String ownBillerId;
		
		public String terminalId;
		
		public boolean ownLogin;
		
		/** 2026-12-17: takes payment through Pay1 only (no cash). */
		public boolean pay1Only;
		
		public Phc(String uuid, String name, String ownBillerId, String terminalId, boolean ownLogin) {
			this.uuid = uuid;
			this.name = name;
			this.ownBillerId = StringUtils.trimToNull(ownBillerId);
			this.terminalId = StringUtils.trimToNull(terminalId);
			this.ownLogin = ownLogin;
		}
	}
	
	/** A terminal ID that is clearly not a real one (QA uses "MH-ALAFARA-TEST" and the like). */
	static boolean looksLikeTest(String value) {
		if (value == null) {
			return false;
		}
		String v = value.toUpperCase(Locale.ROOT);
		return v.contains("TEST") || v.contains("DEMO") || v.contains("SAMPLE") || v.contains("DUMMY");
	}
	
	/**
	 * The report: {ready, problems, issues: [{level, text}], phcs: [{uuid, name, biller, login,
	 * terminal, ready, notes}]}. ready is true only when nothing is "bad", globally or at any PHC.
	 */
	public static Map<String, Object> check(Inputs in) {
		List<Map<String, String>> issues = new ArrayList<>();
		if (in.testMode) {
			issue(issues, BAD,
			    "Test mode is on: Pay1 is simulated, nothing reaches Pay1 and no money moves. Switch it off in Connection settings for real use.");
		}
		if (in.settingsProblem != null) {
			issue(issues, BAD, "Connection settings: " + in.settingsProblem);
		}
		if (in.baseUrl != null && !in.baseUrl.toLowerCase(Locale.ROOT).startsWith("https://")) {
			issue(issues, BAD, "The Pay1 address does not start with https://, so the login would travel unprotected.");
		}
		if (!in.autoSend) {
			issue(issues, WARN, "Automatic sending is off: bills reach Pay1 only when staff press Send.");
		}
		if (in.callbackUrl == null) {
			issue(issues, WARN,
			    "No payment notice address: MediHealth learns of payments only by asking Pay1 every minute. Set it in Sending bills to Pay1 and give it to Pay1.");
		}
		if (in.useGeneralBiller) {
			issue(issues, WARN, "A PHC without its own Biller ID uses the general one (" + Pay1Mapping.USE_GENERAL_BILLER
			        + " = true). Pay1 said each facility has its own Biller ID.");
		}
		departments(in, issues);
		
		List<Map<String, Object>> phcs = new ArrayList<>();
		int phcProblems = 0;
		for (Phc p : in.phcs) {
			List<String> notes = new ArrayList<>();
			boolean bad = false;
			String biller;
			if (p.ownBillerId != null) {
				biller = "own";
			} else if (in.useGeneralBiller && StringUtils.isNotBlank(in.generalBillerId)) {
				biller = "general";
				notes.add("Uses the general Biller ID: ask Pay1 for this facility's own.");
			} else {
				biller = "missing";
				bad = true;
				notes.add("No Pay1 Biller ID: its bills cannot go to Pay1 and Pay1 cannot be chosen at Start visit.");
			}
			String terminal;
			if (p.terminalId == null) {
				terminal = "missing";
				notes.add("No terminal ID: bills are sent without one.");
			} else if (looksLikeTest(p.terminalId)) {
				terminal = "test";
				bad = true;
				notes.add("The terminal ID \"" + p.terminalId
				        + "\" is a test value: put the ID of the facility's real Pay1 terminal.");
			} else {
				terminal = "set";
			}
			if (!p.pay1Only) {
				bad = true;
				notes.add(
				    "Still takes cash: tick \"Pay1 only (no cash)\" in Departments and terminals (cash is not allowed).");
			}
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("uuid", p.uuid);
			row.put("name", p.name);
			row.put("biller", biller);
			row.put("login", p.ownLogin ? "own" : "general");
			row.put("terminal", terminal);
			row.put("cash", p.pay1Only ? "pay1Only" : "allowed");
			row.put("ready", !bad);
			row.put("notes", notes);
			phcs.add(row);
			if (bad) {
				phcProblems++;
			}
		}
		
		int problems = phcProblems;
		for (Map<String, String> i : issues) {
			if (BAD.equals(i.get("level"))) {
				problems++;
			}
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("ready", problems == 0);
		out.put("problems", problems);
		out.put("issues", issues);
		out.put("phcs", phcs);
		return out;
	}
	
	/**
	 * Service types without a department are a problem; one department for everything, or consultations
	 * and lab tests under a pharmacy department, is a warning (that is how QA is set up for testing).
	 */
	private static void departments(Inputs in, List<Map<String, String>> issues) {
		List<String> unmapped = new ArrayList<>();
		Set<String> used = new LinkedHashSet<>();
		List<String> underPharmacy = new ArrayList<>();
		String def = StringUtils.trimToNull(in.defaultDepartment);
		for (Map.Entry<String, String> t : in.types.entrySet()) {
			String own = StringUtils.trimToNull(in.departments.get(t.getKey()));
			String dept = own != null ? own : def;
			if (dept == null) {
				unmapped.add(t.getValue());
				continue;
			}
			used.add(dept.toUpperCase(Locale.ROOT));
			String label = StringUtils.defaultString(t.getValue()).toLowerCase(Locale.ROOT);
			boolean drugs = Pay1Mapping.STOCK_ITEM.equals(t.getKey()) || label.contains("drug") || label.contains("pharm")
			        || label.contains("medic");
			if (!drugs && dept.toUpperCase(Locale.ROOT).contains("PHARM")) {
				underPharmacy.add(t.getValue());
			}
		}
		if (!unmapped.isEmpty()) {
			issue(issues, BAD, "No Pay1 department for: " + StringUtils.join(unmapped, ", ")
			        + ". Bills with these services cannot go to Pay1.");
		}
		if (used.size() == 1 && in.types.size() > 1) {
			issue(issues, WARN, "Every service type goes to the same Pay1 department (" + used.iterator().next()
			        + "). Ask Pay1 which department (revenue head) each one belongs to.");
		} else if (!underPharmacy.isEmpty()) {
			issue(issues, WARN, "These go to a pharmacy department: " + StringUtils.join(underPharmacy, ", ")
			        + ". Check with Pay1 that this is right.");
		}
	}
	
	private static void issue(List<Map<String, String>> issues, String level, String text) {
		Map<String, String> i = new LinkedHashMap<>();
		i.put("level", level);
		i.put("text", text);
		issues.add(i);
	}
}
