package com.example.billing.chargebee;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import com.example.billing.BillingProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriBuilder;

/**
 * {@link ChargebeeClient} over Chargebee's REST API v2: form-encoded requests, JSON responses, the API key as the basic-auth user name.
 *
 * <p>Never log request or response bodies here: they carry names, emails and addresses.
 */
@Component
public class ChargebeeRestClient implements ChargebeeClient {

  private static final Logger log = LoggerFactory.getLogger(ChargebeeRestClient.class);

  /** Chargebee's India GST engine and its customer field for exports ("This customer is located outside India" in the dashboard). */
  static final String INDIA_TAX_PROVIDER = "cbtaxes";
  static final String INDIA_EXPORT_FIELD = "indiaExport";
  static final String EXPORT_ZERO_RATED_TAX = "EXPORT_ZERO_RATED_TAX";

  /** Billing information that {@code update_billing_info} clears unless it is sent again. */
  private static final List<String> BILLING_INFO_FIELDS = List.of("vat_number", "vat_number_prefix", "registered_for_gst",
        "business_customer_without_vat_number", "entity_code", "exempt_number");

  private final ObjectMapper objectMapper;
  private final RestClient http;

  public ChargebeeRestClient(BillingProperties properties, ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    BillingProperties.Chargebee settings = properties.chargebee();
    String site = settings == null || settings.site() == null || settings.site().isBlank() ? "not-configured" : settings.site();
    String apiKey = settings == null || settings.apiKey() == null ? "" : settings.apiKey();
    this.http = RestClient.builder()
          .baseUrl("https://" + site + ".chargebee.com/api/v2")
          .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString((apiKey + ":").getBytes(StandardCharsets.UTF_8)))
          .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
          .build();
  }

  @Override
  public Optional<Customer> retrieveCustomer(String customerId) {
    try {
      return Optional.of(toCustomer(get("/customers/" + customerId, null).path("customer")));
    } catch (ChargebeeException e) {
      if (e.isNotFound()) {
        return Optional.empty();
      }
      throw e;
    }
  }

  @Override
  public Customer createCustomer(String customerId, String email, String company) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("id", customerId);
    form.add("email", email);
    putIfPresent(form, "company", company);
    form.add("auto_collection", "on");
    return toCustomer(post("/customers", form, null).path("customer"));
  }

  @Override
  public void updateCustomField(String customerId, String field, String value) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add(field, value);
    post("/customers/" + customerId, form, null);
  }

  @Override
  public void updateBillingInfo(String customerId, BillingAddress address, String vatNumber, boolean exportZeroRated) {
    JsonNode customer = get("/customers/" + customerId, null).path("customer");
    MultiValueMap<String, String> form = billingInfoKeepingTheRest(customer);
    if (address != null) {
      form.keySet().removeIf(key -> key.startsWith("billing_address["));
      putIfPresent(form, "billing_address[company]", address.company());
      putIfPresent(form, "billing_address[line1]", address.line1());
      putIfPresent(form, "billing_address[city]", address.city());
      putIfPresent(form, "billing_address[zip]", address.zip());
      putIfPresent(form, "billing_address[state_code]", address.stateCode());
      putIfPresent(form, "billing_address[country]", address.country());
      form.remove("vat_number");
      putIfPresent(form, "vat_number", vatNumber);
    }
    int index = (int) form.keySet().stream().filter(key -> key.startsWith("tax_providers_fields[provider_name]")).count();
    form.add("tax_providers_fields[provider_name][" + index + "]", INDIA_TAX_PROVIDER);
    form.add("tax_providers_fields[field_id][" + index + "]", INDIA_EXPORT_FIELD);
    form.add("tax_providers_fields[field_value][" + index + "]", exportZeroRated ? EXPORT_ZERO_RATED_TAX : "");
    post("/customers/" + customerId + "/update_billing_info", form, null);
  }

  /**
   * Everything {@code update_billing_info} would otherwise clear, read back from the customer: the address, the tax number and the tax provider
   * fields other than the export mark (which the caller adds).
   */
  static MultiValueMap<String, String> billingInfoKeepingTheRest(JsonNode customer) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    customer.path("billing_address").fields().forEachRemaining(field -> {
      if (field.getValue().isValueNode() && !"object".equals(field.getKey())) {
        form.add("billing_address[" + field.getKey() + "]", field.getValue().asText());
      }
    });
    for (String key : BILLING_INFO_FIELDS) {
      JsonNode value = customer.path(key);
      if (value.isValueNode() && !value.isNull() && !value.isMissingNode()) {
        form.add(key, value.asText());
      }
    }
    int index = 0;
    for (JsonNode field : customer.path("tax_providers_fields")) {
      if (isExportField(field)) {
        continue;
      }
      form.add("tax_providers_fields[provider_name][" + index + "]", field.path("provider_name").asText());
      form.add("tax_providers_fields[field_id][" + index + "]", field.path("field_id").asText());
      form.add("tax_providers_fields[field_value][" + index + "]", field.path("field_value").asText());
      index++;
    }
    return form;
  }

  @Override
  public Subscription retrieveSubscription(String subscriptionId) {
    JsonNode subscription = get("/subscriptions/" + subscriptionId, null).path("subscription");
    List<SubscriptionItem> atRenewal = null;
    if (subscription.path("has_scheduled_changes").asBoolean(false)) {
      atRenewal = toItems(get("/subscriptions/" + subscriptionId + "/retrieve_with_scheduled_changes", null)
            .path("subscription").path("subscription_items"));
    }
    return toSubscription(subscription, atRenewal);
  }

  @Override
  public List<Subscription> listSubscriptions(String customerId) {
    JsonNode list = get("/subscriptions", uri -> uri
          .queryParam("customer_id[is]", customerId)
          .queryParam("sort_by[desc]", "created_at")
          .queryParam("limit", 20)).path("list");
    List<Subscription> result = new ArrayList<>();
    list.forEach(entry -> result.add(toSubscription(entry.path("subscription"), null)));
    return result;
  }

  @Override
  public boolean unpaidInvoicesHavePaymentInProgress(String subscriptionId) {
    JsonNode list = get("/invoices", uri -> uri
          .queryParam("subscription_id[is]", subscriptionId)
          .queryParam("status[in]", "[\"payment_due\",\"not_paid\"]")
          .queryParam("limit", 100)).path("list");
    if (list.isEmpty()) {
      return false;
    }
    for (JsonNode entry : list) {
      boolean inProgress = false;
      for (JsonNode payment : entry.path("invoice").path("linked_payments")) {
        inProgress |= "in_progress".equals(payment.path("txn_status").asText());
      }
      if (!inProgress) {
        return false;
      }
    }
    return true;
  }

  @Override
  public List<ItemPrice> listItemPrices(String itemType, String currency, String itemId) {
    JsonNode list = get("/item_prices", uri -> {
      uri.queryParam("item_type[is]", itemType)
            .queryParam("status[is]", "active")
            .queryParam("currency_code[is]", currency)
            .queryParam("limit", 100);
      return itemId == null ? uri : uri.queryParam("item_id[is]", itemId);
    }).path("list");
    List<ItemPrice> result = new ArrayList<>();
    list.forEach(entry -> result.add(toItemPrice(entry.path("item_price"))));
    return result;
  }

  @Override
  public ItemPrice retrieveItemPrice(String itemPriceId) {
    return toItemPrice(get("/item_prices/" + itemPriceId, null).path("item_price"));
  }

  @Override
  public HostedPage checkoutNew(String customerId, String planPriceId, String addonPriceId, int addonQuantity, Instant trialEnd, String redirectUrl) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("customer[id]", customerId);
    addItems(form, addonPriceId == null || addonQuantity <= 0
          ? List.of(new SubscriptionItem(planPriceId, "plan", 1))
          : List.of(new SubscriptionItem(planPriceId, "plan", 1), new SubscriptionItem(addonPriceId, "addon", addonQuantity)));
    if (trialEnd != null) {
      form.add("subscription[trial_end]", String.valueOf(trialEnd.getEpochSecond()));
    }
    form.add("redirect_url", redirectUrl);
    form.add("cancel_url", redirectUrl);
    return toHostedPage(post("/hosted_pages/checkout_new_for_items", form, null).path("hosted_page"));
  }

  @Override
  public HostedPage checkoutExisting(String subscriptionId, List<SubscriptionItem> items, String redirectUrl) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("subscription[id]", subscriptionId);
    addItems(form, items);
    form.add("replace_items_list", "true");
    form.add("redirect_url", redirectUrl);
    form.add("cancel_url", redirectUrl);
    return toHostedPage(post("/hosted_pages/checkout_existing_for_items", form, null).path("hosted_page"));
  }

  @Override
  public HostedPage retrieveHostedPage(String hostedPageId) {
    return toHostedPage(get("/hosted_pages/" + hostedPageId, null).path("hosted_page"));
  }

  @Override
  public HostedPage collectNow(String customerId, String redirectUrl) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("customer[id]", customerId);
    form.add("redirect_url", redirectUrl);
    return toHostedPage(post("/hosted_pages/collect_now", form, null).path("hosted_page"));
  }

  @Override
  public String createPortalSession(String customerId, String redirectUrl) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("customer[id]", customerId);
    form.add("redirect_url", redirectUrl);
    return post("/portal_sessions", form, null).path("portal_session").path("access_url").asText();
  }

  @Override
  public Subscription updateItems(String subscriptionId, List<SubscriptionItem> items, boolean atEndOfTerm) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    addItems(form, items);
    form.add("replace_items_list", "true");
    form.add("prorate", "false");
    form.add("invoice_immediately", "false");
    if (atEndOfTerm) {
      form.add("change_option", "end_of_term");
    }
    post("/subscriptions/" + subscriptionId + "/update_for_items", form, null);
    return retrieveSubscription(subscriptionId);
  }

  @Override
  public Invoice chargeNow(String customerId, String subscriptionId, long amount, String description, String idempotencyKey) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    if (subscriptionId != null) {
      form.add("subscription_id", subscriptionId);
    } else {
      form.add("customer_id", customerId);
    }
    form.add("charges[amount][0]", String.valueOf(amount));
    form.add("charges[description][0]", description);
    JsonNode invoice = post("/invoices/create_for_charge_items_and_charges", form, idempotencyKey).path("invoice");
    return new Invoice(invoice.path("id").asText(), invoice.path("status").asText(), invoice.path("total").asLong());
  }

  @Override
  public void addPromotionalCredits(String customerId, long amount, String currency, String description, String idempotencyKey) {
    MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("customer_id", customerId);
    form.add("amount", String.valueOf(amount));
    form.add("currency_code", currency);
    form.add("description", description);
    post("/promotional_credits/add", form, idempotencyKey);
  }

  // ---- HTTP

  private JsonNode get(String path, Function<UriBuilder, UriBuilder> query) {
    return execute("GET " + path, () -> http.get()
          .uri(uri -> (query == null ? uri.path(path) : query.apply(uri.path(path))).build())
          .retrieve()
          .body(String.class));
  }

  private JsonNode post(String path, MultiValueMap<String, String> form, String idempotencyKey) {
    return execute("POST " + path, () -> http.post()
          .uri(uri -> uri.path(path).build())
          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
          .headers(headers -> {
            if (idempotencyKey != null) {
              headers.set("chargebee-idempotency-key", idempotencyKey);
            }
          })
          .body(form)
          .retrieve()
          .body(String.class));
  }

  private JsonNode execute(String call, Supplier<String> request) {
    try {
      String body = request.get();
      return objectMapper.readTree(body == null ? "{}" : body);
    } catch (RestClientResponseException e) {
      String code = null;
      String message = e.getStatusText();
      try {
        JsonNode error = objectMapper.readTree(e.getResponseBodyAsString());
        code = error.path("api_error_code").asText(null);
        message = error.path("message").asText(message);
      } catch (Exception ignored) {
        // not a Chargebee error body
      }
      log.warn("Chargebee {} failed: {} {}", call, e.getStatusCode().value(), code);
      throw new ChargebeeException(e.getStatusCode().value(), code, message);
    } catch (Exception e) {
      throw new ChargebeeException(0, null, "Chargebee " + call + " failed: " + e.getClass().getSimpleName());
    }
  }

  // ---- Mapping

  private static void addItems(MultiValueMap<String, String> form, List<SubscriptionItem> items) {
    for (int i = 0; i < items.size(); i++) {
      form.add("subscription_items[item_price_id][" + i + "]", items.get(i).itemPriceId());
      form.add("subscription_items[quantity][" + i + "]", String.valueOf(items.get(i).quantity()));
    }
  }

  private static void putIfPresent(MultiValueMap<String, String> form, String key, String value) {
    if (value != null && !value.isBlank()) {
      form.add(key, value);
    }
  }

  private static boolean isExportField(JsonNode field) {
    return INDIA_TAX_PROVIDER.equals(field.path("provider_name").asText()) && INDIA_EXPORT_FIELD.equals(field.path("field_id").asText());
  }

  static Customer toCustomer(JsonNode customer) {
    Map<String, String> customFields = new HashMap<>();
    customer.fields().forEachRemaining(field -> {
      if (field.getKey().startsWith("cf_") && field.getValue().isValueNode()) {
        customFields.put(field.getKey(), field.getValue().asText());
      }
    });
    boolean exportZeroRated = false;
    for (JsonNode field : customer.path("tax_providers_fields")) {
      exportZeroRated |= isExportField(field) && EXPORT_ZERO_RATED_TAX.equals(field.path("field_value").asText());
    }
    String paymentSource = customer.path("primary_payment_source_id").asText(null);
    JsonNode address = customer.path("billing_address");
    return new Customer(customer.path("id").asText(), customer.path("email").asText(null), paymentSource != null && !paymentSource.isBlank(),
          address.path("country").asText(null), address.path("state_code").asText(null), customFields, exportZeroRated);
  }

  private static Subscription toSubscription(JsonNode s, List<SubscriptionItem> atRenewal) {
    return new Subscription(s.path("id").asText(), s.path("customer_id").asText(), s.path("status").asText(), toInstant(s.path("current_term_start")),
          toInstant(s.path("current_term_end")), toInstant(s.path("trial_end")), s.path("due_invoices_count").asInt(0),
          toItems(s.path("subscription_items")), atRenewal);
  }

  private static List<SubscriptionItem> toItems(JsonNode items) {
    List<SubscriptionItem> result = new ArrayList<>();
    items.forEach(item -> result.add(new SubscriptionItem(item.path("item_price_id").asText(), item.path("item_type").asText(),
          item.path("quantity").asInt(1))));
    return result;
  }

  @SuppressWarnings("unchecked")
  private ItemPrice toItemPrice(JsonNode price) {
    Map<String, Object> metadata = price.hasNonNull("metadata") ? objectMapper.convertValue(price.path("metadata"), Map.class) : Map.of();
    return new ItemPrice(price.path("id").asText(), price.path("item_id").asText(), price.path("item_type").asText(),
          price.path("external_name").asText(price.path("name").asText()), price.path("price").asLong(0), price.path("currency_code").asText(),
          price.path("period").asInt(1), price.path("period_unit").asText(null), metadata);
  }

  private static HostedPage toHostedPage(JsonNode page) {
    JsonNode content = page.path("content");
    return new HostedPage(page.path("id").asText(), page.path("url").asText(null), page.path("state").asText(),
          content.path("customer").path("id").asText(null), content.path("subscription").path("id").asText(null));
  }

  private static Instant toInstant(JsonNode epochSeconds) {
    return epochSeconds.isNumber() ? Instant.ofEpochSecond(epochSeconds.asLong()) : null;
  }
}
