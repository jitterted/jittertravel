package dev.ted.jittertravel.domain;

/**
 * One end of a ground transfer whose time the flight or train at that end contradicts: the hop
 * leaves before the leg lands, or arrives after it leaves. The side says which of the transfer's
 * own times is wrong (the departure time for the origin, the arrival time for the destination); the
 * form decides which input that is.
 */
public record LegContradiction(TransferSide side, String message) {
}
