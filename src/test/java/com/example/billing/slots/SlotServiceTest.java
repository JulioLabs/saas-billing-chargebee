package com.example.billing.slots;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import com.example.billing.chargebee.ChargebeeClient.SubscriptionItem;
import org.junit.jupiter.api.Test;

class SlotServiceTest {

  private static final ItemPrice SLOT = new ItemPrice("extra-slot-usd-monthly", "extra-slot", "addon", "Extra slot", 2_900, "USD", 1, "month",
        Map.of("slots", 1));
  private static final SubscriptionItem PLAN = new SubscriptionItem("starter-usd-monthly", "plan", 1);

  @Test
  void withSlotQuantity_WithoutAddon_AddsOne() {
    assertThat(SlotService.withSlotQuantity(List.of(PLAN), SLOT, 1))
          .containsExactly(PLAN, new SubscriptionItem("extra-slot-usd-monthly", "addon", 1));
  }

  @Test
  void withSlotQuantity_WithAddon_RaisesQuantity() {
    List<SubscriptionItem> items = List.of(PLAN, new SubscriptionItem("extra-slot-usd-monthly", "addon", 2));
    assertThat(SlotService.withSlotQuantity(items, SLOT, 1)).contains(new SubscriptionItem("extra-slot-usd-monthly", "addon", 3));
  }

  @Test
  void withSlotQuantity_RemovingLastSlot_DropsAddon() {
    List<SubscriptionItem> items = List.of(PLAN, new SubscriptionItem("extra-slot-usd-monthly", "addon", 1));
    assertThat(SlotService.withSlotQuantity(items, SLOT, -1)).containsExactly(PLAN);
  }

  @Test
  void withSlotQuantity_RemovingWithoutAddon_Throws() {
    assertThatThrownBy(() -> SlotService.withSlotQuantity(List.of(PLAN), SLOT, -1)).isInstanceOf(IllegalStateException.class);
  }
}
