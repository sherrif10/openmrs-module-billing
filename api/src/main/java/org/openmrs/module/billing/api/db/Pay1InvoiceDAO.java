package org.openmrs.module.billing.api.db;

import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;

import java.util.Date;
import java.util.List;

public interface Pay1InvoiceDAO {
	
	Pay1Invoice save(Pay1Invoice invoice);
	
	Pay1Invoice getByUuid(String uuid);
	
	Pay1Invoice getByBill(Bill bill);
	
	Pay1Invoice getByInvoiceId(String invoiceId);
	
	Pay1Invoice getByReference(String reference);
	
	List<Pay1Invoice> getInvoicesToCheck(Date checkedBefore, int limit);
	
	List<Pay1Invoice> getInvoices(Pay1InvoiceStatus status, Date since, int limit);
	
	List<Bill> getBillsToSend(Date createdFrom, Date createdBefore, String visitAttributeType, String paymentModeUuid,
	        int limit);
	
	List<Pay1Invoice> getInvoicesInPeriod(Date from, Date to, int limit);
	
	List<Payment> getPaymentsByMode(String paymentModeUuid, Date from, Date to, int limit);
	
	List<Pay1Invoice> getPaidInvoices(Date paidSince, int limit);
	
	List<Pay1Invoice> getRecentInvoicesToCheck(Date sentSince, Date checkedBefore, int limit);
	
	List<Pay1Invoice> getFailedInvoicesToRetry(int maxAttempts, int limit);
	
	List<Bill> getBillsByOrder(org.openmrs.Order order);
	
	List<Bill> getOpenBills(org.openmrs.Patient patient, org.openmrs.module.billing.api.model.CashPoint cashPoint,
	        Date createdSince);
	
	List<Bill> getBillsAfter(Integer billId, int max);
	
	Integer getLatestBillId();
}
