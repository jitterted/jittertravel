package dev.ted.jittertravel.domain;

/**
 * A sender whose hotel emails JitterTravel can read: one constant per handler. Stored by name in
 * {@link HotelConfirmationRead}, so a constant is contract (R7) — renaming one is a migration.
 */
public enum HotelEmailSender {
    IHG,
    MARRIOTT
}
