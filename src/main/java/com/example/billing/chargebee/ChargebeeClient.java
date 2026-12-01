package com.example.billing.chargebee;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The Chargebee calls billing needs (API v2, Product Catalog 2.0). An interface so the services can be unit-tested with a mock; the
 * implementation is {@link ChargebeeRestClient}, which talks to the REST API directly (about a dozen calls, no SDK needed).
 *
 * <p>Amounts are in the currency's smallest unit (cents, paise). Times are {@link Instant}s.
 */
public interface ChargebeeClient {

  /** The customer with this id, or empty when Chargebee has none. */
  Optional<Customer> retrieveCustomer(String customerId);

  /** Creates a customer with our own id, so a retried create fails as a duplicate instead of making a second customer. */
  Customer createCustomer(String customerId, String email, String company);

  /** Sets a customer-level custom field, e.g. the GST place of supply printed on invoices. */
  void updateCustomField(String customerId, String field, String value);

  /**
   * Sets the billing address and tax registration number, and the India export mark, in one {@code update_billing_info} call. That call
   * clears any billing field it isn't sent, so the implementation reads the customer first and sends the rest back unchanged.
   */
  void updateBillingInfo(String customerId, BillingAddress address, String vatNumber, boolean exportZeroRated);

  Subscription retrieveSubscription(String subscriptionId);

  /** The customer's subscriptions, newest first. */
  List<Subscription> listSubscriptions(String customerId);

  /**
   * True when every unpaid invoice of the subscription already has a payment in progress. Indian card e-mandates debit about a day after the
   * invoice (the RBI pre-debit notice), and that wait is not a failed payment.
   */
  boolean unpaidInvoicesHavePaymentInProgress(String subscriptionId);

  /** Active item prices of one type ({@code plan} or {@code addon}) in a currency, optionally of one item only. */
  List<ItemPrice> listItemPrices(String itemType, String currency, String itemId);

  /** One item price, active or archived (existing subscriptions keep archived prices). */
  ItemPrice retrieveItemPrice(String itemPriceId);

  /** A hosted checkout for a new subscription: the plan, optional add-on quantity, and an optional trial end carried over from the app's trial. */
  HostedPage checkoutNew(String customerId, String planPriceId, String addonPriceId, int addonQuantity, Instant trialEnd, String redirectUrl);

  /** A hosted page that changes an existing subscription to exactly {@code items}, with Chargebee's proration shown to the customer. */
  HostedPage checkoutExisting(String subscriptionId, List<SubscriptionItem> items, String redirectUrl);

  HostedPage retrieveHostedPage(String hostedPageId);

  /** A hosted page for paying the customer's unpaid invoices. */
  HostedPage collectNow(String customerId, String redirectUrl);

  /** A self-serve portal session (invoices, payment methods, cancel); returns its URL. */
  String createPortalSession(String customerId, String redirectUrl);

  /**
   * Replaces the subscription's items (send every item to keep, the plan included) without proration and without invoicing now. With
   * {@code atEndOfTerm} the change is scheduled for the next renewal instead.
   */
  Subscription updateItems(String subscriptionId, List<SubscriptionItem> items, boolean atEndOfTerm);

  /** Invoices a one-off charge and collects it from the stored payment method. The idempotency key makes a retry charge only once. */
  Invoice chargeNow(String customerId, String subscriptionId, long amount, String description, String idempotencyKey);

  /** Adds promotional credit, applied automatically to the customer's next invoices. */
  void addPromotionalCredits(String customerId, long amount, String currency, String description, String idempotencyKey);

  record BillingAddress(String company, String line1, String city, String zip, String stateCode, String country) {
  }

  /**
   * @param billingCountry  ISO country code of the billing address, or null before the customer entered one
   * @param stateCode       the billing address's state code (ISO 3166-2 subdivision, e.g. {@code MH}), or null
   * @param customFields    customer custom fields ({@code cf_*}) as Chargebee returns them
   * @param exportZeroRated whether the customer is marked as located outside India
   */
  record Customer(String id, String email, boolean hasPaymentMethod, String billingCountry, String stateCode, Map<String, String> customFields,
        boolean exportZeroRated) {
  }

  /**
   * @param status         {@code future}, {@code in_trial}, {@code active}, {@code non_renewing}, {@code paused} or {@code cancelled}
   * @param itemsAtRenewal the items after a change scheduled for the end of the term, or null when none is scheduled
   */
  record Subscription(String id, String customerId, String status, Instant currentTermStart, Instant currentTermEnd, Instant trialEnd,
        int dueInvoicesCount, List<SubscriptionItem> items, List<SubscriptionItem> itemsAtRenewal) {

    public Optional<SubscriptionItem> plan() {
      return items.stream().filter(item -> "plan".equals(item.itemType())).findFirst();
    }
  }

  record SubscriptionItem(String itemPriceId, String itemType, int quantity) {
  }

  /** @param metadata the item price's metadata; see {@code BillingCatalog} for the keys the app reads */
  record ItemPrice(String id, String itemId, String itemType, String name, long price, String currency, int period, String periodUnit,
        Map<String, Object> metadata) {
  }

  /** @param state {@code created}, {@code requested}, {@code succeeded}, {@code cancelled} or {@code acknowledged} */
  record HostedPage(String id, String url, String state, String customerId, String subscriptionId) {
  }

  record Invoice(String id, String status, long total) {
  }
}
