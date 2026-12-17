package org.openmrs.module.billing.pay1;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.openmrs.Location;
import org.openmrs.module.billing.api.model.Bill;
import org.openmrs.module.billing.api.model.BillLineItem;
import org.openmrs.module.billing.api.model.BillStatus;
import org.openmrs.module.billing.api.model.Pay1Invoice;
import org.openmrs.module.billing.api.model.Pay1InvoiceStatus;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pay1 gaps F and G (2026-12-11): a PHC without its own Biller ID is not sent, NGN 0 lines are left
 * off, a bill Pay1 holds keeps its lines, per-PHC logins, and the go-live check.
 */
public class Pay1GoLiveTest {
	
	// ---- F1: no silent fallback to the general Biller ID
	
	@Test
	public void aPhcWithoutItsOwnBillerIdIsNotSentUnlessTheFallbackIsAllowed() {
		Location phc = location("phc-a", "Jobele PHC", null);
		Location ward = location("ward-b", "Ward", location("phc-b", "Alafara PHC", null));
		Pay1Mapping m = new Pay1Mapping();
		Map<String, String> billers = new LinkedHashMap<>();
		billers.put("phc-b", "BILLER-B");
		m.setBillers(billers);
		
		assertNull("no own Biller ID and no fallback", m.billerToUse(phc, "GENERAL"));
		assertEquals("a child location uses its PHC's Biller ID", "BILLER-B", m.billerToUse(ward, "GENERAL"));
		
		m.setUseGeneralBiller(true);
		assertEquals("GENERAL", m.billerToUse(phc, "GENERAL"));
		assertNull("fallback on but no general Biller ID", m.billerToUse(phc, "  "));
		assertEquals("its own still wins", "BILLER-B", m.billerToUse(ward, "GENERAL"));
	}
	
	@Test
	public void theNotSetUpMessageNamesThePhcAndWhereToFixIt() {
		String msg = Pay1Mapping.notSetUp(location("x", "Jobele PHC", null));
		assertTrue(msg, msg.startsWith("Jobele PHC has no Pay1 Biller ID yet"));
		assertTrue(msg, msg.contains("Administration > Pay1 (MediHealth) > Departments and terminals"));
		assertTrue(Pay1Mapping.notSetUp(null).startsWith("This PHC"));
	}
	
	// ---- G1: NGN 0 lines are left off
	
	@Test
	public void freeLinesAreLeftOffAndNegativeOnesRefused() {
		assertEquals(Pay1BillBuilder.LineRule.SEND, Pay1BillBuilder.lineRule(new BigDecimal("1000"), 1));
		assertEquals(Pay1BillBuilder.LineRule.FREE, Pay1BillBuilder.lineRule(BigDecimal.ZERO, 1));
		assertEquals(Pay1BillBuilder.LineRule.FREE, Pay1BillBuilder.lineRule(new BigDecimal("0.00"), 3));
		assertEquals(Pay1BillBuilder.LineRule.FREE, Pay1BillBuilder.lineRule(null, 1));
		assertEquals(Pay1BillBuilder.LineRule.FREE, Pay1BillBuilder.lineRule(new BigDecimal("500"), 0));
		assertEquals(Pay1BillBuilder.LineRule.NEGATIVE, Pay1BillBuilder.lineRule(new BigDecimal("-50"), 1));
		assertEquals(Pay1BillBuilder.LineRule.NEGATIVE, Pay1BillBuilder.lineRule(new BigDecimal("50"), -1));
	}
	
	// ---- G2: a bill Pay1 holds keeps its lines
	
