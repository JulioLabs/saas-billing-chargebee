package com.example.billing.india;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PlaceOfSupplyTest {

  @Test
  void of_WithIndianState_ReturnsStateAndGstCode() {
    assertThat(PlaceOfSupply.of("IN", "MH")).contains("Maharashtra (27)");
  }

  @Test
  void of_WithOlderStateCode_ReturnsSameState() {
    assertThat(PlaceOfSupply.of("IN", "TS")).contains("Telangana (36)");
  }

  @Test
  void of_WithForeignCountry_ReturnsOutsideIndiaWithCountry() {
    assertThat(PlaceOfSupply.of("us", null)).contains("Outside India (United States)");
  }

  @Test
  void of_WithoutCountry_ReturnsEmpty() {
    assertThat(PlaceOfSupply.of(null, "MH")).isEmpty();
  }

  @Test
  void gstCode_ReturnsTwoDigitCode() {
    assertThat(PlaceOfSupply.gstCode("KA")).contains("29");
  }
}
