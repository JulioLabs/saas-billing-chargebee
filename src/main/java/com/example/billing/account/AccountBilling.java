package com.example.billing.account;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Our cached copy of an account's billing state. Chargebee is the source of truth for money; this row exists so that page loads and limit checks
 * never call Chargebee. Only the sync writes the Chargebee-derived fields.
 */
@Entity
@Table(name = "account_billing")
public class AccountBilling {

  @Id
  @Column(name = "account_id")
  private String accountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "plan_kind", nullable = false)
  private PlanKind planKind = PlanKind.STANDARD;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private BillingStatus status = BillingStatus.TRIAL;

  @Column(name = "trial_ends_at")
  private Instant trialEndsAt;

  @Column(name = "chargebee_customer_id", unique = true)
  private String chargebeeCustomerId;

  @Column(name = "chargebee_subscription_id")
  private String chargebeeSubscriptionId;

  /** The plan price of the current or last subscription; kept after it ends, because a Chargebee customer stays in one currency. */
  @Column(name = "plan_price_id")
  private String planPriceId;

  @Column(name = "plan_name")
  private String planName;

  @Enumerated(EnumType.STRING)
  @Column(name = "billing_period")
  private BillingPeriod billingPeriod;

  @Column(name = "plan_slots")
  private Integer planSlots;

  @Column(name = "extra_slots")
  private Integer extraSlots;

  /** Extra slots after a change scheduled for the renewal, or null when none is scheduled. */
  @Column(name = "extra_slots_at_renewal")
  private Integer extraSlotsAtRenewal;

  @Column(name = "current_term_start")
  private Instant currentTermStart;

  @Column(name = "current_term_end")
  private Instant currentTermEnd;

  /** When the subscription was first seen cancelled; the grace period runs from here. */
  @Column(name = "ended_at")
  private Instant endedAt;

  @Column(name = "has_payment_method")
  private boolean hasPaymentMethod;

  @Column(name = "last_synced_at")
  private Instant lastSyncedAt;

  protected AccountBilling() {
  }

  public AccountBilling(String accountId, PlanKind planKind) {
    this.accountId = accountId;
    this.planKind = planKind;
    this.status = planKind.isBilledThroughChargebee() ? BillingStatus.TRIAL : BillingStatus.COMPLIMENTARY;
  }

  /** Slots the subscription pays for: the plan's plus the add-ons'. */
  public int paidSlots() {
    return (planSlots == null ? 0 : planSlots) + (extraSlots == null ? 0 : extraSlots);
  }

  public String getAccountId() { return accountId; }
  public PlanKind getPlanKind() { return planKind; }
  public void setPlanKind(PlanKind planKind) { this.planKind = planKind; }
  public BillingStatus getStatus() { return status; }
  public void setStatus(BillingStatus status) { this.status = status; }
  public Instant getTrialEndsAt() { return trialEndsAt; }
  public void setTrialEndsAt(Instant trialEndsAt) { this.trialEndsAt = trialEndsAt; }
  public String getChargebeeCustomerId() { return chargebeeCustomerId; }
  public void setChargebeeCustomerId(String chargebeeCustomerId) { this.chargebeeCustomerId = chargebeeCustomerId; }
  public String getChargebeeSubscriptionId() { return chargebeeSubscriptionId; }
  public void setChargebeeSubscriptionId(String chargebeeSubscriptionId) { this.chargebeeSubscriptionId = chargebeeSubscriptionId; }
  public String getPlanPriceId() { return planPriceId; }
  public void setPlanPriceId(String planPriceId) { this.planPriceId = planPriceId; }
  public String getPlanName() { return planName; }
  public void setPlanName(String planName) { this.planName = planName; }
  public BillingPeriod getBillingPeriod() { return billingPeriod; }
  public void setBillingPeriod(BillingPeriod billingPeriod) { this.billingPeriod = billingPeriod; }
  public Integer getPlanSlots() { return planSlots; }
  public void setPlanSlots(Integer planSlots) { this.planSlots = planSlots; }
  public Integer getExtraSlots() { return extraSlots; }
  public void setExtraSlots(Integer extraSlots) { this.extraSlots = extraSlots; }
  public Integer getExtraSlotsAtRenewal() { return extraSlotsAtRenewal; }
  public void setExtraSlotsAtRenewal(Integer extraSlotsAtRenewal) { this.extraSlotsAtRenewal = extraSlotsAtRenewal; }
  public Instant getCurrentTermStart() { return currentTermStart; }
  public void setCurrentTermStart(Instant currentTermStart) { this.currentTermStart = currentTermStart; }
  public Instant getCurrentTermEnd() { return currentTermEnd; }
  public void setCurrentTermEnd(Instant currentTermEnd) { this.currentTermEnd = currentTermEnd; }
  public Instant getEndedAt() { return endedAt; }
  public void setEndedAt(Instant endedAt) { this.endedAt = endedAt; }
  public boolean hasPaymentMethod() { return hasPaymentMethod; }
  public void setHasPaymentMethod(boolean hasPaymentMethod) { this.hasPaymentMethod = hasPaymentMethod; }
  public Instant getLastSyncedAt() { return lastSyncedAt; }
  public void setLastSyncedAt(Instant lastSyncedAt) { this.lastSyncedAt = lastSyncedAt; }
}
