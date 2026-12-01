package com.example.billing;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Billing settings ({@code billing.*}). Secrets come from environment variables, never from the repository: see {@code application.yml}.
 *
 * @param mode          {@code OFF} (no billing at all), {@code ALLOWLIST} (only {@code allowlist} accounts are billed) or {@code ON}
 * @param allowlist     account ids billed in {@code ALLOWLIST} mode, for a real-money check before launch
 * @param appBaseUrl    where hosted pages send the customer back to, e.g. {@code https://app.example.com}
 * @param trialDays     length of the app's own trial (no card needed)
 * @param trialSlots    slots during the trial
 * @param freeSlotDays  days each new slot is free
 * @param minCharge     smallest amount worth charging or crediting, per currency, in the smallest unit (500 = $5.00)
 * @param graceAfterTrialDays days an expired trial keeps being served before it is switched off
 * @param graceAfterPlanDays  days a cancelled plan keeps being served before it is switched off
 */
@ConfigurationProperties("billing")
public record BillingProperties(Mode mode, List<String> allowlist, String appBaseUrl, int trialDays, int trialSlots, int freeSlotDays,
      Map<String, Long> minCharge, int graceAfterTrialDays, int graceAfterPlanDays, Chargebee chargebee) {

  public enum Mode {
    OFF,
    ALLOWLIST,
    ON
  }

  /**
   * @param site                   the Chargebee site name ({@code <site>.chargebee.com}); use a test site until launch
   * @param apiKey                 a full-access API key of that site
   * @param webhookUsername        basic-auth user name configured on the webhook endpoint (Chargebee doesn't sign webhooks)
   * @param webhookPassword        basic-auth password configured on the webhook endpoint
   * @param customerIdPrefix       our customer ids are this prefix plus the account id, so retries can't create duplicates
   * @param extraSlotItemId        the add-on item whose prices sell extra slots
   * @param defaultCurrency        the currency everyone pays in unless their billing country maps to another one
   * @param currencyByCountry      other currencies and the billing countries that pay in them, e.g. {@code INR: [IN]}
   */
  public record Chargebee(String site, String apiKey, String webhookUsername, String webhookPassword, String customerIdPrefix,
        String extraSlotItemId, String defaultCurrency, Map<String, List<String>> currencyByCountry) {
  }

  /** Whether this account is billed at all in the current mode. */
  public boolean billsAccount(String accountId) {
    return switch (mode == null ? Mode.OFF : mode) {
      case OFF -> false;
      case ALLOWLIST -> allowlist != null && allowlist.contains(accountId);
      case ON -> true;
    };
  }

  public boolean isOff() {
    return mode == null || mode == Mode.OFF;
  }

  public long minChargeFor(String currency) {
    return minCharge == null ? 0 : minCharge.getOrDefault(currency, 0L);
  }
}
