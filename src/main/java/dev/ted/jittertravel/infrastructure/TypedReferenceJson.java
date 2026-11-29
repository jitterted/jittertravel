package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.FlightItineraryId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.NotifiedSubject;
import dev.ted.jittertravel.domain.PrivateEventId;
import dev.ted.jittertravel.domain.TrainTripId;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.util.UUID;
import java.util.function.Function;

/**
 * How a sealed reference is stored: as a {@code {"kind": "HOTEL", "id": "<uuid>"}} pair (R14). The
 * domain's sealed types hold a typed id per variant and carry no Jackson annotations
 * ({@code DomainIsPureTest}), so the mapping between a variant and its pair lives here, one exhaustive
 * switch each way.
 * <p>
 * <strong>The pair is the stored contract (R7), and it predates the sealed types:</strong> both
 * references were {@code (Kind, id)} records until 2026-11-28, and this writes exactly what Jackson
 * wrote for them, so no stored event or backup changed. {@code TypedReferenceWireFormatTest} pins
 * every variant both ways. A new variant is a new kind name in the stored JSON; renaming one is a
 * migration.
 */
final class TypedReferenceJson {

    private TypedReferenceJson() {
    }

    /** The stored shape. {@code ""} is the id of a reference that points at nothing. */
    record Pair(String kind, String id) {
    }

    static SimpleModule module() {
        return new SimpleModule("TypedReferences")
                .addSerializer(EndpointSource.class, new PairSerializer<>(TypedReferenceJson::pairOf))
                .addDeserializer(EndpointSource.class,
                        new PairDeserializer<>(EndpointSource.class, TypedReferenceJson::endpointSourceOf))
                .addSerializer(NotifiedSubject.class, new PairSerializer<>(TypedReferenceJson::pairOf))
                .addDeserializer(NotifiedSubject.class,
                        new PairDeserializer<>(NotifiedSubject.class, TypedReferenceJson::notifiedSubjectOf));
    }

    static Pair pairOf(EndpointSource source) {
        String kind = source.kind().name();
        return switch (source) {
            case EndpointSource.None _ -> new Pair(kind, "");
            case EndpointSource.Hotel hotel -> new Pair(kind, hotel.hotelBookingId().id().toString());
            case EndpointSource.FlightArrival flight -> new Pair(kind, flight.flightId().id().toString());
            case EndpointSource.FlightDeparture flight -> new Pair(kind, flight.flightId().id().toString());
            case EndpointSource.TrainArrival train -> new Pair(kind, train.trainTripId().id().toString());
            case EndpointSource.TrainDeparture train -> new Pair(kind, train.trainTripId().id().toString());
            case EndpointSource.Gathering gathering -> new Pair(kind, gathering.gatheringId().id().toString());
            case EndpointSource.Conference conference -> new Pair(kind, conference.conferenceId().id().toString());
            case EndpointSource.PrivateEvent privateEvent ->
                    new Pair(kind, privateEvent.privateEventId().id().toString());
        };
    }

    static EndpointSource endpointSourceOf(Pair pair) {
        return switch (EndpointSource.Kind.valueOf(pair.kind())) {
            case NONE -> EndpointSource.NONE;
            case HOTEL -> new EndpointSource.Hotel(HotelBookingId.of(uuidOf(pair)));
            case FLIGHT_ARRIVAL -> new EndpointSource.FlightArrival(FlightId.of(uuidOf(pair)));
            case FLIGHT_DEPARTURE -> new EndpointSource.FlightDeparture(FlightId.of(uuidOf(pair)));
            case TRAIN_ARRIVAL -> new EndpointSource.TrainArrival(TrainTripId.of(uuidOf(pair)));
            case TRAIN_DEPARTURE -> new EndpointSource.TrainDeparture(TrainTripId.of(uuidOf(pair)));
            case GATHERING -> new EndpointSource.Gathering(GatheringId.of(uuidOf(pair)));
            case CONFERENCE -> new EndpointSource.Conference(ConferenceId.of(uuidOf(pair)));
            case PRIVATE_EVENT -> new EndpointSource.PrivateEvent(PrivateEventId.of(uuidOf(pair)));
        };
    }

    /** Throws {@link IllegalArgumentException} for an id that is not a UUID, reported as bad input. */
    private static UUID uuidOf(Pair pair) {
        return UUID.fromString(pair.id());
    }

    static Pair pairOf(NotifiedSubject subject) {
        String kind = subject.kind().name();
        return switch (subject) {
            case NotifiedSubject.Flight flight -> new Pair(kind, flight.flightId().id().toString());
            case NotifiedSubject.FlightItinerary itinerary ->
                    new Pair(kind, itinerary.flightItineraryId().id().toString());
            case NotifiedSubject.Conference conference -> new Pair(kind, conference.conferenceId().id().toString());
        };
    }

    static NotifiedSubject notifiedSubjectOf(Pair pair) {
        return switch (NotifiedSubject.Kind.valueOf(pair.kind())) {
            case FLIGHT -> new NotifiedSubject.Flight(FlightId.of(uuidOf(pair)));
            case FLIGHT_ITINERARY -> new NotifiedSubject.FlightItinerary(FlightItineraryId.of(uuidOf(pair)));
            case CONFERENCE -> new NotifiedSubject.Conference(ConferenceId.of(uuidOf(pair)));
        };
    }

    private static final class PairSerializer<T> extends ValueSerializer<T> {
        private final Function<T, Pair> toPair;

        PairSerializer(Function<T, Pair> toPair) {
            this.toPair = toPair;
        }

        @Override
        public void serialize(T value, JsonGenerator generator, SerializationContext context) {
            context.writeValue(generator, toPair.apply(value));
        }
    }

    private static final class PairDeserializer<T> extends ValueDeserializer<T> {
        private final Class<T> type;
        private final Function<Pair, T> fromPair;

        PairDeserializer(Class<T> type, Function<Pair, T> fromPair) {
            this.type = type;
            this.fromPair = fromPair;
        }

        @Override
        public T deserialize(JsonParser parser, DeserializationContext context) {
            Pair pair = context.readValue(parser, Pair.class);
            try {
                return fromPair.apply(pair);
            } catch (IllegalArgumentException notAReference) {
                return context.reportInputMismatch(type, "Not a stored %s: %s (%s)",
                        type.getSimpleName(), pair, notAReference.getMessage());
            }
        }
    }
}
