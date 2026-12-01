package com.example.billing.slots;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.BillingStatus;
import com.example.billing.catalog.BillingCatalog;
import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import com.example.billing.chargebee.ChargebeeClient.Subscription;
import com.example.billing.chargebee.ChargebeeClient.SubscriptionItem;
import com.example.billing.chargebee.ChargebeeException;
import com.example.billing.sync.BillingSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Adds and removes extra slots in our own dialog rather than Chargebee's portal, because the portal would apply standard proration instead of
 * the free days. Adding uses the card Chargebee already holds; no hosted page is needed.
 */
@Service
public class SlotService {

  private static final Logger log = LoggerFactory.getLogger(SlotService.class);

  private final ChargebeeClient chargebee;
  private final BillingCatalog catalog;
  private final BillingSyncService syncService;
  private final BillingProperties properties;
  private final Clock clock;

  public SlotService(ChargebeeClient chargebee, BillingCatalog catalog, BillingSyncService syncService, BillingProperties properties,
        Optional<Clock> clock) {
    this.chargebee = chargebee;
    this.catalog = catalog;
    this.syncService = syncService;
    this.properties = properties;
    this.clock = clock.orElse(Clock.systemUTC());
  }

  /** What one more slot would cost now; shown in the dialog before the customer confirms. */
  public SlotQuote quote(AccountBilling billing) {
    requireActive(billing);
    ItemPrice plan = chargebee.retrieveItemPrice(billing.getPlanPriceId());
    ItemPrice slot = catalog.slotPriceFor(plan);
    return SlotQuote.of(slot.price(), billing.getBillingPeriod(), clock.instant(), billing.getCurrentTermStart(), billing.getCurrentTermEnd(),
          properties.freeSlotDays(), properties.minChargeFor(plan.currency()));
  }

  /**
   * Adds one slot. The quantity goes up without proration (billed in full from the renewal), then the quote's charge or credit is applied. The
   * request id is the idempotency key, so a double click charges once. If the charge fails, the slot stays and Chargebee's dunning chases the
   * invoice: losing one slot's prorated amount beats taking a slot away.
   */
  public SlotQuote addSlot(AccountBilling billing, String requestId) {
    SlotQuote quote = quote(billing);
    ItemPrice plan = chargebee.retrieveItemPrice(billing.getPlanPriceId());
    ItemPrice slot = catalog.slotPriceFor(plan);
    Subscription subscription = chargebee.retrieveSubscription(billing.getChargebeeSubscriptionId());
    chargebee.updateItems(subscription.id(), withSlotQuantity(subscription.items(), slot, +1), false);

    String customerId = billing.getChargebeeCustomerId();
    try {
      if (quote.chargeNow() > 0) {
        chargebee.chargeNow(customerId, subscription.id(), quote.chargeNow(), "Extra slot until the next renewal", "slot-charge-" + requestId);
      } else if (quote.credit() > 0) {
        chargebee.addPromotionalCredits(customerId, quote.credit(), plan.currency(), "Free days for a new slot", "slot-credit-" + requestId);
      }
    } catch (ChargebeeException e) {
      log.warn("Slot added for account {}, but its charge or credit failed: {}", billing.getAccountId(), e.getApiErrorCode());
    }
    syncService.sync(billing);
    return quote;
  }

  /** Removes one extra slot at the end of the term, with no refund. Only allowed while a slot is free: the caller checks usage. */
  public void removeSlotAtRenewal(AccountBilling billing) {
    requireActive(billing);
    ItemPrice slot = catalog.slotPriceFor(chargebee.retrieveItemPrice(billing.getPlanPriceId()));
    Subscription subscription = chargebee.retrieveSubscription(billing.getChargebeeSubscriptionId());
    chargebee.updateItems(subscription.id(), withSlotQuantity(subscription.items(), slot, -1), true);
    syncService.sync(billing);
  }

  static List<SubscriptionItem> withSlotQuantity(List<SubscriptionItem> items, ItemPrice slot, int delta) {
    List<SubscriptionItem> result = new ArrayList<>();
    boolean found = false;
    for (SubscriptionItem item : items) {
      if (item.itemPriceId().equals(slot.id())) {
        found = true;
        int quantity = item.quantity() + delta;
        if (quantity > 0) {
          result.add(new SubscriptionItem(item.itemPriceId(), item.itemType(), quantity));
        }
      } else {
        result.add(item);
      }
    }
    if (!found && delta > 0) {
      result.add(new SubscriptionItem(slot.id(), "addon", delta));
    }
    if (!found && delta < 0) {
      throw new IllegalStateException("No extra slot to remove");
    }
    return result;
  }

  private static void requireActive(AccountBilling billing) {
    if (billing.getStatus() != BillingStatus.ACTIVE || billing.getChargebeeSubscriptionId() == null) {
      throw new IllegalStateException("Slots can only be changed on an active subscription");
    }
  }
}
