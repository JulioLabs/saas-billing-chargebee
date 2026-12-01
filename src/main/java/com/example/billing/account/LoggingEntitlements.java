package com.example.billing.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** A stand-in {@link Entitlements} that only logs. Delete it and add a bean that updates your product's limits. */
@Component
public class LoggingEntitlements implements Entitlements {

  private static final Logger log = LoggerFactory.getLogger(LoggingEntitlements.class);

  @Override
  public void setSlotLimit(String accountId, int slots) {
    log.info("Account {} may now use {} slots", accountId, slots);
  }

  @Override
  public void setServing(String accountId, boolean serving) {
    log.info("Account {} is {}", accountId, serving ? "served" : "switched off");
  }
}
