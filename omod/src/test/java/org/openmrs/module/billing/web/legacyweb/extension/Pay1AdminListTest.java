package org.openmrs.module.billing.web.legacyweb.extension;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.Map;

import org.junit.Test;

/**
 * 2026-12-21: Administration > Pay1 (MediHealth): the "New bill sound" link is for the system admin
 * only; without a logged-in user there are only the two Pay1 links.
 */
public class Pay1AdminListTest {
	
	@Test
	public void showsTheSoundLinkToTheSystemAdminOnly() {
		Map<String, String> links = new Pay1AdminList().getLinks();
		assertEquals(2, links.size());
		assertFalse(links.containsKey(Pay1AdminList.BILL_SOUND_PAGE));
		assertEquals("spa/bill-sound", Pay1AdminList.BILL_SOUND_PAGE);
	}
}