	@Test
	public void aBillWaitingAtPay1OrPaidThereCannotChangeItsTotal() {
		Bill b = bill(7, line("1000", 1), line("500", 2));
		assertNull("unchanged", Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.PENDING, "2000"), new BigDecimal("2000")));
		
		String msg = Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.PENDING, "1500"), new BigDecimal("1500"));
		assertNotNull("a line was added", msg);
		assertTrue(msg, msg.contains("MH-B7") && msg.contains("NGN 1,500") && msg.contains("cannot be changed"));
		assertNotNull("paid at Pay1",
		    Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.COMPLETED, "1500"), new BigDecimal("1500")));
	}
	
	@Test
	public void voidingALineOfABillAtPay1IsRefusedButVoidingTheWholeBillIsNot() {
		BillLineItem gone = line("500", 1);
		Bill b = bill(8, line("1000", 1), gone);
		gone.setVoided(true);
		assertNotNull(Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.PENDING, "1500"), new BigDecimal("1500")));
		b.setVoided(true);
		assertNull(Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.PENDING, "1500"), new BigDecimal("1500")));
	}
	
	@Test
	public void aBillThatNeverReachedPay1OrWhosePay1BillEndedCanBeCorrected() {
		Bill b = bill(9, line("1000", 1), line("700", 1));
		for (Pay1InvoiceStatus s : new Pay1InvoiceStatus[] { Pay1InvoiceStatus.FAILED, Pay1InvoiceStatus.EXPIRED,
		        Pay1InvoiceStatus.REVERSED }) {
			assertNull(s.name(), Pay1BillLock.refusal(b, invoice(s, "1000"), new BigDecimal("1000")));
		}
		assertNull("not at Pay1", Pay1BillLock.refusal(b, null, new BigDecimal("1000")));
		Bill fresh = bill(null, line("1000", 1));
		assertNull("a new bill", Pay1BillLock.refusal(fresh, invoice(Pay1InvoiceStatus.PENDING, "0"), BigDecimal.ZERO));
	}
	
	@Test
	public void aPaymentOnABillAtPay1IsNotAChange() {
		Bill b = bill(10, line("1000", 1));
		b.setStatus(BillStatus.PAID);
		assertNull(Pay1BillLock.refusal(b, invoice(Pay1InvoiceStatus.COMPLETED, "1000"), new BigDecimal("1000.00")));
	}
	
	// ---- F2: per-PHC logins
	
	@Test
	public void perPhcLoginsAreReadSafelyAndNeverHandOutAPasswordToAnotherUsername() {
		Map<String, Map<String, String>> read = Pay1Logins.read(
		    "{\"phc-a\":{\"username\":\" alafara \",\"password\":\"enc1\"},\"phc-b\":{\"username\":\"\",\"password\":\"x\"}}");
		assertEquals(1, read.size());
		assertEquals("alafara", read.get("phc-a").get("username"));
		assertTrue(Pay1Logins.read("{broken").isEmpty());
		assertTrue(Pay1Logins.read(null).isEmpty());
		
		Pay1Logins l = new Pay1Logins();
		l.raw().putAll(read);
		assertEquals("alafara", l.usernameOf("phc-a"));
		assertTrue(l.passwordSaved("phc-a"));
		assertTrue(l.hasOwnLogin(location("ward", "Ward", location("phc-a", "Alafara PHC", null))));
		assertFalse(l.hasOwnLogin(location("phc-z", "Other", null)));
		
		l.set("phc-a", "alafara", ""); // same username, blank password: the saved one stays
		assertEquals("enc1", l.raw().get("phc-a").get("password"));
		l.set("phc-a", "someone-else", null); // other username: the saved password is not carried over
		assertEquals("", l.raw().get("phc-a").get("password"));
		assertFalse(l.passwordSaved("phc-a"));
		assertFalse(l.hasOwnLogin(location("phc-a", "Alafara PHC", null)));
		l.set("phc-a", " ", null); // a blank username removes the login
		assertNull(l.usernameOf("phc-a"));
	}
	
	// ---- F3: the go-live check
	
	@Test
	public void theGoLiveCheckFlagsTheQaTestValues() {
		Pay1Readiness.Inputs in = qaLike();
		Map<String, Object> r = Pay1Readiness.check(in);
		assertEquals(false, r.get("ready"));
		String issues = String.valueOf(r.get("issues"));
		assertTrue(issues, issues.contains("Test mode is on"));
		assertTrue(issues, issues.contains("same Pay1 department (PHARMACY)"));
		List<Map<String, Object>> phcs = phcs(r);
		Map<String, Object> alafara = phcs.get(0), jobele = phcs.get(1);
		assertEquals("own", alafara.get("biller"));
		assertEquals("test", alafara.get("terminal"));
		assertEquals(false, alafara.get("ready"));
		assertEquals("missing", jobele.get("biller"));
		assertEquals("general", jobele.get("login"));
		assertEquals(false, jobele.get("ready"));
		// test mode + 2 PHCs
		assertEquals(3, r.get("problems"));
	}
	
	@Test
	public void theGoLiveCheckIsReadyWithRealValues() {
		Pay1Readiness.Inputs in = qaLike();
		in.testMode = false;
		in.departments.put("lab-type", "HEALTH-LAB");
		in.departments.put("consult-type", "HEALTH-CONSULT");
		Pay1Readiness.Phc alafara = new Pay1Readiness.Phc("a", "Alafara PHC", "B-1", "T-0012", true);
		in.phcs = Collections.singletonList(alafara);
		Map<String, Object> r = Pay1Readiness.check(in);
		assertEquals("cash is not allowed: a PHC that still takes cash is not ready", false, r.get("ready"));
		assertEquals("allowed", phcs(r).get(0).get("cash"));
		alafara.pay1Only = true;
		r = Pay1Readiness.check(in);
		assertEquals(String.valueOf(r), true, r.get("ready"));
		assertEquals("pay1Only", phcs(r).get(0).get("cash"));
		assertEquals(0, r.get("problems"));
		assertEquals("own", phcs(r).get(0).get("login"));
	}
	
	@Test
	public void theGoLiveCheckWarnsAboutTheFallbackAndUnmappedServices() {
		Pay1Readiness.Inputs in = qaLike();
		in.useGeneralBiller = true;
		in.generalBillerId = "GEN";
		in.departments.clear();
		in.defaultDepartment = null;
		Map<String, Object> r = Pay1Readiness.check(in);
		String issues = String.valueOf(r.get("issues"));
		assertTrue(issues, issues.contains(Pay1Mapping.USE_GENERAL_BILLER));
		assertTrue(issues, issues.contains("No Pay1 department for: Drugs billed from stock, Laboratory, Consultation"));
		assertEquals("general", phcs(r).get(1).get("biller"));
		assertTrue(Pay1Readiness.looksLikeTest("MH-ALAFARA-TEST"));
		assertFalse(Pay1Readiness.looksLikeTest("T-0012"));
	}
	
	// ---- helpers
	
	private static Pay1Readiness.Inputs qaLike() {
		Pay1Readiness.Inputs in = new Pay1Readiness.Inputs();
		in.testMode = true;
		in.baseUrl = "https://pay1one.com/api/v1";
		in.callbackUrl = "https://example.org/cb";
		in.autoSend = true;
		in.generalBillerId = "GEN";
		in.types.put(Pay1Mapping.STOCK_ITEM, "Drugs billed from stock");
		in.types.put("lab-type", "Laboratory");
		in.types.put("consult-type", "Consultation");
		in.departments.put(Pay1Mapping.STOCK_ITEM, "PHARMACY");
		in.departments.put("lab-type", "PHARMACY");
		in.defaultDepartment = "PHARMACY";
		in.phcs.add(new Pay1Readiness.Phc("a", "Alafara PHC", "B-1", "MH-ALAFARA-TEST", false));
		in.phcs.add(new Pay1Readiness.Phc("j", "Jobele PHC", null, "MH-JOBELE-TEST", false));
		return in;
	}
	
	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> phcs(Map<String, Object> r) {
		return (List<Map<String, Object>>) r.get("phcs");
	}
	
	private static Location location(String uuid, String name, Location parent) {
		Location l = new Location();
		l.setUuid(uuid);
		l.setName(name);
		l.setParentLocation(parent);
		return l;
	}
	
	private static Bill bill(Integer id, BillLineItem... lines) {
		Bill b = new Bill();
		b.setId(id);
		b.setStatus(BillStatus.PENDING);
		for (BillLineItem l : lines) {
			b.addLineItem(l);
		}
		return b;
	}
	
	private static BillLineItem line(String price, int qty) {
		BillLineItem l = new BillLineItem();
		l.setPrice(new BigDecimal(price));
		l.setQuantity(qty);
		l.setPaymentStatus(BillStatus.PENDING);
		return l;
	}
	
	private static Pay1Invoice invoice(Pay1InvoiceStatus status, String amount) {
		Pay1Invoice i = new Pay1Invoice();
		i.setStatus(status);
		i.setInvoiceId("MH-B7");
		i.setAmount(new BigDecimal(amount));
		return i;
	}
}
