package dev.ted.jittertravel.domain;

import java.util.Objects;

/**
 * What one end of a ground transfer was picked from: the hotel booking, the flight or train leg, or
 * the event whose venue it is. The transfer keeps a <em>snapshot</em> of the end's name and address
 * as well, which answers "what did I plan"; this reference is what answers "is it still true", so a
 * transfer to a hotel that was since cancelled can say so. See
 * {@code docs/GroundTransferEndpointReferencesPlan.md}.
 * <p>
 * {@link #NONE} for a bare airport, which has nothing that can be cancelled or moved, and for every
 * transfer planned before this field existed.
 * <p>
 * <strong>Not the form's token.</strong> The plan form's {@code hotel:<id>} strings are a form
 * detail; a stored payload is a contract forever (R7), so the kind is an enum and the id is the id.
 * The leg's end is stored rather than implied by which side of the transfer the source is on: a
 * stored contract says what it means.
 */
public record EndpointSource(Kind kind, String id) {

    public enum Kind {
        NONE, HOTEL, FLIGHT_ARRIVAL, FLIGHT_DEPARTURE,
        TRAIN_ARRIVAL, TRAIN_DEPARTURE, GATHERING, CONFERENCE, PRIVATE_EVENT
    }

    public static final EndpointSource NONE = new EndpointSource(Kind.NONE, "");

    public EndpointSource {
        Objects.requireNonNull(kind, "kind");
        if (id == null) {
            id = "";
        }
    }
}
