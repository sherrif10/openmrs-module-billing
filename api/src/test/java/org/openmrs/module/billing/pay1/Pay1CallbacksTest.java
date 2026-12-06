package org.openmrs.module.billing.pay1;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Pay1 step 4: the callback queue only takes plausible references and cannot be flooded. */
public class Pay1CallbacksTest {
	
	@Test
	public void takesInvoiceIdsAndReferencesOnly() {
		Pay1Callbacks.take(Pay1Callbacks.MAX);
		assertTrue(Pay1Callbacks.request("MH-0251-9"));
		assertTrue(Pay1Callbacks.request("OGWYQ5W3GMDKZW55"));
		assertFalse(Pay1Callbacks.request(" "));
		assertFalse(Pay1Callbacks.request("x'; drop table bill;--"));
		assertFalse(Pay1Callbacks.request("A" + new String(new char[80]).replace('\0', 'B')));
		assertEquals(2, Pay1Callbacks.take(10).size());
		assertEquals(0, Pay1Callbacks.size());
	}
	
	@Test
	public void bounded() {
		Pay1Callbacks.take(Pay1Callbacks.MAX);
		for (int i = 0; i < Pay1Callbacks.MAX + 50; i++) {
			Pay1Callbacks.request("MH-" + i);
		}
		assertEquals(Pay1Callbacks.MAX, Pay1Callbacks.size());
		Pay1Callbacks.take(Pay1Callbacks.MAX);
	}
}
