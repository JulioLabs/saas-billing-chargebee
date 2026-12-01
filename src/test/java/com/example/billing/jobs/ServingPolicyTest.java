package com.example.billing.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import com.example.billing.TestData;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.BillingStatus;
import com.example.billing.account.PlanKind;
import org.junit.jupiter.api.Test;

class ServingPolicyTest {

  private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");

  @Test
  void shouldServe_TrialExpiredWithinGrace_ReturnsTrue() {
    AccountBilling billing = new AccountBilling("1", PlanKind.STANDARD);
    billing.setStatus(BillingStatus.TRIAL_EXPIRED);
    billing.setTrialEndsAt(NOW.minus(Duration.ofDays(7)));
    assertThat(ServingPolicy.shouldServe(billing, NOW, TestData.properties())).isTrue();
  }

  @Test
  void shouldServe_TrialExpiredPastGrace_ReturnsFalse() {
    AccountBilling billing = new AccountBilling("1", PlanKind.STANDARD);
    billing.setStatus(BillingStatus.TRIAL_EXPIRED);
    billing.setTrialEndsAt(NOW.minus(Duration.ofDays(9)));
    assertThat(ServingPolicy.shouldServe(billing, NOW, TestData.properties())).isFalse();
  }

  @Test
  void shouldServe_CancelledPastGrace_ReturnsFalse() {
    AccountBilling billing = new AccountBilling("1", PlanKind.STANDARD);
    billing.setStatus(BillingStatus.CANCELLED);
    billing.setEndedAt(NOW.minus(Duration.ofDays(31)));
    assertThat(ServingPolicy.shouldServe(billing, NOW, TestData.properties())).isFalse();
  }

  @Test
  void shouldServe_GrandfatheredAccount_AlwaysTrue() {
    assertThat(ServingPolicy.shouldServe(new AccountBilling("1", PlanKind.GRANDFATHERED), NOW, TestData.properties())).isTrue();
  }
}
