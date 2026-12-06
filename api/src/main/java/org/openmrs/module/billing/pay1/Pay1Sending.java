package org.openmrs.module.billing.pay1;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.GlobalProperty;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * MediHealth: when bills go to Pay1 by themselves (global properties billing.pay1.autoSend,
 * billing.pay1.sendFrom "yyyy-MM-dd HH:mm" server time, billing.pay1.sendDelayMinutes).
 */
public class Pay1Sending {
	
	public static final String AUTO_SEND = "billing.pay1.autoSend";
	
	public static final String SEND_FROM = "billing.pay1.sendFrom";
	
	public static final String DELAY = "billing.pay1.sendDelayMinutes";
	
	/** Days an unpaid Pay1 bill is waited for before MediHealth marks it EXPIRED. */
	public static final String EXPIRY_DAYS = "billing.pay1.expiryDays";
	
	static final int DEFAULT_EXPIRY_DAYS = 7;
	
	private int expiryDays = DEFAULT_EXPIRY_DAYS;
	
	public static final String DATE_FORMAT = "yyyy-MM-dd HH:mm";
	
	/** Global property: the public address Pay1 calls when a bill is paid (our callback endpoint). */
	public static final String CALLBACK_URL = "billing.pay1.callbackUrl";
	
	public static String callbackUrl() {
		String url = StringUtils.trimToNull(Context.getAdministrationService().getGlobalProperty(CALLBACK_URL));
		return url != null && url.toLowerCase().startsWith("https://") ? url : null;
	}
	
	public static void saveCallbackUrl(String url) {
		set(CALLBACK_URL, url,
		    "MediHealth: public https address Pay1 calls when a bill is paid, e.g. https://<server>/medihealth/ws/rest/v1/billing/api/pay1/callback");
	}
	
	static final int DEFAULT_DELAY = 2;
	
	private boolean autoSend;
	
	private Date sendFrom;
	
	private int delayMinutes = DEFAULT_DELAY;
	
	public static Pay1Sending load() {
		AdministrationService as = Context.getAdministrationService();
		Pay1Sending s = new Pay1Sending();
		s.autoSend = "true".equalsIgnoreCase(StringUtils.trim(as.getGlobalProperty(AUTO_SEND)));
		s.sendFrom = parse(as.getGlobalProperty(SEND_FROM));
		try {
			s.delayMinutes = Math.max(0,
			    Integer.parseInt(StringUtils.trim(as.getGlobalProperty(DELAY, String.valueOf(DEFAULT_DELAY)))));
		}
		catch (NumberFormatException e) {
			s.delayMinutes = DEFAULT_DELAY;
		}
		try {
			s.expiryDays = Math.max(1,
			    Integer.parseInt(StringUtils.trim(as.getGlobalProperty(EXPIRY_DAYS, String.valueOf(DEFAULT_EXPIRY_DAYS)))));
		}
		catch (NumberFormatException e) {
			s.expiryDays = DEFAULT_EXPIRY_DAYS;
		}
		return s;
	}
	
	/**
	 * Saves; when sending is switched on without a start time, it starts now (old bills are never
	 * sent).
	 */
	public void save() {
		if (autoSend && sendFrom == null) {
			sendFrom = new Date();
		}
		set(AUTO_SEND, String.valueOf(autoSend),
		    "MediHealth: true = new PENDING bills are sent to Pay1 by the 'MediHealth Pay1 sync' task");
		set(SEND_FROM, sendFrom == null ? "" : new SimpleDateFormat(DATE_FORMAT).format(sendFrom),
		    "MediHealth: only bills created at or after this time (yyyy-MM-dd HH:mm, server time) go to Pay1");
		set(DELAY, String.valueOf(delayMinutes),
		    "MediHealth: minutes a new bill waits before it is sent to Pay1 (time to correct it)");
	}
	
	public static Date parse(String value) {
		if (StringUtils.isBlank(value)) {
			return null;
		}
		try {
			return new SimpleDateFormat(DATE_FORMAT).parse(value.trim());
		}
		catch (ParseException e) {
			return null;
		}
	}
	
	private static void set(String name, String value, String description) {
		AdministrationService as = Context.getAdministrationService();
		GlobalProperty gp = as.getGlobalPropertyObject(name);
		if (gp == null) {
			gp = new GlobalProperty(name, null, description);
		}
		gp.setPropertyValue(StringUtils.trimToEmpty(value));
		as.saveGlobalProperty(gp);
	}
	
	public boolean isAutoSend() {
		return autoSend;
	}
	
	public void setAutoSend(boolean autoSend) {
		this.autoSend = autoSend;
	}
	
	public Date getSendFrom() {
		return sendFrom;
	}
	
	public void setSendFrom(Date sendFrom) {
		this.sendFrom = sendFrom;
	}
	
	public int getExpiryDays() {
		return expiryDays;
	}
	
	public void setExpiryDays(int expiryDays) {
		this.expiryDays = Math.max(1, expiryDays);
	}
	
	public int getDelayMinutes() {
		return delayMinutes;
	}
	
	public void setDelayMinutes(int delayMinutes) {
		this.delayMinutes = Math.max(0, delayMinutes);
	}
}
