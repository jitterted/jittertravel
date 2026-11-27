package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointSource;

import java.time.ZoneId;

/**
 * One end of a ground transfer, resolved from a form token by
 * {@link GroundTransferEndpointResolver}.
 * <p>
 * Exactly one of {@code airportCode} / {@code name} is non-blank, and that is what decides how the
 * end is published: an airport shows its code (public), a place shows only its city and its US
 * state or country ({@link CityLabel}) — the {@code name} (a hotel name) is <strong>private</strong> and never reaches an
 * anonymous viewer. The {@code address} is a snapshot, copied at submit time.
 * <p>
 * Each end resolves its own {@code zone}, so an unresolvable destination is caught as well as an
 * unresolvable origin; the transfer itself is timestamped in the <em>origin's</em> zone (a transfer
 * that crosses a zone boundary is out of scope — see docs/archived/GroundTransferPlan.md).
 * <p>
 * {@code source} is what the end was picked from — the booking, leg or event the token named — so
 * the transfer keeps the reference as well as the snapshot
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}).
 */
public record TransferEndpoint(String airportCode, String name, Address address, ZoneId zone,
                               EndpointSource source) {
}
