package org.openmrs.module.billing.api.impl;

import org.openmrs.api.impl.BaseOpenmrsService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.db.Pay1InvoiceDAO;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

public class Pay1InvoiceServiceImpl extends BaseOpenmrsService implements Pay1InvoiceService {
	
	private final Pay1InvoiceDAO dao;
	
	public Pay1InvoiceServiceImpl(Pay1InvoiceDAO dao) {
		this.dao = dao;
	}
	
	@Override
	@Transactional
	public Pay1Invoice savePay1Invoice(Pay1Invoice invoice) {
		return dao.save(invoice);
	}
	
	@Override
	@Transactional(readOnly = true)
	public Pay1Invoice getPay1InvoiceByUuid(String uuid) {
		return dao.getByUuid(uuid);
	}
	
	@Override
	@Transactional(readOnly = true)
	public Pay1Invoice getPay1InvoiceByBill(Bill bill) {
		return dao.getByBill(bill);
	}
	
	@Override
	@Transactional(readOnly = true)
	public Pay1Invoice getPay1InvoiceByInvoiceId(String invoiceId) {
		return dao.getByInvoiceId(invoiceId);
	}
	
	@Override
	@Transactional(readOnly = true)
	public Pay1Invoice getPay1InvoiceByReference(String reference) {
		return dao.getByReference(reference);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getPay1InvoicesToCheck(Date checkedBefore, int limit) {
		return dao.getInvoicesToCheck(checkedBefore, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getPay1Invoices(Pay1InvoiceStatus status, Date since, int limit) {
		return dao.getInvoices(status, since, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Bill> getBillsToSend(Date createdFrom, Date createdBefore, String visitAttributeType, String paymentModeUuid,
	        int limit) {
		return dao.getBillsToSend(createdFrom, createdBefore, visitAttributeType, paymentModeUuid, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getPay1InvoicesInPeriod(Date from, Date to, int limit) {
		return dao.getInvoicesInPeriod(from, to, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Payment> getPaymentsByMode(String paymentModeUuid, Date from, Date to, int limit) {
		return dao.getPaymentsByMode(paymentModeUuid, from, to, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getPaidPay1Invoices(Date paidSince, int limit) {
		return dao.getPaidInvoices(paidSince, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getRecentPay1InvoicesToCheck(Date sentSince, Date checkedBefore, int limit) {
		return dao.getRecentInvoicesToCheck(sentSince, checkedBefore, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Pay1Invoice> getFailedPay1InvoicesToRetry(int maxAttempts, int limit) {
		return dao.getFailedInvoicesToRetry(maxAttempts, limit);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Bill> getBillsByOrder(org.openmrs.Order order) {
		return order == null ? java.util.Collections.<Bill> emptyList() : dao.getBillsByOrder(order);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Bill> getOpenBills(org.openmrs.Patient patient, org.openmrs.module.billing.api.model.CashPoint cashPoint,
	        Date createdSince) {
		if (patient == null || cashPoint == null || createdSince == null) {
			return java.util.Collections.<Bill> emptyList();
		}
		return dao.getOpenBills(patient, cashPoint, createdSince);
	}
	
	@Override
	@Transactional(readOnly = true)
	public List<Bill> getBillsAfter(Integer billId, int max) {
		return dao.getBillsAfter(billId, max);
	}
	
	@Override
	@Transactional(readOnly = true)
	public Integer getLatestBillId() {
		return dao.getLatestBillId();
	}
}
