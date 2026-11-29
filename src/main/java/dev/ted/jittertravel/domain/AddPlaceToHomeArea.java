package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Ted confirmed that a place is in his home area, from the page a "Home area" fix opens
 * (docs/HomeAreaPlan.md D2). An internal action: nothing about the stream can refuse it, so it has
 * no decision context, and adding a place already there just records the fact again.
 * <p>
 * A blank place is data entry, refused here before {@code CommandExecutor} writes anything (the
 * "validate before the WAL" rule). Only a hand-edited POST can send one: the page carries the place
 * the problem named.
 *
 * @param addedAt from the injected {@code Clock}, captured at the controller.
 */
public record AddPlaceToHomeArea(String place, Instant addedAt) {

    public AddPlaceToHomeArea {
        place = new Place(place).value();
        if (place.isEmpty()) {
            throw new IllegalArgumentException("No place to add to the home area");
        }
    }

    public Stream<? extends Event> events() {
        return Stream.of(new PlaceAddedToHomeArea(place, addedAt));
    }
}
