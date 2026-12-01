package com.example.billing.slots;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import com.example.billing.account.BillingPeriod;
import org.junit.jupiter.api.Test;

class SlotQuoteTest {

  private static final Instant NOW = Instant.parse("2026-10-26T00:00:00Z");

  @Test
  void of_YearlyWithMoreThanFreeDaysLeft_ChargesTimeAfterFreeDays() {
    // 107 days to renewal on a 365-day term: 19900 × 77 / 365 = 4198 cents, rounded down to $41
    Instant renewsAt = NOW.plus(Duration.ofDays(107));
    SlotQuote quote = SlotQuote.of(19_900, BillingPeriod.YEARLY, NOW, renewsAt.minus(Duration.ofDays(365)), renewsAt, 30, 500);

    assertThat(quote.chargeNow()).isEqualTo(4_100);
    assertThat(quote.credit()).isZero();
    assertThat(quote.freeUntil()).isEqualTo(NOW.plus(Duration.ofDays(30)));
  }

  @Test
  void of_MonthlyNearRenewal_CreditsRemainingFreeDays() {
    // 8 days to renewal: credit 2900 × 22 / 30 = 2126 cents, rounded down to $21
    Instant renewsAt = NOW.plus(Duration.ofDays(8));
    SlotQuote quote = SlotQuote.of(2_900, BillingPeriod.MONTHLY, NOW, renewsAt.minus(Duration.ofDays(30)), renewsAt, 30, 500);

    assertThat(quote.chargeNow()).isZero();
    assertThat(quote.credit()).isEqualTo(2_100);
  }

  @Test
  void of_AmountUnderMinimum_IsDroppedAndSlotFreeUntilRenewal() {
    // 28 days to renewal: credit 2900 × 2 / 30 = 193 cents, under the $5 minimum
    Instant renewsAt = NOW.plus(Duration.ofDays(28));
    SlotQuote quote = SlotQuote.of(2_900, BillingPeriod.MONTHLY, NOW, renewsAt.minus(Duration.ofDays(30)), renewsAt, 30, 500);

    assertThat(quote.chargeNow()).isZero();
    assertThat(quote.credit()).isZero();
    assertThat(quote.freeUntil()).isEqualTo(renewsAt);
  }

  @Test
  void of_WithoutTermStart_UsesNominalPeriodLength() {
    Instant renewsAt = NOW.plus(Duration.ofDays(200));
    SlotQuote quote = SlotQuote.of(19_900, BillingPeriod.YEARLY, NOW, null, renewsAt, 30, 500);

    // 19900 × 170 / 365 = 9268 cents, rounded down to $92
    assertThat(quote.chargeNow()).isEqualTo(9_200);
  }
}
