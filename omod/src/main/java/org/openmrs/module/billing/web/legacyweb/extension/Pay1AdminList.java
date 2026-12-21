package org.openmrs.module.billing.web.legacyweb.extension;

import org.openmrs.User;
import org.openmrs.api.context.Context;
import org.openmrs.module.Extension;
import org.openmrs.module.web.extension.AdministrationSectionExt;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MediHealth: the "Pay1" section on the legacy UI's Administration page, with the Pay1 connection
 * and bills page and the reconciliation.
 * <p>
 * 2026-12-21: and "New bill sound" (the new app's page where the system admin sets the sound staff
 * hear for new bills), for the system admin only, like that page's card on System Administration.
 */
public class Pay1AdminList extends AdministrationSectionExt {
	
	@Override
	public Extension.MEDIA_TYPE getMediaType() {
		return Extension.MEDIA_TYPE.html;
	}
	
	@Override
	public String getTitle() {
		return "billing.pay1.admin.title";
	}
	
	@Override
	public String getRequiredPrivilege() {
		return "Manage Global Properties";
	}
	
	@Override
	public Map<String, String> getLinks() {
		Map<String, String> links = new LinkedHashMap<>();
		links.put("module/billing/pay1.form", "billing.pay1.admin.connection");
		links.put("module/billing/pay1.form?view=reconciliation", "billing.pay1.admin.reconciliation");
		if (isSystemAdmin()) {
			links.put(BILL_SOUND_PAGE, "billing.pay1.admin.billSound");
		}
		return links;
	}
	
	/** The new app's "New bill sound" page (System Administration > New bill sound). */
	static final String BILL_SOUND_PAGE = "spa/bill-sound";
	
	static boolean isSystemAdmin() {
		try {
			User user = Context.isAuthenticated() ? Context.getAuthenticatedUser() : null;
			return user != null && user.isSuperUser();
		}
		catch (RuntimeException e) {
			return false; // no user context (e.g. outside a request)
		}
	}
}
