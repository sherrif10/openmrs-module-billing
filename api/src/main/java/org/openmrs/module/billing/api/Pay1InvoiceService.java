package org.openmrs.module.billing.api;

import org.openmrs.annotation.Authorized;
import org.openmrs.api.OpenmrsService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.module.billing.api.model.Payment;
import org.openmrs.module.billing.api.util.PrivilegeConstants;

import java.util.Date;
import java.util.List;

/**
 * MediHealth: the bills handed to Pay1One and their payment status.
 */
public interface Pay1InvoiceService extends OpenmrsService {
	
	@Authorized({ PrivilegeConstants.MANAGE_BILLS })
	Pay1Invoice savePay1Invoice(Pay1Invoice invoice);
	
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	Pay1Invoice getPay1InvoiceByUuid(String uuid);
	
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	Pay1Invoice getPay1InvoiceByBill(Bill bill);
	
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	Pay1Invoice getPay1InvoiceByInvoiceId(String invoiceId);
	
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	Pay1Invoice getPay1InvoiceByReference(String reference);
	
	/**
	 * PENDING invoices not checked with Pay1 since the given time, never-checked first.
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getPay1InvoicesToCheck(Date checkedBefore, int limit);
	
	/**
	 * Newest first; status and since are optional.
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getPay1Invoices(Pay1InvoiceStatus status, Date since, int limit);
	
	/**
	 * PENDING bills created between the two dates that were never handed to Pay1, oldest first, made
	 * during a visit paid with the given billing payment mode (visit attribute).
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Bill> getBillsToSend(Date createdFrom, Date createdBefore, String visitAttributeType, String paymentModeUuid,
	        int limit);
	
	/** Bills sent to Pay1 or paid on Pay1 between the two dates (from inclusive, to exclusive). */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getPay1InvoicesInPeriod(Date from, Date to, int limit);
	
	/**
	 * Payments of the given payment mode recorded between the two dates (from inclusive, to exclusive).
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Payment> getPaymentsByMode(String paymentModeUuid, Date from, Date to, int limit);
	
	/** Bills paid on Pay1 since the given time, newest payment first (pharmacy notifications). */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getPaidPay1Invoices(Date paidSince, int limit);
	
	/**
	 * PENDING invoices sent to Pay1 since "sentSince" and not checked since "checkedBefore" (the bills
	 * patients are paying for now), never-checked first.
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getRecentPay1InvoicesToCheck(Date sentSince, Date checkedBefore, int limit);
	
	/** FAILED invoices to try again: fewer than maxAttempts tries, bill still unpaid and not voided. */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Pay1Invoice> getFailedPay1InvoicesToRetry(int maxAttempts, int limit);
	
	/** Bills (not voided) holding a line for this order (a lab test's bill). */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Bill> getBillsByOrder(org.openmrs.Order order);
	
	/**
	 * Unpaid bills of the patient at the cash point made since the given time that Pay1 never received
	 * and nobody paid on, newest first (the bills a new lab test may join).
	 */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Bill> getOpenBills(org.openmrs.Patient patient, org.openmrs.module.billing.api.model.CashPoint cashPoint,
	        Date createdSince);
	
	/** Bills (not voided) made after the given bill id, oldest first, at most {@code max}. */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	List<Bill> getBillsAfter(Integer billId, int max);
	
	/** The id of the newest bill, 0 when there is none. */
	@Authorized({ PrivilegeConstants.VIEW_BILLS })
	Integer getLatestBillId();
}
