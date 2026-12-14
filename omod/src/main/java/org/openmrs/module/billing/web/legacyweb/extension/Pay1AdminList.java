package org.openmrs.module.billing.web.legacyweb.extension;

import org.openmrs.module.Extension;
import org.openmrs.module.web.extension.AdministrationSectionExt;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MediHealth: the "Pay1" section on the legacy UI's Administration page, with the Pay1 connection
 * and bills page and the reconciliation.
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
		return links;
	}
}
