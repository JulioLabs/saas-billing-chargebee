package com.example.billing;

import java.util.List;
import java.util.Map;

/** Shared test configuration. No real site, key or credentials: none are needed, Chargebee is mocked. */
public final class TestData {

  private TestData() {
  }

  public static BillingProperties properties() {
    return new BillingProperties(BillingProperties.Mode.ON, List.of(), "https://app.example.com", 30, 1, 30, Map.of("USD", 500L, "INR", 50_000L), 8,
          30, new BillingProperties.Chargebee("example-test", "test-key", "hook-user", "hook-pass", "acct-", "extra-slot", "USD",
          Map.of("INR", List.of("IN"))));
  }
}
