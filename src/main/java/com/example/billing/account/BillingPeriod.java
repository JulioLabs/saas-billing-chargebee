package com.example.billing.account;

/** A plan's billing period, from the Chargebee price's {@code period_unit}. */
public enum BillingPeriod {
  MONTHLY(30),
  YEARLY(365);

  private final int nominalDays;

  BillingPeriod(int nominalDays) {
    this.nominalDays = nominalDays;
  }

  public int nominalDays() {
    return nominalDays;
  }

  public static BillingPeriod fromPeriodUnit(String periodUnit) {
    return "year".equals(periodUnit) ? YEARLY : MONTHLY;
  }
}
