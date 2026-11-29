package dev.ted.jittertravel.domain;

import java.time.Instant;

/**
 * Ted said a place is in his home area: he sleeps at home and drives there, so a night there needs
 * no hotel and a trip there is not a journey. Recorded from a problem's "Home area" fix, the first
 * time the place shows up in one (docs/HomeAreaPlan.md D1).
 * <p>
 * The fact is about a <em>place</em>, never an event. A per-event version was probed and rejected:
 * a hotel booked afterwards next to a venue marked as home reads as driving out to the hotel and
 * back, and raises both journeys (probe F in the plan).
 * <p>
 * {@code place} is compared, not merely displayed, so it is normalized through {@link Place} here,
 * in the compact constructor that Jackson binds stored payloads through as well (the
 * "normalize in the record" rule in CLAUDE.md, and event 92's trailing space).
 *
 * @param addedAt when Ted recorded it, from the injected {@code Clock} at the boundary. Not
 *                displayed yet; it is in the payload because the envelope's insert time may never
 *                be read (R11, R13), so a date not recorded now can never be recovered.
 */
public record PlaceAddedToHomeArea(
        String place,
        Instant addedAt
) implements Event {

    public PlaceAddedToHomeArea {
        place = new Place(place).value();
    }
}
