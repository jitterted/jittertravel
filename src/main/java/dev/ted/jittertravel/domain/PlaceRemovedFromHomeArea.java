package dev.ted.jittertravel.domain;

import java.time.Instant;

/**
 * Ted took a place back out of his home area, usually after a misclick on the "Home area" fix. The
 * problems that place had cleared come back, and adding it again from the next problem puts it back
 * (docs/HomeAreaPlan.md D4). A past-tense fact appended to the log, so nothing is destroyed.
 * <p>
 * {@code place} is normalized exactly as {@link PlaceAddedToHomeArea#place()} is, so a removal
 * finds the addition it undoes whatever whitespace either was typed with; the comparison itself
 * ignores case.
 *
 * @param removedAt when Ted removed it, from the injected {@code Clock} at the boundary. In the
 *                  payload because the envelope's insert time may never be read (R11, R13).
 */
public record PlaceRemovedFromHomeArea(
        String place,
        Instant removedAt
) implements Event {

    public PlaceRemovedFromHomeArea {
        place = new Place(place).value();
    }
}
