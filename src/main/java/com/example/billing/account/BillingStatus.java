package com.example.billing.account;

/**
 * An account's billing status. {@link #TRIAL} and {@link #TRIAL_EXPIRED} are tracked by the app alone (no Chargebee subscription exists yet); the
 * others mirror the subscription, except {@link #COMPLIMENTARY}, which every non-{@link PlanKind#STANDARD} account has.
 */
public enum BillingStatus {
  TRIAL,
  TRIAL_EXPIRED,
  ACTIVE,
  PAST_DUE,
  NON_RENEWING,
  CANCELLED,
  COMPLIMENTARY
}
