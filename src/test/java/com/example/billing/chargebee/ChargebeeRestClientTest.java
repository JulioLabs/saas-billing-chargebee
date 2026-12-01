package com.example.billing.chargebee;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.util.MultiValueMap;

class ChargebeeRestClientTest {

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Test
  void billingInfoKeepingTheRest_KeepsAddressTaxNumberAndOtherTaxFields_DropsExportMark() throws Exception {
    String customer = """
          {"billing_address": {"object": "billing_address", "line1": "1 Main St", "city": "Pune", "state_code": "MH", "country": "IN"},
           "vat_number": "27AAAAA0000A1Z2",
           "tax_providers_fields": [
             {"provider_name": "cbtaxes", "field_id": "indiaExport", "field_value": "EXPORT_ZERO_RATED_TAX"},
             {"provider_name": "other", "field_id": "x", "field_value": "y"}]}
          """;

    MultiValueMap<String, String> form = ChargebeeRestClient.billingInfoKeepingTheRest(objectMapper.readTree(customer));

    assertThat(form.getFirst("billing_address[city]")).isEqualTo("Pune");
    assertThat(form.containsKey("billing_address[object]")).isFalse();
    assertThat(form.getFirst("vat_number")).isEqualTo("27AAAAA0000A1Z2");
    assertThat(form.getFirst("tax_providers_fields[provider_name][0]")).isEqualTo("other");
    assertThat(form.containsKey("tax_providers_fields[provider_name][1]")).isFalse();
  }

  @Test
  void toCustomer_ReadsCustomFieldsAndExportMark() throws Exception {
    String customer = """
          {"id": "acct-42", "primary_payment_source_id": "pm_1", "cf_place_of_supply": "Outside India (Germany)",
           "billing_address": {"country": "DE"},
           "tax_providers_fields": [{"provider_name": "cbtaxes", "field_id": "indiaExport", "field_value": "EXPORT_ZERO_RATED_TAX"}]}
          """;

    ChargebeeClient.Customer parsed = ChargebeeRestClient.toCustomer(objectMapper.readTree(customer));

    assertThat(parsed.hasPaymentMethod()).isTrue();
    assertThat(parsed.billingCountry()).isEqualTo("DE");
    assertThat(parsed.customFields()).containsEntry("cf_place_of_supply", "Outside India (Germany)");
    assertThat(parsed.exportZeroRated()).isTrue();
  }
}
