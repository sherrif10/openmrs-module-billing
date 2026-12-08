package org.openmrs.module.billing.advice;

import org.hibernate.SessionFactory;
import org.openmrs.Concept;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.model.BillableService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MediHealth (2026-12-08): what one unit of a billable service's price is (Tablet, Strip, Pack,
 * Sachet, Bottle...), kept in billing_service_price_unit. The pharmacy enters the dispensed
 * quantity in this unit and the bill is quantity x price. The units offered are the members of the
 * MediHealth "Pharmacy price units" concept set (else the CIEL "Dispensing units" set).
 */
public class PriceUnits {
	
	/**
	 * MediHealth "Pharmacy price units" set (Tablet, Capsule, Strip, Pack, Sachet, Bottle, Vial...).
	 */
	public static final String UNITS_SET = "e4b8c2d6-1f3a-4c5e-9d7b-8a6f5e4d3c21";
	
	/** CIEL 162402 "Dispensing units", used when the MediHealth set is missing. */
	public static final String FALLBACK_SET = "162402AAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
	
	private static org.hibernate.Session session() {
		return Context.getRegisteredComponent("sessionFactory", SessionFactory.class).getCurrentSession();
	}
	
	/** The units a price can be per, in the set's order. */
	public static List<Concept> allowed() {
		Concept set = Context.getConceptService().getConceptByUuid(UNITS_SET);
		if (set == null || set.getRetired()) {
			set = Context.getConceptService().getConceptByUuid(FALLBACK_SET);
		}
		return set == null ? new ArrayList<>() : new ArrayList<>(set.getSetMembers());
	}
	
	public static Concept unitOf(BillableService service) {
		if (service == null || service.getId() == null) {
			return null;
		}
		Object id = session().createSQLQuery("select unit_concept_id from billing_service_price_unit where service_id = :s")
		        .setParameter("s", service.getId()).uniqueResult();
		return id == null ? null : Context.getConceptService().getConcept(((Number) id).intValue());
	}
	
	/** service uuid -> unit concept, for every service that has one. */
	public static Map<String, Concept> all() {
		Map<String, Concept> out = new LinkedHashMap<>();
		@SuppressWarnings("unchecked")
		List<Object[]> rows = session().createSQLQuery("select s.uuid, u.unit_concept_id from billing_service_price_unit u "
		        + "join cashier_billable_service s on s.service_id = u.service_id").list();
		for (Object[] r : rows) {
			Concept c = Context.getConceptService().getConcept(((Number) r[1]).intValue());
			if (c != null) {
				out.put(String.valueOf(r[0]), c);
			}
		}
		return out;
	}
	
	/** Sets (or, with null, clears) the price unit of a service. */
	public static void set(BillableService service, Concept unit) {
		if (unit != null && !allowed().contains(unit)) {
			throw new IllegalArgumentException(unit.getDisplayString() + " is not a dispensing unit");
		}
		Integer user = Context.getAuthenticatedUser().getUserId();
		TransactionTemplate tx = new TransactionTemplate(
		        Context.getRegisteredComponent("transactionManager", PlatformTransactionManager.class));
		tx.execute(status -> {
			session().createSQLQuery("delete from billing_service_price_unit where service_id = :s")
			        .setParameter("s", service.getId()).executeUpdate();
			if (unit != null) {
				session()
				        .createSQLQuery("insert into billing_service_price_unit (service_id, unit_concept_id, changed_by, "
				                + "date_changed) values (:s, :u, :by, :at)")
				        .setParameter("s", service.getId()).setParameter("u", unit.getConceptId()).setParameter("by", user)
				        .setParameter("at", new Date()).executeUpdate();
			}
			return null;
		});
	}
}
