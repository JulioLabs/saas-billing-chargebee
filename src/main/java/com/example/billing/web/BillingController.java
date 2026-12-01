package com.example.billing.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;
import com.example.billing.chargebee.ChargebeeClient.BillingAddress;
import com.example.billing.slots.SlotQuote;
import com.example.billing.slots.SlotService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The dashboard's billing API. Each "go pay" endpoint returns a Chargebee-hosted page URL for the frontend to redirect to. Protect these routes
 * with your authentication; {@link CurrentAccount} must come from it.
 */
@RestController
@RequestMapping("/api/billing")
public class BillingController {

  private final BillingService billingService;
  private final SlotService slotService;
  private final CurrentAccount currentAccount;
  private final BillingProperties properties;

  public BillingController(BillingService billingService, SlotService slotService, CurrentAccount currentAccount, BillingProperties properties) {
    this.billingService = billingService;
    this.slotService = slotService;
    this.currentAccount = currentAccount;
    this.properties = properties;
  }

  public record Summary(String status, String planName, int slots, Integer slotsAtRenewal, String renewsAt, String trialEndsAt) {

    static Summary of(AccountBilling b) {
      Integer atRenewal = b.getExtraSlotsAtRenewal() == null ? null : (b.getPlanSlots() == null ? 0 : b.getPlanSlots()) + b.getExtraSlotsAtRenewal();
      return new Summary(b.getStatus().name(), b.getPlanName(), b.paidSlots(), atRenewal,
            b.getCurrentTermEnd() == null ? null : b.getCurrentTermEnd().toString(), b.getTrialEndsAt() == null ? null : b.getTrialEndsAt().toString());
    }
  }

  public record Plan(String id, String name, long price, String currency, String periodUnit) {
  }

  public record Details(String company, String line1, String city, String zip, String stateCode, String country, String gstin) {
  }

  public record CheckoutRequest(String planPriceId, int slotsInUse) {
  }

  @GetMapping("/summary")
  public Summary summary() {
    requireBilled();
    return Summary.of(billingService.billingOf(currentAccount.accountId()));
  }

  @GetMapping("/plans")
  public List<Plan> plans() {
    requireBilled();
    return billingService.plans(currentAccount.accountId()).stream()
          .map(p -> new Plan(p.id(), p.name(), p.price(), p.currency(), p.periodUnit()))
          .toList();
  }

  @PutMapping("/details")
  public ResponseEntity<Void> saveDetails(@RequestBody Details details) {
    requireBilled();
    billingService.saveBillingDetails(currentAccount.accountId(), currentAccount.email(),
          new BillingAddress(details.company(), details.line1(), details.city(), details.zip(), details.stateCode(), details.country()), details.gstin());
    return ResponseEntity.noContent().build();
  }

  @PostMapping("/checkout")
  public Map<String, String> checkout(@RequestBody CheckoutRequest request) {
    requireBilled();
    return Map.of("url", billingService.checkout(currentAccount.accountId(), request.planPriceId(), request.slotsInUse()));
  }

  @PostMapping("/change-plan")
  public Map<String, String> changePlan(@RequestBody CheckoutRequest request) {
    requireBilled();
    return Map.of("url", billingService.changePlan(currentAccount.accountId(), request.planPriceId()));
  }

  @PostMapping("/return/{hostedPageId}")
  public Summary handleReturn(@PathVariable String hostedPageId) {
    requireBilled();
    return Summary.of(billingService.handleReturn(currentAccount.accountId(), hostedPageId));
  }

  @PostMapping("/portal-session")
  public Map<String, String> portal() {
    requireBilled();
    return Map.of("url", billingService.portalUrl(currentAccount.accountId()));
  }

  @PostMapping("/pay-now")
  public Map<String, String> payNow() {
    requireBilled();
    return Map.of("url", billingService.payNowUrl(currentAccount.accountId()));
  }

  @GetMapping("/slots/quote")
  public SlotQuote slotQuote() {
    requireBilled();
    return slotService.quote(billingService.billingOf(currentAccount.accountId()));
  }

  /** Adds a slot. Send a fresh {@code Idempotency-Key} per click; a retry with the same key charges once. */
  @PostMapping("/slots")
  public SlotQuote addSlot(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
    requireBilled();
    String requestId = idempotencyKey == null || idempotencyKey.isBlank() ? UUID.randomUUID().toString() : idempotencyKey;
    return slotService.addSlot(billingService.billingOf(currentAccount.accountId()), requestId);
  }

  @DeleteMapping("/slots")
  public ResponseEntity<Void> removeSlot() {
    requireBilled();
    slotService.removeSlotAtRenewal(billingService.billingOf(currentAccount.accountId()));
    return ResponseEntity.noContent().build();
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
    return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler(IllegalStateException.class)
  public ResponseEntity<Map<String, String>> conflict(IllegalStateException e) {
    return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
  }

  private void requireBilled() {
    if (!properties.billsAccount(currentAccount.accountId())) {
      throw new IllegalStateException("Billing is off for this account");
    }
  }
}
