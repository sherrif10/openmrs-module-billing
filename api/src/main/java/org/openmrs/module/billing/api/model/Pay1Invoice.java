package org.openmrs.module.billing.api.model;

import org.openmrs.BaseOpenmrsData;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.FetchType;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.JoinColumn;
import javax.persistence.OneToOne;
import javax.persistence.Table;
import java.math.BigDecimal;
import java.util.Date;

/**
 * MediHealth: one MediHealth bill handed to Pay1One (Initialize Single Bill), with the Pay1
 * reference and its payment status. A Pay1 invoice can never be changed once sent, so there is at
 * most one per bill; {@link #amount} keeps what was sent.
 */
@Entity
@Table(name = "billing_pay1_invoice")
public class Pay1Invoice extends BaseOpenmrsData {
	
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "pay1_invoice_id")
	private Integer pay1InvoiceId;
	
	@OneToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "bill_id", nullable = false, unique = true)
	private Bill bill;
	
	/** Our invoiceID on Pay1: MH-&lt;receipt number&gt;. */
	@Column(name = "invoice_id", nullable = false, unique = true, length = 64)
	private String invoiceId;
	
	/** Pay1's own reference for the invoice. */
	@Column(name = "reference", length = 64)
	private String reference;
	
	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private Pay1InvoiceStatus status;
	
	/**
	 * The total sent to Pay1 (the bill amount; Pay1's transaction fee is paid by the patient on top).
	 */
	@Column(name = "amount", precision = 19, scale = 2)
	private BigDecimal amount;
	
	@Column(name = "customer_id", length = 64)
	private String customerId;
	
	@Column(name = "customer_phone", length = 32)
	private String customerPhone;
	
	@Column(name = "attempts", nullable = false)
	private Integer attempts = 0;
	
	/** Plain-words reason of the last failure, shown to staff. */
	@Column(name = "last_error", length = 1024)
	private String lastError;
	
	@Column(name = "date_sent")
	private Date dateSent;
	
	@Column(name = "date_last_checked")
	private Date dateLastChecked;
	
	@Column(name = "date_paid")
	private Date datePaid;
	
	@Column(name = "payment_method", length = 64)
	private String paymentMethod;
	
	@Column(name = "payment_reference", length = 128)
	private String paymentReference;
	
	@Override
	public Integer getId() {
		return pay1InvoiceId;
	}
	
	@Override
	public void setId(Integer id) {
		this.pay1InvoiceId = id;
	}
	
	public Bill getBill() {
		return bill;
	}
	
	public void setBill(Bill bill) {
		this.bill = bill;
	}
	
	public String getInvoiceId() {
		return invoiceId;
	}
	
	public void setInvoiceId(String invoiceId) {
		this.invoiceId = invoiceId;
	}
	
	public String getReference() {
		return reference;
	}
	
	public void setReference(String reference) {
		this.reference = reference;
	}
	
	public Pay1InvoiceStatus getStatus() {
		return status;
	}
	
	public void setStatus(Pay1InvoiceStatus status) {
		this.status = status;
	}
	
	public BigDecimal getAmount() {
		return amount;
	}
	
	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}
	
	public String getCustomerId() {
		return customerId;
	}
	
	public void setCustomerId(String customerId) {
		this.customerId = customerId;
	}
	
	public String getCustomerPhone() {
		return customerPhone;
	}
	
	public void setCustomerPhone(String customerPhone) {
		this.customerPhone = customerPhone;
	}
	
	public Integer getAttempts() {
		return attempts;
	}
	
	public void setAttempts(Integer attempts) {
		this.attempts = attempts;
	}
	
	public String getLastError() {
		return lastError;
	}
	
	public void setLastError(String lastError) {
		this.lastError = lastError == null || lastError.length() <= 1024 ? lastError : lastError.substring(0, 1024);
	}
	
	public Date getDateSent() {
		return dateSent;
	}
	
	public void setDateSent(Date dateSent) {
		this.dateSent = dateSent;
	}
	
	public Date getDateLastChecked() {
		return dateLastChecked;
	}
	
	public void setDateLastChecked(Date dateLastChecked) {
		this.dateLastChecked = dateLastChecked;
	}
	
	public Date getDatePaid() {
		return datePaid;
	}
	
	public void setDatePaid(Date datePaid) {
		this.datePaid = datePaid;
	}
	
	public String getPaymentMethod() {
		return paymentMethod;
	}
	
	public void setPaymentMethod(String paymentMethod) {
		this.paymentMethod = paymentMethod;
	}
	
	public String getPaymentReference() {
		return paymentReference;
	}
	
	public void setPaymentReference(String paymentReference) {
		this.paymentReference = paymentReference;
	}
}
