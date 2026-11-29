package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.SameTransferEndpoints;
import dev.ted.jittertravel.application.UnknownTransferEndpoint;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.InvalidGroundTransferDate;
import dev.ted.jittertravel.domain.InvalidGroundTransferTimeRange;
import dev.ted.jittertravel.domain.LegContradiction;
import dev.ted.jittertravel.domain.RideOutsideEndpointDays;
import dev.ted.jittertravel.domain.TransferDoesNotFitItsEnds;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZoneResolutionException;
import org.springframework.validation.BindingResult;

/**
 * Where each refusal of a ground transfer lands on its form. The plan form and the change form share
 * their inputs' names and their rules (mockup {@code ChangeGroundTransfer.html} E), so they share
 * this mapping too: one place decides which input fixes which problem.
 */
final class GroundTransferFormErrors {

    private GroundTransferFormErrors() {
    }

    /** Every refusal either form can meet when its ride is resolved and checked. */
    static void reject(RuntimeException refusal, BindingResult bindingResult) {
        switch (refusal) {
            case SameTransferEndpoints e -> bindingResult.rejectValue("destination", "sameEndpoints", e.getMessage());
            case InvalidGroundTransferTimeRange e ->
                    bindingResult.rejectValue("arrivalTime", "afterDepartureTime", e.getMessage());
            case InvalidGroundTransferDate e -> bindingResult.rejectValue("date", "dateFitsNeitherPlace", e.getMessage());
            case TransferDoesNotFitItsEnds e -> doesNotFit(e, bindingResult);
            // Which end failed is not worth guessing at: both selects are on screen, and the
            // message names the token. A global error keeps it on the page they are looking at.
            case UnknownTransferEndpoint e -> bindingResult.reject("unknownEndpoint", e.getMessage());
            case ZoneResolutionException e -> bindingResult.reject("zoneUnresolved",
                    "Could not determine the time zone of one of those places — "
                    + "pick a different endpoint, or fix the hotel's address first.");
            default -> throw refusal;
        }
    }

    private static void doesNotFit(TransferDoesNotFitItsEnds e, BindingResult bindingResult) {
        // Under the time that is wrong: leaving too early is the departure time's fault, arriving
        // too late the arrival time's (M4).
        for (LegContradiction contradiction : e.contradictions()) {
            bindingResult.rejectValue(
                    contradiction.side() == TransferSide.ORIGIN ? "departureTime" : "arrivalTime",
                    "contradictsLeg", contradiction.message());
        }
        // Under the end whose days miss the ride, because picking the right end is the usual fix:
        // the hotel at the venue rather than the conference (Ted, 2026-11-27).
        for (RideOutsideEndpointDays outside : e.daysOutside()) {
            bindingResult.rejectValue(
                    outside.side() == TransferSide.ORIGIN ? "origin" : "destination",
                    "outsideEndpointDays",
                    kindWord(outside.kind()) + " is "
                    + ContextBand.dayRange(outside.firstDay(), outside.lastDay()));
        }
    }

    /**
     * The end's kind as its group on the form names it, singular, so the message reads as the
     * label of the thing picked: one line under a select, with no name that could run long.
     */
    private static String kindWord(EndpointSource.Kind kind) {
        return switch (kind) {
            case HOTEL -> "Hotel";
            case GATHERING -> "Gathering";
            case CONFERENCE -> "Conference";
            case PRIVATE_EVENT -> "Private event";
            case NONE, FLIGHT_ARRIVAL, FLIGHT_DEPARTURE, TRAIN_ARRIVAL, TRAIN_DEPARTURE ->
                    throw new IllegalArgumentException("Not held to its days: " + kind);
        };
    }
}
