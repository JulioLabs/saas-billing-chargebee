package com.example.billing.sync;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.AccountBillingRepository;
import com.example.billing.account.BillingPeriod;
import com.example.billing.account.BillingStatus;
import com.example.billing.account.Entitlements;
import com.example.billing.catalog.BillingCatalog;
import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import com.example.billing.chargebee.ChargebeeClient.Subscription;
import com.example.billing.chargebee.ChargebeeClient.SubscriptionItem;
import com.example.billing.chargebee.ChargebeeException;
import com.example.billing.india.IndiaTaxFields;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Copies an account's Chargebee state into {@link AccountBilling} and its slots into {@link Entitlements}. Every webhook, checkout return and
 * nightly reconcile ends here, and it always re-reads the customer and subscription from Chargebee instead of trusting an event's payload. So
 * duplicate, missed or out-of-order events all end in the same state, and there is one code path to test.
 */
@Service
public class BillingSyncService {

  private static final Logger log = LoggerFactory.getLogger(BillingSyncService.class);

  private final ChargebeeClient chargebee;
  private final AccountBillingRepository repository;
  private final Entitlements entitlements;
  private final IndiaTaxFields indiaTaxFields;
  private final BillingProperties properties;
  private final Clock clock;

  public BillingSyncService(ChargebeeClient chargebee, AccountBillingRepository repository, Entitlements entitlements,
        Optional<IndiaTaxFields> indiaTaxFields, BillingProperties properties, Optional<Clock> clock) {
    this.chargebee = chargebee;
    this.repository = repository;
    this.entitlements = entitlements;
    this.indiaTaxFields = indiaTaxFields.orElse(null);
    this.properties = properties;
    this.clock = clock.orElse(Clock.systemUTC());
  }

  /** The updated row, and whether anything the customer would notice changed (for an activity feed or an email). */
  public record SyncResult(AccountBilling billing, boolean changed) {
  }

  /** Re-reads the account from Chargebee and stores it. Accounts that aren't billed through Chargebee, or have no customer yet, are left alone. */
  @Transactional
  public SyncResult sync(AccountBilling billing) {
    if (!billing.getPlanKind().isBilledThroughChargebee() || billing.getChargebeeCustomerId() == null) {
      return new SyncResult(billing, false);
    }
    String before = snapshot(billing);

    chargebee.retrieveCustomer(billing.getChargebeeCustomerId()).ifPresent(customer -> {
      billing.setHasPaymentMethod(customer.hasPaymentMethod());
      if (indiaTaxFields != null) {
        indiaTaxFields.apply(customer);
      }
    });

    Subscription subscription = findSubscription(billing);
    if (subscription != null) {
      apply(billing, subscription);
    }
    billing.setLastSyncedAt(clock.instant());
    AccountBilling saved = repository.save(billing);
    if (subscription != null) {
      entitlements.setSlotLimit(saved.getAccountId(), saved.getStatus() == BillingStatus.CANCELLED ? 0 : saved.paidSlots());
      if (saved.getStatus() != BillingStatus.CANCELLED) {
        entitlements.setServing(saved.getAccountId(), true);
      }
    }
    boolean changed = !before.equals(snapshot(saved));
    if (changed) {
      log.info("Billing of account {} synced: {} -> {}", saved.getAccountId(), before, snapshot(saved));
    }
    return new SyncResult(saved, changed);
  }

  /**
   * Syncs the account a Chargebee customer belongs to. Empty for customers that aren't ours (created by hand, or by another app on the same
   * site): ours are the configured prefix plus the account id, which also finds an account whose checkout return we never saw.
   */
  @Transactional
  public Optional<SyncResult> syncCustomer(String customerId) {
    Optional<AccountBilling> billing = repository.findByChargebeeCustomerId(customerId);
    if (billing.isEmpty()) {
      String prefix = properties.chargebee().customerIdPrefix();
      if (customerId == null || !customerId.startsWith(prefix)) {
        return Optional.empty();
      }
      billing = repository.findById(customerId.substring(prefix.length())).filter(row -> row.getChargebeeCustomerId() == null);
      billing.ifPresent(row -> row.setChargebeeCustomerId(customerId));
    }
    return billing.map(this::sync);
  }

