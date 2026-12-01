package com.example.billing.jobs;

import java.time.Duration;
import java.time.Instant;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;

/**
 * Whether an account's customer-facing output should still be served. A lapsed account isn't switched off at once: an expired trial gets a short
 * grace, an ended plan a longer one, and the dashboard stays open throughout so the customer can always choose a plan and come straight back.
 */
public final class ServingPolicy {

  private ServingPolicy() {
  }

  public static boolean shouldServe(AccountBilling billing, Instant now, BillingProperties properties) {
    if (!billing.getPlanKind().isBilledThroughChargebee()) {
      return true;
    }
    return switch (billing.getStatus()) {
      case TRIAL_EXPIRED -> billing.getTrialEndsAt() == null
            || now.isBefore(billing.getTrialEndsAt().plus(Duration.ofDays(properties.graceAfterTrialDays())));
      case CANCELLED -> billing.getEndedAt() == null || now.isBefore(billing.getEndedAt().plus(Duration.ofDays(properties.graceAfterPlanDays())));
      default -> true;
    };
  }
}
