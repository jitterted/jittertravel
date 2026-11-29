package dev.ted.jittertravel.domain;

import java.util.UUID;

/**
 * Test fixture: an end of the given kind, picked from something with a fresh id. For a test whose
 * claim is about the kind ("a hotel is held to its days") and not about which thing it points at.
 * Where the id matters, build the variant directly with the id the test means.
 */
public final class EndpointSources {

    private EndpointSources() {
    }

    public static EndpointSource of(EndpointSource.Kind kind) {
        return of(kind, UUID.randomUUID());
    }

    /** An end of the given kind pointing at {@code id}, for a table of kinds that share one id. */
    public static EndpointSource of(EndpointSource.Kind kind, UUID id) {
        return switch (kind) {
            case NONE -> EndpointSource.NONE;
            case HOTEL -> new EndpointSource.Hotel(HotelBookingId.of(id));
            case FLIGHT_ARRIVAL -> new EndpointSource.FlightArrival(FlightId.of(id));
            case FLIGHT_DEPARTURE -> new EndpointSource.FlightDeparture(FlightId.of(id));
            case TRAIN_ARRIVAL -> new EndpointSource.TrainArrival(TrainTripId.of(id));
            case TRAIN_DEPARTURE -> new EndpointSource.TrainDeparture(TrainTripId.of(id));
            case GATHERING -> new EndpointSource.Gathering(GatheringId.of(id));
            case CONFERENCE -> new EndpointSource.Conference(ConferenceId.of(id));
            case PRIVATE_EVENT -> new EndpointSource.PrivateEvent(PrivateEventId.of(id));
        };
    }
}
