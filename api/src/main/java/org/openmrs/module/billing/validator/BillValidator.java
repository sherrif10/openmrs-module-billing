package org.openmrs.module.billing.validator;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import javax.annotation.Nonnull;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.annotation.Handler;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.BillLineItemService;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.util.PrivilegeConstants;
import org.openmrs.module.billing.pay1.Pay1BillLock;
import org.openmrs.module.billing.pay1.Pay1OnlyPhcs;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Handler(supports = { Bill.class }, order = 50)
public class BillValidator implements Validator {
	
	@Override
	public boolean supports(@Nonnull Class<?> clazz) {
		return Bill.class.isAssignableFrom(clazz);
	}
	
	@Override
	public void validate(@Nonnull Object target, @Nonnull Errors errors) {
		if (!(target instanceof Bill)) {
			errors.reject("error.general");
		} else {
			Bill bill = (Bill) target;
			
			if (bill.getVoided() && StringUtils.isBlank(bill.getVoidReason())) {
				errors.rejectValue("voided", "error.null");
			}
			
			validateLineItemsNotModified(bill, errors);
			validateNotChangedAtPay1(bill, errors);
			validatePay1Only(bill, errors);
			validateNewBillNeedsPay1Visit(bill, errors);
		}
	}
	
	/**
	 * MediHealth (2026-12-17): at a PHC that takes payment through Pay1 only, the cashier cannot record
	 * cash, a transfer or a hand-made Pay1 payment ({@link Pay1OnlyPhcs}).
	 */
	private void validatePay1Only(Bill bill, Errors errors) {
		if (Boolean.TRUE.equals(bill.getVoided())) {
			return;
		}
		String code = Pay1OnlyPhcs.paymentRefusal(bill);
		if (code != null) {
			errors.reject(code, null, Pay1OnlyPhcs.text(code, null));
		}
	}
	
	/**
	 * MediHealth (2026-12-20): at a Pay1-only PHC no bill (for any service) is made for a patient whose
	 * visit was not started with Pay1 ({@link Pay1OnlyPhcs#newBillRefusal}).
	 */
	private void validateNewBillNeedsPay1Visit(Bill bill, Errors errors) {
		String code = Pay1OnlyPhcs.newBillRefusal(bill);
		if (code != null) {
			org.openmrs.Location phc = null;
			Context.addProxyPrivilege("Get Visits");
			try {
				phc = org.openmrs.module.billing.pay1.Pay1Status.phcOf(bill);
			}
			finally {
				Context.removeProxyPrivilege("Get Visits");
			}
			errors.reject(code, null, Pay1OnlyPhcs.text(code, phc));
		}
	}
	
	/**
	 * MediHealth (Pay1 gap G): the lines of a bill Pay1 holds cannot change ({@link Pay1BillLock}).
	 * Looked up with the bill privilege for this check only, so any user who may save the bill gets the
	 * plain refusal rather than a privilege error.
	 */
	private void validateNotChangedAtPay1(Bill bill, Errors errors) {
		if (bill.getId() == null || Boolean.TRUE.equals(bill.getVoided())) {
			return;
		}
		Context.addProxyPrivilege(PrivilegeConstants.VIEW_BILLS);
		try {
			// the stored total first: a native query does not flush this save's changes, a later query might
			BigDecimal stored = Context.getService(BillLineItemService.class).getPersistedTotal(bill.getId());
			Pay1Invoice invoice = Context.getService(Pay1InvoiceService.class).getPay1InvoiceByBill(bill);
			if (invoice == null) {
				return;
			}
			String refusal = Pay1BillLock.refusal(bill, invoice, stored);
			if (refusal != null) {
				errors.reject("billing.pay1.billAtPay1", null, refusal);
			}
		}
		finally {
			Context.removeProxyPrivilege(PrivilegeConstants.VIEW_BILLS);
		}
	}
	
	/**
	 * Validates that line items have not been added or removed from a non-editable bill. This check is
	 * necessary because the ImmutableBillInterceptor cannot detect collection changes due to
	 * Hibernate's inverse="true" mapping on the lineItems collection.
	 *
	 * @param bill the bill to validate
	 * @param errors the errors object to add validation errors to
	 */
	private void validateLineItemsNotModified(Bill bill, Errors errors) {
		// Only check existing bills that are not editable
		if (bill.getId() == null || bill.editable()) {
			return;
		}
		
		// Get the original line item IDs from the database
		BillLineItemService billLineItemService = Context.getService(BillLineItemService.class);
		List<Integer> originalLineItemIds = billLineItemService.getPersistedLineItemIds(bill.getId());
		
		Set<Integer> originalIds = new HashSet<>(originalLineItemIds);
		
		// Get current line item IDs (only those that have been persisted, i.e., have an ID)
		Set<Integer> currentIds = new HashSet<>();
		if (bill.getLineItems() != null) {
			currentIds = bill.getLineItems().stream().map(BillLineItem::getId).filter(id -> id != null)
			        .collect(Collectors.toSet());
		}
		
		// Check if any line items were removed
		Set<Integer> removedIds = new HashSet<>(originalIds);
		removedIds.removeAll(currentIds);
		if (!removedIds.isEmpty()) {
			errors.reject("billing.error.lineItemsCannotBeRemovedFromNonPendingBill");
		}
		
		// Check if any new line items were added (new items have null ID)
		if (bill.getLineItems() != null) {
			boolean hasNewLineItems = bill.getLineItems().stream().anyMatch(item -> item.getId() == null);
			if (hasNewLineItems) {
				errors.reject("billing.error.lineItemsCannotBeAddedToNonPendingBill");
			}
		}
	}
	
}
