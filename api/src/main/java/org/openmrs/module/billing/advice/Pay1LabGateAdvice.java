package org.openmrs.module.billing.advice;

import org.openmrs.Order;
import org.openmrs.api.APIException;
import org.openmrs.module.billing.pay1.Pay1LabGate;
import org.openmrs.module.billing.pay1.Pay1Privileges;
import org.springframework.aop.MethodBeforeAdvice;

import java.lang.reflect.Method;

/**
 * MediHealth (terminal flow, 2026-12-10): applies {@link Pay1LabGate} when the lab picks a test
 * (OrderService.updateOrderFulfillerStatus to IN_PROGRESS, which the Laboratory app's "Pick lab
 * request" does through the REST fulfillerdetails resource). The bill lookup runs with billing
 * privileges, as lab users do not need to see bills to be told a test is unpaid.
 */
public class Pay1LabGateAdvice implements MethodBeforeAdvice {
	
	@Override
	public void before(Method method, Object[] args, Object target) {
		if (!"updateOrderFulfillerStatus".equals(method.getName()) || args == null || args.length < 2
		        || !(args[0] instanceof Order) || args[1] != Order.FulfillerStatus.IN_PROGRESS) {
			return;
		}
		final Order order = (Order) args[0];
		String refusal = Pay1Privileges.run(() -> Pay1LabGate.refusal(order));
		if (refusal != null) {
			throw new APIException(refusal);
		}
	}
}
