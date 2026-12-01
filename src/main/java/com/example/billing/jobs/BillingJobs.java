package com.example.billing.jobs;

import java.time.Clock;
import java.util.Optional;

import com.example.billing.BillingProperties;
import com.example.billing.account.AccountBilling;
import com.example.billing.account.AccountBillingRepository;
import com.example.billing.account.BillingStatus;
import com.example.billing.account.Entitlements;
import com.example.billing.account.PlanKind;
import com.example.billing.sync.BillingSyncService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled work. With more than one app instance, put a lock around each job (ShedLock, for example) so they run once.
 */
@Component
public class BillingJobs {

  private static final Logger log = LoggerFactory.getLogger(BillingJobs.class);

  private final AccountBillingRepository repository;
  private final BillingSyncService syncService;
  private final Entitlements entitlements;
  private final BillingProperties properties;
  private final Clock clock;

  public BillingJobs(AccountBillingRepository repository, BillingSyncService syncService, Entitlements entitlements, BillingProperties properties,
        Optional<Clock> clock) {
    this.repository = repository;
    this.syncService = syncService;
    this.entitlements = entitlements;
    this.properties = properties;
    this.clock = clock.orElse(Clock.systemUTC());
  }

  /** Hourly: trials past their end without a plan expire. The trial lives in the app, so Chargebee sends nothing for it. */
  @Scheduled(cron = "0 7 * * * *", zone = "UTC")
  public void expireTrials() {
    if (properties.isOff()) {
      return;
    }
    for (AccountBilling billing : repository.findByStatusAndTrialEndsAtBefore(BillingStatus.TRIAL, clock.instant())) {
      billing.setStatus(BillingStatus.TRIAL_EXPIRED);
      repository.save(billing);
      entitlements.setSlotLimit(billing.getAccountId(), 0);
    }
  }

  /** Nightly: switch off accounts whose grace ran out, and back on any that should be served. */
  @Scheduled(cron = "0 0 1 * * *", zone = "UTC")
  public void updateServing() {
    if (properties.isOff()) {
      return;
    }
    for (AccountBilling billing : repository.findByPlanKind(PlanKind.STANDARD)) {
      entitlements.setServing(billing.getAccountId(), ServingPolicy.shouldServe(billing, clock.instant(), properties));
    }
  }

  /** Nightly: re-sync every subscribed account, in case a webhook was lost. Differences are logged by the sync. */
  @Scheduled(cron = "0 30 3 * * *", zone = "UTC")
  public void reconcile() {
    if (properties.isOff()) {
      return;
    }
    int changed = 0;
    int failed = 0;
    for (AccountBilling billing : repository.findByPlanKindAndChargebeeCustomerIdIsNotNull(PlanKind.STANDARD)) {
      try {
        changed += syncService.sync(billing).changed() ? 1 : 0;
      } catch (RuntimeException e) {
        failed++;
        log.warn("Reconcile of account {} failed: {}", billing.getAccountId(), e.getMessage());
      }
    }
    log.info("Billing reconcile: {} changed, {} failed", changed, failed);
  }
}