  /** The subscription we recorded, else the customer's newest live one (e.g. from a checkout whose return we never saw). */
  private Subscription findSubscription(AccountBilling billing) {
    if (billing.getChargebeeSubscriptionId() != null) {
      try {
        return chargebee.retrieveSubscription(billing.getChargebeeSubscriptionId());
      } catch (ChargebeeException e) {
        if (!e.isNotFound()) {
          throw e;
        }
      }
    }
    List<Subscription> all = chargebee.listSubscriptions(billing.getChargebeeCustomerId());
    return all.stream()
          .filter(s -> !"cancelled".equals(s.status()))
          .findFirst()
          .or(() -> all.stream().findFirst())
          .map(s -> chargebee.retrieveSubscription(s.id()))
          .orElse(null);
  }

  private void apply(AccountBilling billing, Subscription subscription) {
    Map<String, ItemPrice> prices = new HashMap<>();
    billing.setChargebeeSubscriptionId(subscription.id());
    boolean paymentInProgress = subscription.dueInvoicesCount() > 0 && chargebee.unpaidInvoicesHavePaymentInProgress(subscription.id());
    billing.setStatus(mapStatus(subscription, paymentInProgress));
    if (billing.getStatus() != BillingStatus.CANCELLED) {
      billing.setEndedAt(null);
    } else if (billing.getEndedAt() == null) {
      billing.setEndedAt(clock.instant());
    }
    billing.setCurrentTermStart(subscription.currentTermStart());
    billing.setCurrentTermEnd(subscription.currentTermEnd() != null ? subscription.currentTermEnd() : subscription.trialEnd());

    subscription.plan().ifPresent(item -> {
      ItemPrice plan = price(prices, item.itemPriceId());
      billing.setPlanPriceId(plan.id());
      billing.setPlanName(plan.name());
      billing.setBillingPeriod(BillingPeriod.fromPeriodUnit(plan.periodUnit()));
      Integer slots = BillingCatalog.slotsOf(plan);
      if (slots == null) {
        log.warn("Plan price {} has no 'slots' metadata; counting it as 1 slot", plan.id());
      }
      billing.setPlanSlots(slots == null ? 1 : slots);
    });
    billing.setExtraSlots(addonSlots(prices, subscription.items()));
    billing.setExtraSlotsAtRenewal(subscription.itemsAtRenewal() == null ? null : addonSlots(prices, subscription.itemsAtRenewal()));
  }

  /** Slots from add-ons: quantity times the add-on's {@code slots} metadata. Add-ons without it (a support package, say) give none. */
  private int addonSlots(Map<String, ItemPrice> prices, List<SubscriptionItem> items) {
    return items.stream()
          .filter(item -> "addon".equals(item.itemType()))
          .mapToInt(item -> Objects.requireNonNullElse(BillingCatalog.slotsOf(price(prices, item.itemPriceId())), 0) * item.quantity())
          .sum();
  }

  private ItemPrice price(Map<String, ItemPrice> cache, String itemPriceId) {
    return cache.computeIfAbsent(itemPriceId, chargebee::retrieveItemPrice);
  }

  /**
   * Chargebee's subscription status to ours. A subscription still in a trial carried over from the app, or not started yet, is already paid for.
   * Unpaid invoices make it past due, unless a payment for them is already in progress (an e-mandate debit waiting out its pre-debit notice).
   */
  public static BillingStatus mapStatus(Subscription subscription, boolean paymentInProgress) {
    boolean pastDue = subscription.dueInvoicesCount() > 0 && !paymentInProgress;
    return switch (subscription.status()) {
      case "in_trial", "future", "active" -> pastDue ? BillingStatus.PAST_DUE : BillingStatus.ACTIVE;
      case "non_renewing" -> pastDue ? BillingStatus.PAST_DUE : BillingStatus.NON_RENEWING;
      case "paused" -> BillingStatus.PAST_DUE;
      case "cancelled" -> BillingStatus.CANCELLED;
      default -> throw new IllegalStateException("Unknown Chargebee subscription status: " + subscription.status());
    };
  }

  private static String snapshot(AccountBilling b) {
    return b.getStatus() + "|" + b.getPlanPriceId() + "|" + b.paidSlots() + "|" + b.getExtraSlotsAtRenewal() + "|" + b.getCurrentTermEnd() + "|"
          + b.hasPaymentMethod();
  }
}
