package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.PlanGroundTransferCommand;
import dev.ted.jittertravel.web.PlanGroundTransferRequest;

import java.util.UUID;

/**
 * Maps the ground-transfer form to its domain command, resolving each endpoint token to a real
 * place through {@link GroundTransferEndpointResolver} (see {@link ResolvedRide}, shared with the
 * change form).
 */
public class PlanGroundTransferHandler {

    private final GroundTransferEndpointResolver endpoints;

    public PlanGroundTransferHandler(GroundTransferEndpointResolver endpoints) {
        this.endpoints = endpoints;
    }

    public PlanGroundTransferCommand handle(PlanGroundTransferRequest request) {
        ResolvedRide ride = ResolvedRide.resolve(endpoints, request.origin(), request.destination(),
                request.date(), request.departureTime(), request.arrivalTime(), request.mode());
        return new PlanGroundTransferCommand(
                GroundTransferId.of(UUID.fromString(request.groundTransferId())),
                ride.origin().airportCode(), ride.origin().name(), ride.origin().address(),
                ride.destination().airportCode(), ride.destination().name(), ride.destination().address(),
                ride.departsAt(), ride.arrivesAt(), ride.mode(),
                ride.origin().source(), ride.destination().source(),
                ride.originWindow(), ride.destinationWindow());
    }
}
