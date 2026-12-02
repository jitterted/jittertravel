package dev.ted.jittertravel.domain;

import java.math.BigDecimal;

/**
 * What a stay costs in all, as the hotel's confirmation states it: {@code 334.92 USD}. The currency
 * is the ISO code the email prints, kept as written; nothing converts or adds totals, so it never
 * needs to be more than a code.
 */
public record StayTotal(BigDecimal amount, String currency) {
    public StayTotal {
        if (amount == null || currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("A stay total needs an amount and a currency");
        }
        currency = currency.trim();
    }
}
