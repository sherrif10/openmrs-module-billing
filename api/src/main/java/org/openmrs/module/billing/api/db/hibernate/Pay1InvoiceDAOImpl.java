package org.openmrs.module.billing.api.db.hibernate;

import org.hibernate.SessionFactory;
import org.hibernate.query.Query;
import org.openmrs.module.billing.api.db.Pay1InvoiceDAO;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.util.Date;
import java.util.List;

public class Pay1InvoiceDAOImpl implements Pay1InvoiceDAO {
	
	private final SessionFactory sessionFactory;
	
	public Pay1InvoiceDAOImpl(SessionFactory sessionFactory) {
		this.sessionFactory = sessionFactory;
	}
	
	@Override
	public Pay1Invoice save(Pay1Invoice invoice) {
		sessionFactory.getCurrentSession().saveOrUpdate(invoice);
		return invoice;
	}
	
	@Override
	public Pay1Invoice getByUuid(String uuid) {
		return one("from Pay1Invoice where uuid = :v", uuid);
	}
	
	@Override
	public Pay1Invoice getByBill(Bill bill) {
		return one("from Pay1Invoice where bill = :v and voided = false", bill);
	}
	
	@Override
	public Pay1Invoice getByInvoiceId(String invoiceId) {
		return one("from Pay1Invoice where invoiceId = :v and voided = false", invoiceId);
	}
	
	@Override
	public List<Pay1Invoice> getInvoices(Pay1InvoiceStatus status, Date since, int limit) {
		StringBuilder hql = new StringBuilder("from Pay1Invoice where voided = false");
		if (status != null) {
			hql.append(" and status = :status");
		}
		if (since != null) {
			hql.append(" and dateCreated >= :since");
		}
		hql.append(" order by dateCreated desc");
		Query<Pay1Invoice> q = sessionFactory.getCurrentSession().createQuery(hql.toString(), Pay1Invoice.class);
		if (status != null) {
			q.setParameter("status", status);
		}
		if (since != null) {
			q.setParameter("since", since);
		}
		return q.setMaxResults(limit).list();
	}
	
	/** PENDING bills created in the window that were never handed to Pay1, oldest first. */
	@Override
	public List<Bill> getBillsToSend(Date createdFrom, Date createdBefore, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Bill b where b.voided = false and b.status = :pending and b.dateCreated >= :from"
		                + " and b.dateCreated <= :before and not exists (from Pay1Invoice p where p.bill = b)"
		                + " order by b.dateCreated",
		            Bill.class)
		        .setParameter("pending", BillStatus.PENDING).setParameter("from", createdFrom)
		        .setParameter("before", createdBefore).setMaxResults(limit).list();
	}
	
	private Pay1Invoice one(String hql, Object value) {
		List<Pay1Invoice> found = sessionFactory.getCurrentSession().createQuery(hql, Pay1Invoice.class)
		        .setParameter("v", value).setMaxResults(1).list();
		return found.isEmpty() ? null : found.get(0);
	}
}
