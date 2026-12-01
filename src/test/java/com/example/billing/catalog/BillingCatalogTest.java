package com.example.billing.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import org.junit.jupiter.api.Test;

class BillingCatalogTest {

  private static ItemPrice plan(Map<String, Object> metadata) {
    return new ItemPrice("starter-usd-monthly", "starter", "plan", "Starter", 2_900, "USD", 1, "month", metadata);
  }

  @Test
  void slotsOf_WithNumberOrText_ReturnsSlots() {
    assertThat(BillingCatalog.slotsOf(plan(Map.of("slots", 3)))).isEqualTo(3);
    assertThat(BillingCatalog.slotsOf(plan(Map.of("slots", "2")))).isEqualTo(2);
  }

  @Test
  void slotsOf_WithoutOrInvalidMetadata_ReturnsNull() {
    assertThat(BillingCatalog.slotsOf(plan(Map.of()))).isNull();
    assertThat(BillingCatalog.slotsOf(plan(Map.of("slots", "many")))).isNull();
    assertThat(BillingCatalog.slotsOf(plan(Map.of("slots", -1)))).isNull();
  }

  @Test
  void isOfferedTo_PublicPlan_IsOfferedToEveryone() {
    assertThat(BillingCatalog.isOfferedTo(plan(Map.of("slots", 1, "show_in_app", true)), "42")).isTrue();
  }

  @Test
  void isOfferedTo_PrivatePlan_IsOfferedOnlyToListedAccounts() {
    ItemPrice deal = plan(Map.of("slots", 25, "offer_to_accounts", "7, 42"));
    assertThat(BillingCatalog.isOfferedTo(deal, "42")).isTrue();
    assertThat(BillingCatalog.isOfferedTo(deal, "8")).isFalse();
  }

  @Test
  void isOfferedTo_WithoutSlots_IsNeverOffered() {
    assertThat(BillingCatalog.isOfferedTo(plan(Map.of("show_in_app", true)), "42")).isFalse();
  }
}
