package com.example.billing.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import com.example.billing.account.BillingEvent;
import com.example.billing.account.BillingEventRepository;
import com.example.billing.sync.BillingSyncService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ChargebeeWebhookServiceTest {

  private static final String EVENT = """
        {"id": "ev_1", "event_type": "subscription_renewed", "content": {"subscription": {"id": "sub-1", "customer_id": "acct-42"}}}
        """;

  @Mock
  private BillingEventRepository events;
  @Mock
  private BillingSyncService syncService;

  private ChargebeeWebhookService service;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @BeforeEach
  void setUp() {
    service = new ChargebeeWebhookService(events, syncService, objectMapper, Optional.empty());
  }

  @Test
  void process_NewEvent_SyncsItsCustomerAndMarksProcessed() {
    when(events.findById("ev_1")).thenReturn(Optional.empty());
    when(syncService.syncCustomer("acct-42")).thenReturn(Optional.empty());

    service.process(EVENT);

    verify(syncService).syncCustomer("acct-42");
    ArgumentCaptor<BillingEvent> saved = ArgumentCaptor.forClass(BillingEvent.class);
    verify(events).save(saved.capture());
    assertThat(saved.getValue().getProcessedAt()).isNotNull();
  }

  @Test
  void process_AlreadyProcessedEvent_DoesNothing() {
    BillingEvent processed = new BillingEvent("ev_1", "subscription_renewed", Instant.now());
    processed.setProcessedAt(Instant.now());
    when(events.findById("ev_1")).thenReturn(Optional.of(processed));

    assertThat(service.process(EVENT)).isEmpty();
    verifyNoInteractions(syncService);
  }

  @Test
  void process_SyncFails_RecordsErrorAndRethrows() {
    when(events.findById("ev_1")).thenReturn(Optional.empty());
    when(syncService.syncCustomer(any())).thenThrow(new IllegalStateException("boom"));

    assertThatThrownBy(() -> service.process(EVENT)).isInstanceOf(IllegalStateException.class);
    ArgumentCaptor<BillingEvent> saved = ArgumentCaptor.forClass(BillingEvent.class);
    verify(events).save(saved.capture());
    assertThat(saved.getValue().getError()).contains("boom");
    assertThat(saved.getValue().getProcessedAt()).isNull();
  }

  @Test
  void process_NotAnEvent_IsRejected() {
    assertThatThrownBy(() -> service.process("{\"hello\": 1}")).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void customerIdOf_FindsCustomerOnAnyResource() throws Exception {
    assertThat(ChargebeeWebhookService.customerIdOf(objectMapper.readTree("{\"customer\": {\"id\": \"acct-1\"}}"))).isEqualTo("acct-1");
    assertThat(ChargebeeWebhookService.customerIdOf(objectMapper.readTree("{\"invoice\": {\"customer_id\": \"acct-2\"}}"))).isEqualTo("acct-2");
    assertThat(ChargebeeWebhookService.customerIdOf(objectMapper.readTree("{\"plan\": {}}"))).isNull();
  }
}
