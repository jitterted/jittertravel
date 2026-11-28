package dev.ted.jittertravel.domain;

/**
 * How the moment of a ride's endpoint (a leg's arrival or departure, an event's start or end) has
 * moved since the ride was planned around it ({@code docs/GroundTransferEndpointReferencesPlan.md},
 * D2b and D2d). Only {@link #MOVED_THE_SAME_DAY} may be kept with "Still fine": every other move is
 * either no move worth reporting or one no reasonable answer accepts in a tap.
 */
public enum EndpointMove {

    /** Two hours or less either way, and still on the right side of the ride: the same ride. */
    WITHIN_TWO_HOURS,

    /** The leg now lands after the ride leaves, or leaves before it gets there, however small the move. */
    NO_LONGER_FITS_THE_RIDE,

    /** More than two hours, the ride still fits, and it is the same day: "Still fine" is a fair answer. */
    MOVED_THE_SAME_DAY,

    /**
     * More than two hours and onto another day (Ted, 2026-11-27): a ride waiting a day for a flight is
     * almost certainly a mistake, so it is not one tap to keep. Change transfer remains, deliberately.
     */
    MOVED_TO_ANOTHER_DAY;

    /** Whether "Still fine" may keep the ride as it is (D2d). */
    public boolean canBeKeptAsItIs() {
        return this == MOVED_THE_SAME_DAY;
    }
}
