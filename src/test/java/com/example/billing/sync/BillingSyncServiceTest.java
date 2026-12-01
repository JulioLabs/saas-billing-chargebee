package com.example.billing.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.example.billing.TestData;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.AccountBillingRepository;
import com.example.billing.account.BillingStatus;
import com.example.billing.account.Entitlements;
import com.example.billing.account.PlanKind;
import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.ItemPrice;
import com.example.billing.chargebee.ChargebeeClient.Subscription;
import com.example.billing.chargebee.ChargebeeClient.SubscriptionItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class BillingSyncServiceTest {

  private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");

  @Mock
  private ChargebeeClient chargebee;
  @Mock
  private AccountBillingRepository repository;
  @Mock
  private Entitlements entitlements;

  private BillingSyncService service;

  @BeforeEach
  void setUp() {
    service = new BillingSyncService(chargebee, repository, entitlements, Optional.empty(), TestData.properties(),
          Optional.of(Clock.fixed(NOW, ZoneOffset.UTC)));
  }

  private static AccountBilling subscribed() {
    AccountBilling billing = new AccountBilling("42", PlanKind.STANDARD);
    billing.setChargebeeCustomerId("acct-42");
    billing.setChargebeeSubscriptionId("sub-1");
    return billing;
  }

  private static Subscription subscription(String status, int dueInvoices, List<SubscriptionItem> items) {
    return new Subscription("sub-1", "acct-42", status, NOW, NOW.plusSeconds(86_400 * 30), null, dueInvoices, items, null);
  }

  private void catalog() {
    when(chargebee.retrieveItemPrice("starter-usd-monthly"))
          .thenReturn(new ItemPrice("starter-usd-monthly", "starter", "plan", "Starter", 2_900, "USD", 1, "month", Map.of("slots", 1)));
    org.mockito.Mockito.lenient().when(chargebee.retrieveItemPrice("extra-slot-usd-monthly"))
          .thenReturn(new ItemPrice("extra-slot-usd-monthly", "extra-slot", "addon", "Extra slot", 2_900, "USD", 1, "month", Map.of("slots", 1)));
  }

  @Test
  void sync_ActiveWithTwoExtraSlots_StoresThreeSlotsAndSetsLimit() {
    catalog();
    when(chargebee.retrieveCustomer("acct-42")).thenReturn(Optional.empty());
    when(chargebee.retrieveSubscription("sub-1")).thenReturn(subscription("active", 0, List.of(
          new SubscriptionItem("starter-usd-monthly", "plan", 1), new SubscriptionItem("extra-slot-usd-monthly", "addon", 2))));
    when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    BillingSyncService.SyncResult result = service.sync(subscribed());

    assertThat(result.billing().getStatus()).isEqualTo(BillingStatus.ACTIVE);
    assertThat(result.billing().paidSlots()).isEqualTo(3);
    assertThat(result.changed()).isTrue();
    verify(entitlements).setSlotLimit("42", 3);
    verify(entitlements).setServing("42", true);
  }

  @Test
  void sync_Cancelled_SetsNoSlotsAndRecordsEnd() {
    catalog();
    when(chargebee.retrieveCustomer("acct-42")).thenReturn(Optional.empty());
    when(chargebee.retrieveSubscription("sub-1")).thenReturn(subscription("cancelled", 0, List.of(new SubscriptionItem("starter-usd-monthly", "plan", 1))));
    when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    AccountBilling billing = service.sync(subscribed()).billing();

    assertThat(billing.getStatus()).isEqualTo(BillingStatus.CANCELLED);
    assertThat(billing.getEndedAt()).isEqualTo(NOW);
    verify(entitlements).setSlotLimit("42", 0);
    verify(entitlements, never()).setServing(any(), org.mockito.ArgumentMatchers.anyBoolean());
  }

  @Test
  void sync_ManagedAccount_IsNeverTouched() {
    AccountBilling managed = new AccountBilling("7", PlanKind.MANAGED);
    managed.setChargebeeCustomerId("acct-7");

    assertThat(service.sync(managed).changed()).isFalse();
    verifyNoInteractions(chargebee, entitlements);
  }

  @Test
  void mapStatus_UnpaidInvoiceWithPaymentInProgress_StaysActive() {
    assertThat(BillingSyncService.mapStatus(subscription("active", 1, List.of()), true)).isEqualTo(BillingStatus.ACTIVE);
    assertThat(BillingSyncService.mapStatus(subscription("active", 1, List.of()), false)).isEqualTo(BillingStatus.PAST_DUE);
  }

  @Test
  void mapStatus_TrialCarriedOver_IsActive() {
    assertThat(BillingSyncService.mapStatus(subscription("in_trial", 0, List.of()), false)).isEqualTo(BillingStatus.ACTIVE);
    assertThat(BillingSyncService.mapStatus(subscription("non_renewing", 0, List.of()), false)).isEqualTo(BillingStatus.NON_RENEWING);
  }

  @Test
  void syncCustomer_ForeignCustomer_ReturnsEmpty() {
    when(repository.findByChargebeeCustomerId("someone-else")).thenReturn(Optional.empty());
    assertThat(service.syncCustomer("someone-else")).isEmpty();
  }
}
