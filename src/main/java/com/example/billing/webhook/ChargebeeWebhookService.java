package com.example.billing.webhook;

import java.io.IOException;
import java.time.Clock;
import java.util.Optional;

import com.example.billing.account.BillingEvent;
import com.example.billing.account.BillingEventRepository;
import com.example.billing.sync.BillingSyncService;
import com.example.billing.sync.BillingSyncService.SyncResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Handles one Chargebee event: records it (the event id makes redeliveries no-ops once processed), finds the customer it's about and re-syncs that
 * customer. The payload is only used to find the customer.
 *
 * <p>Deliberately not transactional: the event row is saved on its own, so a failed sync still leaves the event and its error recorded, and
 * Chargebee's retry of the same event tries again.
 */
@Service
public class ChargebeeWebhookService {

  private static final Logger log = LoggerFactory.getLogger(ChargebeeWebhookService.class);
  private static final String[] RESOURCES_WITH_CUSTOMER = {"subscription", "invoice", "credit_note", "transaction", "payment_source",
        "promotional_credit"};

  private final BillingEventRepository events;
  private final BillingSyncService syncService;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public ChargebeeWebhookService(BillingEventRepository events, BillingSyncService syncService, ObjectMapper objectMapper, Optional<Clock> clock) {
    this.events = events;
    this.syncService = syncService;
    this.objectMapper = objectMapper;
    this.clock = clock.orElse(Clock.systemUTC());
  }

  /**
   * @return the sync result when the event was new and about one of our accounts; empty for duplicates and foreign customers
   * @throws IllegalArgumentException when the body isn't a Chargebee event
   */
  public Optional<SyncResult> process(String body) {
    JsonNode event;
    try {
      event = objectMapper.readTree(body);
    } catch (IOException e) {
      throw new IllegalArgumentException("Not JSON");
    }
    String eventId = event.path("id").asText(null);
    String eventType = event.path("event_type").asText(null);
    if (eventId == null || eventType == null) {
      throw new IllegalArgumentException("Not a Chargebee event");
    }

    BillingEvent record = events.findById(eventId).orElseGet(() -> new BillingEvent(eventId, eventType, clock.instant()));
    if (record.getProcessedAt() != null) {
      return Optional.empty();
    }
    String customerId = customerIdOf(event.path("content"));
    try {
      Optional<SyncResult> result = customerId == null ? Optional.empty() : syncService.syncCustomer(customerId);
      result.ifPresent(r -> record.setAccountId(r.billing().getAccountId()));
      record.setError(null);
      record.setProcessedAt(clock.instant());
      events.save(record);
      return result;
    } catch (RuntimeException e) {
      record.setError(e.getClass().getSimpleName() + ": " + e.getMessage());
      events.save(record);
      log.error("Chargebee event {} ({}) failed", eventId, eventType, e);
      throw e;
    }
  }

  /** The customer an event is about: its customer, or the customer of its subscription, invoice, credit note, transaction... */
  static String customerIdOf(JsonNode content) {
    if (content.path("customer").hasNonNull("id")) {
      return content.path("customer").path("id").asText();
    }
    for (String resource : RESOURCES_WITH_CUSTOMER) {
      if (content.path(resource).hasNonNull("customer_id")) {
        return content.path(resource).path("customer_id").asText();
      }
    }
    return null;
  }
}
