package com.example.billing.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.AccountBillingRepository;
import com.example.billing.account.BillingStatus;
import com.example.billing.account.Entitlements;
import com.example.billing.account.PlanKind;
import com.example.billing.catalog.BillingCatalog;
import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.BillingAddress;
import com.example.billing.chargebee.ChargebeeClient.HostedPage;
import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import com.example.billing.chargebee.ChargebeeClient.Subscription;
import com.example.billing.chargebee.ChargebeeClient.SubscriptionItem;
import com.example.billing.chargebee.ChargebeeException;
import com.example.billing.india.Gstin;
import com.example.billing.india.PlaceOfSupply;
import com.example.billing.sync.BillingSyncService;
import org.springframework.stereotype.Service;

/**
 * The customer-facing billing operations. Every payment screen is a Chargebee-hosted page that we redirect to, so card details never reach our
 * servers and there is no PCI scope on our side. Razorpay is connected as the gateway inside Chargebee; this app never holds Razorpay keys.
 */
@Service
public class BillingService {

  private final ChargebeeClient chargebee;
  private final AccountBillingRepository repository;
  private final BillingCatalog catalog;
  private final BillingSyncService syncService;
  private final Entitlements entitlements;
  private final BillingProperties properties;
  private final Clock clock;

  public BillingService(ChargebeeClient chargebee, AccountBillingRepository repository, BillingCatalog catalog, BillingSyncService syncService,
        Entitlements entitlements, BillingProperties properties, Optional<Clock> clock) {
    this.chargebee = chargebee;
    this.repository = repository;
    this.catalog = catalog;
    this.syncService = syncService;
    this.entitlements = entitlements;
    this.properties = properties;
    this.clock = clock.orElse(Clock.systemUTC());
  }

  /** At sign-up: the app's own trial, no card and nothing in Chargebee yet. Call it from your sign-up flow. */
  public AccountBilling startTrial(String accountId) {
    AccountBilling billing = new AccountBilling(accountId, PlanKind.STANDARD);
    billing.setTrialEndsAt(clock.instant().plus(Duration.ofDays(properties.trialDays())));
    entitlements.setSlotLimit(accountId, properties.trialSlots());
    return repository.save(billing);
  }

  public AccountBilling billingOf(String accountId) {
    return repository.findById(accountId).orElseThrow(() -> new IllegalStateException("No billing row for account " + accountId));
  }

  /**
   * Saves the billing details before checkout, so the very first invoice already carries the right tax treatment. Creates the Chargebee customer
   * when needed. For India it checks the GSTIN's format, check character and that its state code matches the address.
   */
  public void saveBillingDetails(String accountId, String email, BillingAddress address, String gstin) {
    String country = address.country() == null ? null : address.country().toUpperCase();
    String normalizedGstin = Gstin.normalize(gstin);
    if ("IN".equals(country)) {
      String stateGstCode = PlaceOfSupply.gstCode(address.stateCode()).orElseThrow(() -> new IllegalArgumentException("Choose a state"));
      if (normalizedGstin != null && !normalizedGstin.isBlank()
            && (!Gstin.isValid(normalizedGstin) || !Gstin.stateCode(normalizedGstin).equals(stateGstCode))) {
        throw new IllegalArgumentException("This GSTIN isn't valid for the chosen state");
      }
    } else {
      normalizedGstin = null;
    }
    AccountBilling billing = billingOf(accountId);
    if (billing.getPlanPriceId() != null) {
      String locked = chargebee.retrieveItemPrice(billing.getPlanPriceId()).currency();
      if (!locked.equals(catalog.currencyForCountry(country))) {
        throw new IllegalArgumentException("A billing country with another currency needs a new account; contact support");
      }
    }
    String customerId = ensureCustomer(billing, email, address.company());
    chargebee.updateBillingInfo(customerId, address, normalizedGstin, !"IN".equals(country));
    PlaceOfSupply.of(country, address.stateCode()).ifPresent(place -> chargebee.updateCustomField(customerId, PlaceOfSupply.CUSTOM_FIELD, place));
  }

  /** The plans this account may choose: in its billing country's currency, or in the currency it has already paid in. */
  public List<ItemPrice> plans(String accountId) {
    AccountBilling billing = billingOf(accountId);
    return catalog.plansFor(accountId, currencyOf(billing));
  }

