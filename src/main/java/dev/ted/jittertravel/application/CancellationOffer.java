package dev.ted.jittertravel.application;

import java.util.List;

/**
 * The stays a waiting cancellation email names, as {@code /hotel-emails} offers them (D8).
 *
 * @param byNumber whether the stay was found by its confirmation number, which is certain; otherwise
 *                 {@code stays} share the email's nights and carry no number, a suggestion
 * @param stays    booked ones first; empty when nothing matches
 */
public record CancellationOffer(boolean byNumber, List<StayChoice> stays) {
    public CancellationOffer {
        stays = List.copyOf(stays);
    }
}
