package org.openmrs.module.billing.advice;

import org.openmrs.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.AfterReturningAdvice;

import java.lang.reflect.Method;

/**
 * MediHealth (Pay1 gap H, 2026-12-11): when the lab rejects a test (fulfiller status DECLINED, the
 * Laboratory app's "Reject lab request"), or the test is stopped or voided, it comes off its
 * grouped lab bill if that bill has not reached Pay1 and nobody paid on it
 * ({@link LabBills#dropTest}). Never makes the lab's action fail.
 */
public class LabTestStoppedAdvice implements AfterReturningAdvice {
	
	private static final Logger log = LoggerFactory.getLogger(LabTestStoppedAdvice.class);
	
	static final String REJECTED = "Rejected by the lab";
	
	static final String STOPPED = "Test stopped";
	
	static final String VOIDED = "Test order voided";
	
	@Override
	public void afterReturning(Object returnValue, Method method, Object[] args, Object target) {
		try {
			Order order = stoppedOrder(method.getName(), args);
			if (order != null) {
				if (org.openmrs.api.db.hibernate.HibernateUtil
				        .getRealObjectFromProxy(order) instanceof org.openmrs.DrugOrder) {
					// MediHealth Pay1 (17 Dec 2026): a drug billed at signing comes off its unsent bill too
					DrugBillsAtSigning.drop(order, DrugBillsAtSigning.STOPPED);
				} else {
					LabBills.dropTest(order, reasonFor(method.getName()));
				}
			}
		}
		catch (RuntimeException e) {
			log.error("Could not tidy the bill of a stopped test: {}", e.getMessage(), e);
		}
	}
	
	/** The test this OrderService call rejected, stopped or voided, or null. */
	static Order stoppedOrder(String method, Object[] args) {
		if (args == null || args.length == 0 || !(args[0] instanceof Order)) {
			return null;
		}
		Order order = (Order) args[0];
		switch (method) {
			case "updateOrderFulfillerStatus":
				return args.length >= 2 && args[1] == Order.FulfillerStatus.DECLINED ? order : null;
			case "discontinueOrder":
			case "voidOrder":
				return order;
			case "saveOrder":
			case "saveRetrospectiveOrder":
				return order.getAction() == Order.Action.DISCONTINUE ? order.getPreviousOrder() : null;
			default:
				return null;
		}
	}
	
	static String reasonFor(String method) {
		if ("updateOrderFulfillerStatus".equals(method)) {
			return REJECTED;
		}
		return "voidOrder".equals(method) ? VOIDED : STOPPED;
	}
}
