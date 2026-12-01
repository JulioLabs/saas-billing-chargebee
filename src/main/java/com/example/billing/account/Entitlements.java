package com.example.billing.account;

/**
 * Where billing reaches your product. Implement this against your own model; the sync and the jobs call it, and nothing else in the product needs
 * to know about Chargebee.
 */
public interface Entitlements {

  /**
   * How many slots (seats, domains, projects...) the account may use. Existing usage over the limit keeps working: the limit only stops new
   * ones from being added.
   */
  void setSlotLimit(String accountId, int slots);

  /** Whether the account's customer-facing output (sites, widgets, API) is served. Switched off after a trial or plan ends and its grace runs out. */
  void setServing(String accountId, boolean serving);
}
