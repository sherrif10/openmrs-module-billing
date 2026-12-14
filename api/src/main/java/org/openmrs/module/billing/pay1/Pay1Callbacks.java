package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;

import java.util.Iterator;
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
