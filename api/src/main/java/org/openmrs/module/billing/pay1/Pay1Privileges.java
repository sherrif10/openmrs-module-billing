package org.openmrs.module.billing.pay1;

import org.openmrs.api.context.Context;

import java.util.function.Supplier;

/**
 * MediHealth: runs Pay1 work for a pharmacy or lab user (send a bill, check a payment) with the
 * billing privileges it needs for that call only. The caller must already have decided that the
 * user may do it (logged in at the bill's PHC, bill on a Pay1 visit).
 */
public final class Pay1Privileges {
	
	static final String[] PRIVILEGES = { "View Cashier Bills", "Manage Cashier Bills", "View Cashier Metadata",
	        "Get Global Properties", "Get Visits", "Get Visit Attribute Types", "Get Patients", "Get People",
	        "Get Person Attribute Types", "Get Identifier Types", "Get Encounters", "Get Orders", "Get Locations",
	        "Get Concepts", "Get Providers", "App: stockmanagement.stockItems" };
	
	private Pay1Privileges() {
	}
	
	public static <T> T run(Supplier<T> work) {
		for (String privilege : PRIVILEGES) {
			Context.addProxyPrivilege(privilege);
		}
		try {
			return work.get();
		}
		finally {
			for (String privilege : PRIVILEGES) {
				Context.removeProxyPrivilege(privilege);
			}
		}
	}
}
