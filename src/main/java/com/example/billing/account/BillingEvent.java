package com.example.billing.account;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One received Chargebee webhook. The event id is the primary key, so a redelivered event finds its row and, once processed, is skipped. Only
 * the id, type, account and outcome are stored: the payload carries personal data and isn't needed, because the sync re-reads Chargebee anyway.
 */
@Entity
@Table(name = "billing_event")
public class BillingEvent {

  @Id
  @Column(name = "chargebee_event_id")
  private String chargebeeEventId;

  @Column(name = "event_type", nullable = false)
  private String eventType;

  @Column(name = "account_id")
  private String accountId;

  @Column(name = "received_at", nullable = false)
  private Instant receivedAt;

  @Column(name = "processed_at")
  private Instant processedAt;

  private String error;

  protected BillingEvent() {
  }

  public BillingEvent(String chargebeeEventId, String eventType, Instant receivedAt) {
    this.chargebeeEventId = chargebeeEventId;
    this.eventType = eventType;
    this.receivedAt = receivedAt;
  }

  public String getChargebeeEventId() { return chargebeeEventId; }
  public String getEventType() { return eventType; }
  public String getAccountId() { return accountId; }
  public void setAccountId(String accountId) { this.accountId = accountId; }
  public Instant getReceivedAt() { return receivedAt; }
  public Instant getProcessedAt() { return processedAt; }
  public void setProcessedAt(Instant processedAt) { this.processedAt = processedAt; }
  public String getError() { return error; }
  public void setError(String error) { this.error = error; }
}
