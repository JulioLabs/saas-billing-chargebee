package com.example.billing.account;

/**
 * Who decides an account's slots. Only {@link #STANDARD} accounts are billed through Chargebee and have their slots written by the sync; for the
 * others we set the slots ourselves and a sync never overwrites them.
 */
public enum PlanKind {

  /** Self-serve: the app's trial, then a Chargebee subscription. */
  STANDARD,

  /** A deal agreed directly (e.g. an agency), paid outside the self-serve flow. */
  MANAGED,

  /** Your own accounts. */
  INTERNAL,

  /** Customers who existed before billing and keep what they have for free. */
  GRANDFATHERED;

  public boolean isBilledThroughChargebee() {
    return this == STANDARD;
  }
}
