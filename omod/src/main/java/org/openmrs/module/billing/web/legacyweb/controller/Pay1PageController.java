package org.openmrs.module.billing.web.legacyweb.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

/**
 * MediHealth: the Pay1 page in the legacy UI (Administration &gt; Pay1). The page itself (pay1.jsp)
 * checks the privileges and reads everything from the Pay1 REST API.
 */
@Controller
public class Pay1PageController {
	
	public static final String PAGE = "/module/billing/pay1.form";
	
	@RequestMapping(value = PAGE, method = RequestMethod.GET)
	public String page() {
		return "/module/billing/pay1";
	}
}
