package com.example.billing.account;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountBillingRepository extends JpaRepository<AccountBilling, String> {

  Optional<AccountBilling> findByChargebeeCustomerId(String chargebeeCustomerId);

  List<AccountBilling> findByStatusAndTrialEndsAtBefore(BillingStatus status, Instant before);

  List<AccountBilling> findByPlanKindAndChargebeeCustomerIdIsNotNull(PlanKind planKind);

  List<AccountBilling> findByPlanKind(PlanKind planKind);
}
