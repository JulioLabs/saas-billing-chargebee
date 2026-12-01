package com.example.billing.india;

import java.util.Objects;

import com.example.billing.chargebee.ChargebeeClient;
import com.example.billing.chargebee.ChargebeeClient.Customer;
import com.example.billing.chargebee.ChargebeeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps two invoice-relevant customer fields in line with the billing address, for a seller registered for GST in India:
 *
 * <ul>
 *   <li>the place of supply ({@link PlaceOfSupply});</li>
 *   <li>the export mark: Chargebee applies its "Taxes for Exports" (zero-rated supply under a LUT) only to customers marked as located outside
 *   India, and refuses the mark on an Indian address.</li>
 * </ul>
 *
 * <p>Each write happens only when the value differs, and a failure is logged without failing the sync: a missing invoice field must never stop
 * the account's state from being updated, and the next sync tries again. Leave this bean out if you don't sell from India.
 */
@Component
public class IndiaTaxFields {

  private static final Logger log = LoggerFactory.getLogger(IndiaTaxFields.class);

  private final ChargebeeClient chargebee;

  public IndiaTaxFields(ChargebeeClient chargebee) {
    this.chargebee = chargebee;
  }

  public void apply(Customer customer) {
    if (customer.billingCountry() == null || customer.billingCountry().isBlank()) {
      return;
    }
    PlaceOfSupply.of(customer.billingCountry(), customer.stateCode())
          .filter(place -> !Objects.equals(place, customer.customFields().get(PlaceOfSupply.CUSTOM_FIELD)))
          .ifPresent(place -> {
            try {
              chargebee.updateCustomField(customer.id(), PlaceOfSupply.CUSTOM_FIELD, place);
            } catch (ChargebeeException e) {
              log.warn("Setting the place of supply of customer {} failed: {}", customer.id(), e.getApiErrorCode());
            }
          });

    boolean export = !"IN".equalsIgnoreCase(customer.billingCountry());
    if (export != customer.exportZeroRated()) {
      try {
        chargebee.updateBillingInfo(customer.id(), null, null, export);
      } catch (ChargebeeException e) {
        log.warn("Updating the export mark of customer {} failed: {}", customer.id(), e.getApiErrorCode());
      }
    }
  }
}
