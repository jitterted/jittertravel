package dev.ted.jittertravel.domain;

import java.time.LocalDate;

/**
 * One end of a ground transfer whose own days do not include the ride's day: the hotel's check-in
 * through check-out, or the event's start through end, each in that end's zone. Carries the facts and
 * no sentence, so the form decides how the days read and which input the refusal lands under.
 */
public record RideOutsideEndpointDays(TransferSide side, EndpointSource.Kind kind,
                                      LocalDate firstDay, LocalDate lastDay) {
}
