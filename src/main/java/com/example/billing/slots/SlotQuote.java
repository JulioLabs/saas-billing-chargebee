package com.example.billing.slots;

import java.time.Duration;
import java.time.Instant;

import com.example.billing.account.BillingPeriod;

/**
 * What adding one slot costs when every new slot gets its first {@code freeDays} free. The slot is added without proration, so Chargebee bills it in
 * full from the next renewal; this quote covers the time until then. With D the days until the renewal, T the days in the current term and P the
 * nominal length of a term (30 or 365):
 *
 * <ul>
 *   <li>D &gt; freeDays: charge now for the days after the free ones, {@code price × (D − freeDays) / T};</li>
 *   <li>otherwise: nothing now, and promotional credit {@code price × (freeDays − D) / P}, so the free days carry past the renewal (those days
 *   fall in the next term, so they're priced at its length).</li>
 * </ul>
 *
 * <p>Both are rounded down to whole currency units, and amounts under {@code minCharge} are dropped: generous rather than exact, so nobody gets
 * a $0.37 invoice. When both are dropped the slot is simply free until the renewal.
 */
public record SlotQuote(long slotPrice, long chargeNow, long credit, Instant freeUntil, Instant renewsAt) {

  private static final long SECONDS_PER_DAY = 86_400;

  public static SlotQuote of(long slotPrice, BillingPeriod period, Instant now, Instant termStart, Instant renewsAt, int freeDays, long minCharge) {
    long daysToRenewal = Math.max(0, Duration.between(now, renewsAt).getSeconds() / SECONDS_PER_DAY);
    long termDays = termStart == null ? period.nominalDays() : Math.max(1, Duration.between(termStart, renewsAt).getSeconds() / SECONDS_PER_DAY);

    long chargeNow = 0;
    long credit = 0;
    if (daysToRenewal > freeDays) {
      chargeNow = roundDown(slotPrice * (daysToRenewal - freeDays) / termDays, minCharge);
    } else {
      credit = roundDown(slotPrice * (freeDays - daysToRenewal) / period.nominalDays(), minCharge);
    }
    Instant freeUntil = chargeNow == 0 && credit == 0 ? renewsAt : now.plus(Duration.ofDays(freeDays));
    return new SlotQuote(slotPrice, chargeNow, credit, freeUntil, renewsAt);
  }

  /** Down to whole units (100 cents or paise), zero when under the minimum. */
  private static long roundDown(long amount, long minCharge) {
    long whole = amount / 100 * 100;
    return whole < minCharge ? 0 : whole;
  }
}
