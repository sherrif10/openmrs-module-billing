package org.openmrs.module.billing.api.model;

import org.junit.Test;
import org.openmrs.OpenmrsObject;
import org.openmrs.util.Reflect;

import java.lang.reflect.Field;

import static org.junit.Assert.assertTrue;

/**
 * Core's RequiredDataAdvice walks every OpenMRS-object collection of a saved object with
 * {@link Reflect#isCollectionField(Field)}. That threw "Don't know how to handle:
 * ParameterizedTypeImpl" for Payment.attributes and PaymentMode.attributeTypes, so a cashier
 * payment (POST billing/bill/{uuid}/payment) or saving a payment mode failed with a 500.
 */
public class RequiredDataGenericsTest {
	
	private final Reflect reflect = new Reflect(OpenmrsObject.class);
	
	@Test
	public void everyFieldOfTheBillGraphCanBeInspected() {
		for (Class<?> c : new Class<?>[] { Bill.class, BillLineItem.class, Payment.class, PaymentAttribute.class,
		        PaymentMode.class, PaymentModeAttributeType.class, CashPoint.class }) {
			for (Field f : reflect.getInheritedFields(c)) {
				reflect.isCollectionField(f); // must not throw
			}
		}
	}
	
	@Test
	public void attributeCollectionsAreSeenAsOpenmrsCollections() throws Exception {
		assertTrue(reflect.isCollectionField(field(Payment.class, "attributes")));
		assertTrue(reflect.isCollectionField(field(PaymentMode.class, "attributeTypes")));
	}
	
	private Field field(Class<?> c, String name) {
		for (Field f : reflect.getInheritedFields(c)) {
			if (f.getName().equals(name)) {
				return f;
			}
		}
		throw new AssertionError("no field " + name + " on " + c);
	}
}
