package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MediHealth: references named in Pay1 callbacks, waiting to be checked by the "MediHealth Pay1
 * sync" task. The callback endpoint only adds a reference here (no login, no database); the task
 * then asks Pay1 itself, so a forged callback can never mark a bill paid. Bounded, so it cannot be
 * flooded.
 */
public final class Pay1Callbacks {
	
	static final int MAX = 1000;
	
	private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();
	
	private Pay1Callbacks() {
	}
	
	/** @return false when the reference is unusable or the queue is full */
	public static boolean request(String reference) {
		String r = StringUtils.trimToNull(reference);
		if (r == null || r.length() > 64 || !r.matches("[A-Za-z0-9_.|-]+") || PENDING.size() >= MAX) {
			return false;
		}
		PENDING.add(r);
		return true;
	}
	
	/**
	 * Field names (lower case, letters and digits only) that can name the bill in a Pay1 notice: our
	 * invoiceID ("Bill ID") or Pay1's own reference. Pay1 writes them as billerID-style, PascalCase or
	 * with spaces, so "BillID", "Bill ID", "billId" and "bill_id" all match. paymentReference is the
	 * payment's reference, not the bill's, and is left out.
	 */
	static final Set<String> BILL_FIELDS = new HashSet<>(Arrays.asList("invoiceid", "billid", "reference", "invoiceno",
	    "invoicenumber", "billno", "billnumber", "transactionreference", "txnreference", "pay1reference"));
	
	/**
	 * Every value in a Pay1 notice that can name the bill, from the top level and from objects inside
	 * it (e.g. "data"), at most two levels deep, without duplicates.
	 */
	public static List<String> referencesIn(Object body) {
		List<String> out = new ArrayList<>();
		collect(body, out, 0);
		return out;
	}
	
	private static void collect(Object o, List<String> out, int depth) {
		if (!(o instanceof Map) || depth > 2) {
			return;
		}
		for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
			Object v = e.getValue();
			if (v instanceof Map) {
				collect(v, out, depth + 1);
				continue;
			}
			String key = String.valueOf(e.getKey()).toLowerCase().replaceAll("[^a-z0-9]", "");
			if (v == null || v instanceof Collection || !BILL_FIELDS.contains(key)) {
				continue;
			}
			String s = StringUtils.trimToNull(String.valueOf(v));
			if (s != null && !out.contains(s)) {
				out.add(s);
			}
		}
	}
	
	/** Takes up to {@code limit} queued references. */
	static Set<String> take(int limit) {
		Set<String> out = new java.util.LinkedHashSet<>();
		for (Iterator<String> it = PENDING.iterator(); it.hasNext() && out.size() < limit;) {
			out.add(it.next());
			it.remove();
		}
		return out;
	}
	
	static int size() {
		return PENDING.size();
	}
}
