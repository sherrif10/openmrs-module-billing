package org.openmrs.module.billing.pay1;

import org.hibernate.CallbackException;
import org.hibernate.EmptyInterceptor;
import org.hibernate.FlushMode;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.type.Type;
import org.openmrs.MedicationDispense;
import org.openmrs.api.context.Context;

import java.io.Serializable;

/**
 * Applies {@link Pay1DispenseGate} to dispenses saved straight through Hibernate. The FHIR API that
 * the Dispensing app uses (fhir2 MedicationDispense) saves with the Hibernate session, not through
 * MedicationDispenseService, so {@link Pay1DispenseSaveHandler} alone never sees those saves. Core
 * chains every Interceptor bean into the session factory.
 */
public class Pay1DispenseInterceptor extends EmptyInterceptor {
	
	private static final long serialVersionUID = 1L;
	
	@Override
	public boolean onSave(Object entity, Serializable id, Object[] state, String[] propertyNames, Type[] types) {
		if (entity instanceof MedicationDispense) {
			String refusal = refusalWithoutFlush((MedicationDispense) entity);
			if (refusal != null) {
				throw new CallbackException(refusal);
			}
		}
		return false;
	}
	
	/** The gate reads bills and visits; no auto-flush of the half-saved dispense while it does. */
	private static String refusalWithoutFlush(MedicationDispense dispense) {
		Session session = null;
		FlushMode before = null;
		try {
			session = Context.getRegisteredComponent("sessionFactory", SessionFactory.class).getCurrentSession();
			before = session.getHibernateFlushMode();
			session.setHibernateFlushMode(FlushMode.MANUAL);
		}
		catch (RuntimeException e) {
			session = null; // no session to protect: evaluate anyway
		}
		try {
			return Pay1DispenseGate.refusal(dispense);
		}
		finally {
			if (session != null && before != null) {
				session.setHibernateFlushMode(before);
			}
		}
	}
}
