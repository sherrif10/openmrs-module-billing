package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.time.DateUtils;
import org.openmrs.api.context.Context;
import org.openmrs.module.billing.api.Pay1InvoiceService;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;
import org.openmrs.scheduler.tasks.AbstractTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Date;
import java.util.List;

/**
 * MediHealth: the "Pay1 sync" scheduled task (every minute). It hands new PENDING bills to Pay1
 * when automatic sending is on. Only bills created after "send from" are considered, so old bills
 * never go to Pay1, and a bill waits "send after (minutes)" so a cashier can still correct it. It
 * runs in the background, so a slow Pay1 never holds up the pharmacy or the lab.
 */
public class Pay1SyncTask extends AbstractTask {
	
	private static final Logger log = LoggerFactory.getLogger(Pay1SyncTask.class);
	
	public static final String TASK_NAME = "MediHealth Pay1 sync";
	
	static final int BATCH = 50;
	
	@Override
	public void execute() {
		if (!isExecuting) {
			startExecuting();
			try {
				sendNewBills();
				checkPayments();
			}
			catch (Exception e) {
				log.error("Pay1 sync failed", e);
			}
			finally {
				stopExecuting();
			}
		}
	}
	
	/**
	 * Step 4: references named in Pay1 callbacks are checked first (paid bills too, so a reversal is
	 * noticed); then every PENDING Pay1 bill not checked in the last minute (so a missed callback costs
	 * at most a minute or two).
	 */
	void checkPayments() {
		if (Pay1Settings.load().problem() != null) {
			return;
		}
		Pay1InvoiceService service = Context.getService(Pay1InvoiceService.class);
		Pay1Checker checker = new Pay1Checker();
		for (String ref : Pay1Callbacks.take(BATCH)) {
			Pay1Invoice invoice = service.getPay1InvoiceByInvoiceId(ref);
			if (invoice == null) {
				invoice = service.getPay1InvoiceByReference(ref);
			}
			// COMPLETED too: that is how Pay1 tells us about a reversal of a paid bill
			if (invoice != null && invoice.getStatus() != Pay1InvoiceStatus.REVERSED
			        && invoice.getStatus() != Pay1InvoiceStatus.FAILED) {
				safely(checker, invoice);
			}
		}
		for (Pay1Invoice invoice : service.getPay1InvoicesToCheck(DateUtils.addSeconds(new Date(), -55), BATCH)) {
			safely(checker, invoice);
		}
	}
	
	private static void safely(Pay1Checker checker, Pay1Invoice invoice) {
		try {
			checker.check(invoice);
		}
		catch (Exception e) {
			log.error("Could not check Pay1 invoice " + invoice.getInvoiceId(), e);
		}
	}
	
	void sendNewBills() {
		Pay1Sending sending = Pay1Sending.load();
		if (!sending.isAutoSend() || sending.getSendFrom() == null || Pay1Settings.load().problem() != null) {
			return;
		}
		Date before = DateUtils.addMinutes(new Date(), -sending.getDelayMinutes());
		List<Bill> bills = Context.getService(Pay1InvoiceService.class).getBillsToSend(sending.getSendFrom(), before,
		    Pay1Visits.visitPaymentAttributeType(), Pay1Visits.PAY1_PAYMENT_MODE_UUID, BATCH);
		Pay1Sender sender = new Pay1Sender();
		for (Bill bill : bills) {
			try {
				sender.send(bill);
			}
			catch (Exception e) {
				log.error("Could not send bill " + bill.getUuid() + " to Pay1", e);
			}
		}
	}
}
