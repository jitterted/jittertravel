package dev.ted.jittertravel.domain;

import java.time.Instant;
import java.util.stream.Stream;

/**
 * Ted took a place back out of his home area from {@code /home-area} (docs/HomeAreaPlan.md D4).
 * An internal action, like adding one: removing a place that is not there changes nothing a read
 * model shows, so the stream has nothing to refuse it with.
 * <p>
 * A blank place is data entry, refused here before {@code CommandExecutor} writes anything. Only a
 * hand-edited POST can send one: each Remove button carries the place on its own row.
 *
 * @param removedAt from the injected {@code Clock}, captured at the controller.
 */
public record RemovePlaceFromHomeArea(String place, Instant removedAt) {

    public RemovePlaceFromHomeArea {
        place = new Place(place).value();
        if (place.isEmpty()) {
            throw new IllegalArgumentException("No place to remove from the home area");
        }
    }

    public Stream<? extends Event> events() {
        return Stream.of(new PlaceRemovedFromHomeArea(place, removedAt));
    }
}
