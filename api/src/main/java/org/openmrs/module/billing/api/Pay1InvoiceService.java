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
}
