package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.ChangeGroundTransferCommand;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.web.ChangeGroundTransferRequest;

import java.util.UUID;

/**
 * Maps the change form to its domain command exactly as {@link PlanGroundTransferHandler} maps the
 * plan form: both go through {@link ResolvedRide}, so the two forms cannot resolve an end, stamp a
 * time or settle a mode differently.
 */
public class ChangeGroundTransferHandler {

    private final GroundTransferEndpointResolver endpoints;

    public ChangeGroundTransferHandler(GroundTransferEndpointResolver endpoints) {
        this.endpoints = endpoints;
    }

    public ChangeGroundTransferCommand handle(String groundTransferId, ChangeGroundTransferRequest request) {
        ResolvedRide ride = ResolvedRide.resolve(endpoints, request.origin(), request.destination(),
                request.date(), request.departureTime(), request.arrivalTime(), request.mode());
        return new ChangeGroundTransferCommand(
                GroundTransferId.of(UUID.fromString(groundTransferId)),
                ride.origin().airportCode(), ride.origin().name(), ride.origin().address(),
                ride.destination().airportCode(), ride.destination().name(), ride.destination().address(),
                ride.departsAt(), ride.arrivesAt(), ride.mode(),
                ride.origin().source(), ride.destination().source(),
                ride.originWindow(), ride.destinationWindow());
    }
}
