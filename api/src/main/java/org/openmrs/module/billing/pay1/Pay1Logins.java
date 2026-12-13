package org.openmrs.module.billing.pay1;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.openmrs.GlobalProperty;
import org.openmrs.Location;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.util.Security;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MediHealth (Pay1 gap F, 2026-12-11): a PHC's own Pay1 login, for when Pay1 gives each facility
 * its own account (Pay1 said biller IDs are per facility, "possibly with per-facility logins"). A
 * PHC without one uses the general login of the connection settings.
 * <p>
 * Kept in global property {@value #LOGINS} as JSON {phc uuid: {username, password}}; passwords are
 * encrypted with the server's OpenMRS key and are never sent back to a browser.
 */
public class Pay1Logins {
	
	public static final String LOGINS = "billing.pay1.loginMap";
	
	private static final ObjectMapper JSON = new ObjectMapper();
	
	/** phc uuid -> {username, password (encrypted)} */
	private Map<String, Map<String, String>> logins = new LinkedHashMap<>();
	
	public static Pay1Logins load() {
		Pay1Logins l = new Pay1Logins();
		l.logins = read(Context.getAdministrationService().getGlobalProperty(LOGINS));
		return l;
	}
	
	static Map<String, Map<String, String>> read(String json) {
		Map<String, Map<String, String>> out = new LinkedHashMap<>();
		if (StringUtils.isBlank(json)) {
			return out;
		}
		try {
			Map<String, Map<String, String>> parsed = JSON.readValue(json,
			    new TypeReference<LinkedHashMap<String, Map<String, String>>>() {});
			for (Map.Entry<String, Map<String, String>> e : parsed.entrySet()) {
				Map<String, String> v = e.getValue();
				if (StringUtils.isNotBlank(e.getKey()) && v != null && StringUtils.isNotBlank(v.get("username"))) {
					Map<String, String> clean = new LinkedHashMap<>();
					clean.put("username", v.get("username").trim());
					clean.put("password", StringUtils.trimToEmpty(v.get("password")));
					out.put(e.getKey().trim(), clean);
				}
			}
		}
		catch (IOException e) {
			// a hand-edited, broken value: behave as "no own logins" rather than break billing
		}
		return out;
	}
	
	/** The PHC's own login (walking up the location tree), or null: {username, password (plain)}. */
	public String[] loginFor(Location location) {
		for (Location l = location; l != null; l = l.getParentLocation()) {
			Map<String, String> v = logins.get(l.getUuid());
			if (v != null && StringUtils.isNotBlank(v.get("username")) && StringUtils.isNotBlank(v.get("password"))) {
				return new String[] { v.get("username"), Security.decrypt(v.get("password")) };
			}
		}
		return null;
	}
	
	/** True when this location or a parent has its own login (nothing is decrypted). */
	public boolean hasOwnLogin(Location location) {
		for (Location l = location; l != null; l = l.getParentLocation()) {
			if (passwordSaved(l.getUuid()) && StringUtils.isNotBlank(usernameOf(l.getUuid()))) {
				return true;
			}
		}
		return false;
	}
	
	/** Exactly this PHC's own login (no parents), or null: {username, password (plain)}. */
	public String[] ownLogin(String phcUuid) {
		Map<String, String> v = phcUuid == null ? null : logins.get(phcUuid);
		if (v == null || StringUtils.isBlank(v.get("username")) || StringUtils.isBlank(v.get("password"))) {
			return null;
		}
		return new String[] { v.get("username"), Security.decrypt(v.get("password")) };
	}
	
	/** The username of the PHC's own login, or null (for screens: never the password). */
	public String usernameOf(String phcUuid) {
		Map<String, String> v = logins.get(phcUuid);
		return v == null ? null : v.get("username");
	}
	
	public boolean passwordSaved(String phcUuid) {
		Map<String, String> v = logins.get(phcUuid);
		return v != null && StringUtils.isNotBlank(v.get("password"));
	}
	
	/**
	 * Sets a PHC's own login: a blank username removes it; a blank password keeps the saved one (only
	 * while the username stays the same, so a saved password never goes to another account).
	 */
	public void set(String phcUuid, String username, String password) {
		String user = StringUtils.trimToNull(username);
		if (StringUtils.isBlank(phcUuid)) {
			return;
		}
		if (user == null) {
			logins.remove(phcUuid.trim());
			return;
		}
		Map<String, String> old = logins.get(phcUuid.trim());
		String stored;
		if (StringUtils.isNotBlank(password)) {
			stored = Security.encrypt(password);
		} else if (old != null && user.equals(old.get("username"))) {
			stored = old.get("password");
		} else {
			stored = "";
		}
		Map<String, String> v = new LinkedHashMap<>();
		v.put("username", user);
		v.put("password", StringUtils.defaultString(stored));
		logins.put(phcUuid.trim(), v);
	}
	
	public void save() {
		AdministrationService as = Context.getAdministrationService();
		GlobalProperty gp = as.getGlobalPropertyObject(LOGINS);
		if (gp == null) {
			gp = new GlobalProperty(LOGINS, null,
			        "MediHealth Pay1: a PHC's own Pay1 login (JSON, passwords encrypted); PHCs without one use the general login");
		}
		try {
			gp.setPropertyValue(JSON.writeValueAsString(logins));
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
		as.saveGlobalProperty(gp);
	}
	
	Map<String, Map<String, String>> raw() {
		return logins;
	}
}
