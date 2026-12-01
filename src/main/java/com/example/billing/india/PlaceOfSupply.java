package com.example.billing.india;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The place of supply an Indian GST invoice must show (CGST Rules, rule 46). Chargebee doesn't derive it from the billing address, so the sync
 * keeps a customer custom field filled: the state with its GST code, e.g. "Maharashtra (27)", or "Outside India (United States)" for an export.
 * Create the custom field on the customer in Chargebee and show it on invoices; put its API name in {@link #CUSTOM_FIELD}.
 */
public final class PlaceOfSupply {

  /** The customer custom field's API name in Chargebee. */
  public static final String CUSTOM_FIELD = "cf_place_of_supply";

  /** ISO 3166-2:IN subdivision codes (with older codes some addresses still carry) to the GST state name and code. */
  private static final Map<String, String> STATES = Map.ofEntries(
        Map.entry("JK", "Jammu and Kashmir (01)"), Map.entry("HP", "Himachal Pradesh (02)"), Map.entry("PB", "Punjab (03)"),
        Map.entry("CH", "Chandigarh (04)"), Map.entry("UK", "Uttarakhand (05)"), Map.entry("UT", "Uttarakhand (05)"),
        Map.entry("HR", "Haryana (06)"), Map.entry("DL", "Delhi (07)"), Map.entry("RJ", "Rajasthan (08)"), Map.entry("UP", "Uttar Pradesh (09)"),
        Map.entry("BR", "Bihar (10)"), Map.entry("SK", "Sikkim (11)"), Map.entry("AR", "Arunachal Pradesh (12)"), Map.entry("NL", "Nagaland (13)"),
        Map.entry("MN", "Manipur (14)"), Map.entry("MZ", "Mizoram (15)"), Map.entry("TR", "Tripura (16)"), Map.entry("ML", "Meghalaya (17)"),
        Map.entry("AS", "Assam (18)"), Map.entry("WB", "West Bengal (19)"), Map.entry("JH", "Jharkhand (20)"), Map.entry("OD", "Odisha (21)"),
        Map.entry("OR", "Odisha (21)"), Map.entry("CG", "Chhattisgarh (22)"), Map.entry("CT", "Chhattisgarh (22)"),
        Map.entry("MP", "Madhya Pradesh (23)"), Map.entry("GJ", "Gujarat (24)"),
        Map.entry("DH", "Dadra and Nagar Haveli and Daman and Diu (26)"), Map.entry("DN", "Dadra and Nagar Haveli and Daman and Diu (26)"),
        Map.entry("DD", "Dadra and Nagar Haveli and Daman and Diu (26)"), Map.entry("MH", "Maharashtra (27)"), Map.entry("KA", "Karnataka (29)"),
        Map.entry("GA", "Goa (30)"), Map.entry("LD", "Lakshadweep (31)"), Map.entry("KL", "Kerala (32)"), Map.entry("TN", "Tamil Nadu (33)"),
        Map.entry("PY", "Puducherry (34)"), Map.entry("AN", "Andaman and Nicobar Islands (35)"), Map.entry("TG", "Telangana (36)"),
        Map.entry("TS", "Telangana (36)"), Map.entry("AP", "Andhra Pradesh (37)"), Map.entry("LA", "Ladakh (38)"));

  private static final Set<String> COUNTRIES = Set.of(Locale.getISOCountries());

  private PlaceOfSupply() {
  }

  /** The place of supply for a billing address, or empty before there is one (or for an Indian state code we don't know). */
  public static Optional<String> of(String country, String stateCode) {
    if (country == null || country.isBlank()) {
      return Optional.empty();
    }
    String code = country.strip().toUpperCase();
    if (!"IN".equals(code)) {
      return Optional.of(COUNTRIES.contains(code) ? "Outside India (" + Locale.of("", code).getDisplayCountry(Locale.ENGLISH) + ")" : "Outside India");
    }
    return Optional.ofNullable(stateCode == null ? null : STATES.get(stateCode.toUpperCase()));
  }

  /** The 2-digit GST code of a state, e.g. {@code 27} for {@code MH}: a GSTIN must start with it. */
  public static Optional<String> gstCode(String stateCode) {
    String value = stateCode == null ? null : STATES.get(stateCode.toUpperCase());
    return value == null ? Optional.empty() : Optional.of(value.substring(value.lastIndexOf('(') + 1, value.length() - 1));
  }
}