  /**
   * A hosted checkout for the chosen plan. It pre-fills enough extra slots for what the account already uses, so nobody is over the limit after
   * paying, and carries a running trial over: the first charge happens when the trial would have ended, so choosing early costs nothing.
   */
  public String checkout(String accountId, String planPriceId, int slotsInUse) {
    AccountBilling billing = billingOf(accountId);
    if (billing.getChargebeeCustomerId() == null) {
      throw new IllegalStateException("Billing details come first");
    }
    ItemPrice plan = plans(accountId).stream().filter(p -> p.id().equals(planPriceId)).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Plan not offered to this account"));
    int planSlots = BillingCatalog.slotsOf(plan);
    int extra = Math.max(0, slotsInUse - planSlots);
    ItemPrice slot = extra > 0 ? catalog.slotPriceFor(plan) : null;
    Instant trialEnd = billing.getStatus() == BillingStatus.TRIAL && billing.getTrialEndsAt() != null && billing.getTrialEndsAt().isAfter(clock.instant())
          ? billing.getTrialEndsAt() : null;
    HostedPage page = chargebee.checkoutNew(billing.getChargebeeCustomerId(), plan.id(), slot == null ? null : slot.id(), extra, trialEnd, returnUrl());
    return page.url();
  }

  /**
   * A hosted page that moves the subscription to another plan and its extra slots to the new plan's slot price. Plan changes in Chargebee's
   * portal keep the old add-on price, so a monthly slot on a yearly plan would be billed twelve times over: turn them off in the portal settings.
   */
  public String changePlan(String accountId, String planPriceId) {
    AccountBilling billing = billingOf(accountId);
    ItemPrice plan = plans(accountId).stream().filter(p -> p.id().equals(planPriceId)).findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Plan not offered to this account"));
    Subscription subscription = chargebee.retrieveSubscription(billing.getChargebeeSubscriptionId());
    int extra = billing.getExtraSlots() == null ? 0 : billing.getExtraSlots();
    List<SubscriptionItem> items = new ArrayList<>(List.of(new SubscriptionItem(plan.id(), "plan", 1)));
    if (extra > 0) {
      items.add(new SubscriptionItem(catalog.slotPriceFor(plan).id(), "addon", extra));
    }
    return chargebee.checkoutExisting(subscription.id(), items, returnUrl()).url();
  }

  /** Back from a hosted page: sync now rather than wait for the webhook, so the page the customer lands on is already right. */
  public AccountBilling handleReturn(String accountId, String hostedPageId) {
    AccountBilling billing = billingOf(accountId);
    HostedPage page = chargebee.retrieveHostedPage(hostedPageId);
    if ("succeeded".equals(page.state()) && billing.getChargebeeCustomerId() != null && billing.getChargebeeCustomerId().equals(page.customerId())
          && page.subscriptionId() != null) {
      billing.setChargebeeSubscriptionId(page.subscriptionId());
    }
    return syncService.sync(billing).billing();
  }

  public String portalUrl(String accountId) {
    return chargebee.createPortalSession(billingOf(accountId).getChargebeeCustomerId(), returnUrl());
  }

  public String payNowUrl(String accountId) {
    return chargebee.collectNow(billingOf(accountId).getChargebeeCustomerId(), returnUrl()).url();
  }

  private String ensureCustomer(AccountBilling billing, String email, String company) {
    if (billing.getChargebeeCustomerId() != null) {
      return billing.getChargebeeCustomerId();
    }
    String customerId = properties.chargebee().customerIdPrefix() + billing.getAccountId();
    try {
      chargebee.createCustomer(customerId, email, company);
    } catch (ChargebeeException e) {
      if (!e.isDuplicate()) {
        throw e;
      }
    }
    billing.setChargebeeCustomerId(customerId);
    repository.save(billing);
    return customerId;
  }

  /** A Chargebee customer stays in one currency: once a plan was bought, that plan's currency. Before that, the billing country's. */
  private String currencyOf(AccountBilling billing) {
    if (billing.getPlanPriceId() != null) {
      return chargebee.retrieveItemPrice(billing.getPlanPriceId()).currency();
    }
    String country = billing.getChargebeeCustomerId() == null ? null
          : chargebee.retrieveCustomer(billing.getChargebeeCustomerId()).map(ChargebeeClient.Customer::billingCountry).orElse(null);
    return catalog.currencyForCountry(country);
  }

  private String returnUrl() {
    return properties.appBaseUrl() + "/billing/return";
  }
}
