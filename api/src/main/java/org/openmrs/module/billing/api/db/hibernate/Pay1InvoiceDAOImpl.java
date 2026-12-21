package org.openmrs.module.billing.api.db.hibernate;

import org.hibernate.SessionFactory;
import org.hibernate.query.Query;
import org.openmrs.module.billing.api.db.Pay1InvoiceDAO;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;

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
	public Pay1Invoice getByReference(String reference) {
		return one("from Pay1Invoice where reference = :v and voided = false", reference);
	}
	
	/**
	 * PENDING invoices not checked since the given time, plus EXPIRED ones not checked for a day (a
	 * late payment must still be noticed); never-checked first.
	 */
	@Override
	public List<Pay1Invoice> getInvoicesToCheck(Date checkedBefore, int limit) {
		Date dayAgo = new Date(System.currentTimeMillis() - 24L * 3600 * 1000);
		return sessionFactory.getCurrentSession()
		        .createQuery(
		            "from Pay1Invoice where voided = false and ((status = :pending"
		                    + " and (dateLastChecked is null or dateLastChecked < :before))"
		                    + " or (status = :expired and (dateLastChecked is null or dateLastChecked < :dayAgo)))"
		                    + " order by case when dateLastChecked is null then 0 else 1 end, dateLastChecked",
		            Pay1Invoice.class)
		        .setParameter("pending", Pay1InvoiceStatus.PENDING).setParameter("expired", Pay1InvoiceStatus.EXPIRED)
		        .setParameter("before", checkedBefore).setParameter("dayAgo", dayAgo).setMaxResults(limit).list();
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
	
	/**
	 * PENDING bills created in the window that were never handed to Pay1, oldest first, made during a
	 * visit whose payment method (visit attribute) is the given billing payment mode.
	 */
	@Override
	public List<Bill> getBillsToSend(Date createdFrom, Date createdBefore, String visitAttributeType, String paymentModeUuid,
	        int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Bill b where b.voided = false and b.status = :pending and b.dateCreated >= :from"
		                + " and b.dateCreated <= :before and not exists (from Pay1Invoice p where p.bill = b)"
		                + " and exists (select v.id from Visit v join v.attributes a where v.patient = b.patient"
		                + " and v.voided = false and a.voided = false and a.attributeType.uuid = :type"
		                + " and a.valueReference = :mode and v.startDatetime <= b.dateCreated"
		                + " and (v.stopDatetime is null or v.stopDatetime >= b.dateCreated))" + " order by b.dateCreated",
		            Bill.class)
		        .setParameter("pending", BillStatus.PENDING).setParameter("from", createdFrom)
		        .setParameter("before", createdBefore).setParameter("type", visitAttributeType)
		        .setParameter("mode", paymentModeUuid).setMaxResults(limit).list();
	}
	
	private Pay1Invoice one(String hql, Object value) {
		List<Pay1Invoice> found = sessionFactory.getCurrentSession().createQuery(hql, Pay1Invoice.class)
		        .setParameter("v", value).setMaxResults(1).list();
		return found.isEmpty() ? null : found.get(0);
	}
	
	/** Bills sent to Pay1 (or paid on Pay1) in [from, to), oldest first. */
	@Override
	public List<Pay1Invoice> getInvoicesInPeriod(Date from, Date to, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Pay1Invoice where voided = false and ((dateSent >= :from and dateSent < :to)"
		                + " or (dateSent is null and dateCreated >= :from and dateCreated < :to)"
		                + " or (datePaid >= :from and datePaid < :to)) order by dateCreated",
		            Pay1Invoice.class)
		        .setParameter("from", from).setParameter("to", to).setMaxResults(limit).list();
	}
	
	/** Bills paid on Pay1 (COMPLETED) since the given time, newest payment first. */
	@Override
	public List<Pay1Invoice> getPaidInvoices(Date paidSince, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Pay1Invoice where voided = false and status = :completed and datePaid >= :since"
		                + " order by datePaid desc",
		            Pay1Invoice.class)
		        .setParameter("completed", Pay1InvoiceStatus.COMPLETED).setParameter("since", paidSince).setMaxResults(limit)
		        .list();
	}
	
	/** Payments of one payment mode recorded in [from, to), oldest first. */
	@Override
	public List<Payment> getPaymentsByMode(String paymentModeUuid, Date from, Date to, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("select p from Payment p where p.voided = false and p.instanceType.uuid = :mode"
		                + " and p.dateCreated >= :from and p.dateCreated < :to order by p.dateCreated",
		            Payment.class)
		        .setParameter("mode", paymentModeUuid).setParameter("from", from).setParameter("to", to).setMaxResults(limit)
		        .list();
	}
	
	/**
	 * PENDING invoices sent since the given time and not checked since "checkedBefore", never-checked
	 * first.
	 */
	@Override
	public List<Pay1Invoice> getRecentInvoicesToCheck(Date sentSince, Date checkedBefore, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery(
		            "from Pay1Invoice where voided = false and status = :pending and dateSent >= :since"
		                    + " and (dateLastChecked is null or dateLastChecked < :before)"
		                    + " order by case when dateLastChecked is null then 0 else 1 end, dateLastChecked",
		            Pay1Invoice.class)
		        .setParameter("pending", Pay1InvoiceStatus.PENDING).setParameter("since", sentSince)
		        .setParameter("before", checkedBefore).setMaxResults(limit).list();
	}
	
	/**
	 * FAILED invoices with fewer than maxAttempts attempts whose bill is still unpaid and not voided (a
	 * bill paid another way in the meantime is never sent), longest-waiting first.
	 */
	@Override
	public List<Pay1Invoice> getFailedInvoicesToRetry(int maxAttempts, int limit) {
		return sessionFactory.getCurrentSession()
		        .createQuery("select i from Pay1Invoice i join i.bill b where i.voided = false and i.status = :failed"
		                + " and i.attempts < :max and b.voided = false and b.status = :unpaid"
		                + " order by coalesce(i.dateChanged, i.dateCreated)",
		            Pay1Invoice.class)
		        .setParameter("failed", Pay1InvoiceStatus.FAILED).setParameter("max", maxAttempts)
		        .setParameter("unpaid", BillStatus.PENDING).setMaxResults(limit).list();
	}
	
	/** Bills (not voided) with a line (not voided) for the order, newest first. */
	@Override
	public List<Bill> getBillsByOrder(org.openmrs.Order order) {
		return sessionFactory.getCurrentSession()
		        .createQuery("select distinct b from BillLineItem li join li.bill b where li.order = :order"
		                + " and li.voided = false and b.voided = false",
		            Bill.class)
		        .setParameter("order", order).list();
	}
	
	/**
	 * Unpaid bills (not voided) of the patient at the cash point made since the given time that Pay1
	 * never received and nobody paid anything on, newest first: the bills a new lab test may still
	 * join.
	 */
	@Override
	public List<Bill> getOpenBills(org.openmrs.Patient patient, org.openmrs.module.billing.api.model.CashPoint cashPoint,
	        Date createdSince) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Bill b where b.voided = false and b.status = :pending and b.patient = :patient"
		                + " and b.cashPoint = :cashPoint and b.dateCreated >= :since"
		                + " and not exists (from Pay1Invoice i where i.bill = b)"
		                + " and not exists (from Payment p where p.bill = b and p.voided = false)"
		                + " order by b.dateCreated desc, b.id desc",
		            Bill.class)
		        .setParameter("pending", BillStatus.PENDING).setParameter("patient", patient)
		        .setParameter("cashPoint", cashPoint).setParameter("since", createdSince).setMaxResults(10).list();
	}
	
	/** Bills (not voided) made after the given bill id, oldest first: the "new bill" sound. */
	@Override
	public List<Bill> getBillsAfter(Integer billId, int max) {
		return sessionFactory.getCurrentSession()
		        .createQuery("from Bill b where b.voided = false and b.id > :id order by b.id asc", Bill.class)
		        .setParameter("id", billId == null ? 0 : billId).setMaxResults(Math.max(1, max)).list();
	}
	
	@Override
	public Integer getLatestBillId() {
		Object max = sessionFactory.getCurrentSession().createQuery("select max(b.id) from Bill b").uniqueResult();
		return max == null ? 0 : ((Number) max).intValue();
	}
}
