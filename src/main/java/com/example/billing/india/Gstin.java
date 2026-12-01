package com.example.billing.india;

import java.util.regex.Pattern;

/**
 * An Indian GST registration number (GSTIN): a 2-digit state code, the holder's 10-character PAN, an entity number, "Z" and a check character.
 * Only the regular format businesses get is accepted.
 */
public final class Gstin {

  private static final Pattern FORMAT = Pattern.compile("[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]");
  private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";

  private Gstin() {
  }

  /** Upper case without spaces, as it's printed on invoices. */
  public static String normalize(String gstin) {
    return gstin == null ? null : gstin.replaceAll("\\s", "").toUpperCase();
  }

  /** True when the (normalized) GSTIN has the regular format and the right check character. */
  public static boolean isValid(String gstin) {
    return gstin != null && FORMAT.matcher(gstin).matches() && gstin.charAt(14) == checkCharacter(gstin);
  }

  /** The GST state code, the first two digits: it must match the state of the billing address. */
  public static String stateCode(String gstin) {
    return gstin.substring(0, 2);
  }

  /** The base-36 checksum over the first 14 characters: weights alternate 1 and 2, and each product's base-36 digits are summed. */
  static char checkCharacter(String gstin) {
    int sum = 0;
    for (int i = 0; i < 14; i++) {
      int product = ALPHABET.indexOf(gstin.charAt(i)) * (i % 2 == 0 ? 1 : 2);
      sum += product / 36 + product % 36;
    }
    return ALPHABET.charAt((36 - sum % 36) % 36);
  }
}
