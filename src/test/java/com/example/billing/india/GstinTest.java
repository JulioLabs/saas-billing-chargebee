package com.example.billing.india;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GstinTest {

  /** Built on the well-known dummy PAN AAAAA0000A, with a correct check character. */
  private static final String DUMMY = "27AAAAA0000A1Z2";

  @Test
  void isValid_WithCorrectCheckCharacter_ReturnsTrue() {
    assertThat(Gstin.isValid(DUMMY)).isTrue();
  }

  @Test
  void isValid_WithWrongCheckCharacter_ReturnsFalse() {
    assertThat(Gstin.isValid("27AAAAA0000A1Z3")).isFalse();
  }

  @Test
  void isValid_WithWrongFormat_ReturnsFalse() {
    assertThat(Gstin.isValid("27AAAAA0000A1X2")).isFalse();
    assertThat(Gstin.isValid("27AAAA0000A1Z2")).isFalse();
  }

  @Test
  void normalize_WithSpacesAndLowerCase_ReturnsPrintedForm() {
    assertThat(Gstin.normalize(" 27aaaaa0000a1z2 ")).isEqualTo(DUMMY);
  }

  @Test
  void stateCode_ReturnsFirstTwoDigits() {
    assertThat(Gstin.stateCode(DUMMY)).isEqualTo("27");
  }
}
