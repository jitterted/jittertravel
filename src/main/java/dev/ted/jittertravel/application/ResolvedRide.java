package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.TransferEndpointWindow;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * A ride's two picked ends resolved to real places, with its times stamped and its mode settled:
 * what the plan form and the change form both submit, mapped once for both
 * ({@link PlanGroundTransferHandler}, {@link ChangeGroundTransferHandler}).
 * <p>
 * <strong>One zone for both ends, taken from the origin.</strong> A transfer that crosses a zone
 * boundary is out of scope; the schedule timeline compares <em>cities</em>, not zones, so nothing
 * downstream is harmed by the simplification.
 */
record ResolvedRide(TransferEndpoint origin, TransferEndpoint destination,
                    ZonedTimestamp departsAt, ZonedTimestamp arrivesAt, String mode,
                    TransferEndpointWindow originWindow, TransferEndpointWindow destinationWindow) {

    static ResolvedRide resolve(GroundTransferEndpointResolver endpoints,
                                String originToken, String destinationToken,
                                LocalDate date, LocalTime departureTime, LocalTime arrivalTime,
                                String mode) {
        // Compared as places, before resolution: two place tokens that differ can never name the
        // same place (an airport is not a hotel, and each hotel token carries its own booking id).
        // It is the *place* token rather than the submitted one because an airport's carries the
        // flight leg that offered it — landing at DEN and leaving from DEN are two tokens and one
        // place, and a transfer between them still goes nowhere.
        String originPlace = GroundTransferEndpointResolver.placeToken(originToken);
        if (originPlace != null && originPlace.equals(
                GroundTransferEndpointResolver.placeToken(destinationToken))) {
            throw new SameTransferEndpoints("A transfer needs two different places");
        }
        TransferEndpoint origin = endpoints.resolveOrigin(originToken);
        TransferEndpoint destination = endpoints.resolveDestination(destinationToken);
        ZoneId zone = origin.zone();
        return new ResolvedRide(origin, destination,
                ZonedTimestamp.fromLocal(date.atTime(departureTime), zone),
                ZonedTimestamp.fromLocal(date.atTime(arrivalTime), zone),
                settled(mode),
                endpoints.originWindow(originToken).orElse(null),
                endpoints.destinationWindow(destinationToken).orElse(null));
    }

    /**
     * The one field Ted types rather than picks, so it is the one that arrives with the whitespace
     * of a paste around it and the one an untouched input sends back as "". Both are the same thing
     * — no mode recorded — and settling that here keeps every reader downstream comparing against
     * one absent value.
     */
    private static String settled(String mode) {
        return mode == null ? "" : mode.strip();
    }
}
