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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stored shape of the two references an event holds that can point at more than one kind of
 * thing. Written <em>before</em> they became sealed types (R14, 2026-11-28) and left unchanged by
 * that conversion, which is what proves it changed nothing on disk: an event stored before it, and a
 * backup written before it, read back the same.
 * <p>
 * The pair is {@code {"kind", "id"}}, written by the production mapper. {@code GoldenEventDeserializationTest}
 * pins the reading of whole events; this pins the writing too, for every variant, because a variant
 * the serializer forgot would write something the deserializer cannot read back.
 */
class TypedReferenceWireFormatTest {

    private static final JsonMapper MAPPER = EventJsonMapperFactory.create();
    private static final String ID = "99999999-9999-9999-9999-999999999999";
    private static final UUID UUID_ID = UUID.fromString(ID);

    static Stream<Arguments> endpointSources() {
        return Stream.of(
                Arguments.of(EndpointSource.NONE, "{\"kind\":\"NONE\",\"id\":\"\"}"),
                Arguments.of(new EndpointSource.Hotel(HotelBookingId.of(UUID_ID)), pair("HOTEL")),
                Arguments.of(new EndpointSource.FlightArrival(FlightId.of(UUID_ID)), pair("FLIGHT_ARRIVAL")),
                Arguments.of(new EndpointSource.FlightDeparture(FlightId.of(UUID_ID)), pair("FLIGHT_DEPARTURE")),
                Arguments.of(new EndpointSource.TrainArrival(TrainTripId.of(UUID_ID)), pair("TRAIN_ARRIVAL")),
                Arguments.of(new EndpointSource.TrainDeparture(TrainTripId.of(UUID_ID)), pair("TRAIN_DEPARTURE")),
                Arguments.of(new EndpointSource.Gathering(GatheringId.of(UUID_ID)), pair("GATHERING")),
                Arguments.of(new EndpointSource.Conference(ConferenceId.of(UUID_ID)), pair("CONFERENCE")),
                Arguments.of(new EndpointSource.PrivateEvent(PrivateEventId.of(UUID_ID)), pair("PRIVATE_EVENT")));
    }

    @ParameterizedTest
    @MethodSource("endpointSources")
    void anEndpointSourceIsStoredAsItsKindAndId(EndpointSource source, String json) {
        assertThat(MAPPER.writeValueAsString(source))
                .as("the stored shape of " + source)
                .isEqualTo(json);
        assertThat(MAPPER.readValue(json, EndpointSource.class))
                .as("and it reads back as itself")
                .isEqualTo(source);
    }

    static Stream<Arguments> notifiedSubjects() {
        return Stream.of(
                Arguments.of(NotifiedSubject.flight(FlightId.of(UUID_ID)), pair("FLIGHT")),
                Arguments.of(NotifiedSubject.itinerary(FlightItineraryId.of(UUID_ID)), pair("FLIGHT_ITINERARY")),
                Arguments.of(NotifiedSubject.conference(ConferenceId.of(UUID_ID)), pair("CONFERENCE")));
    }

    @ParameterizedTest
    @MethodSource("notifiedSubjects")
    void aNotifiedSubjectIsStoredAsItsKindAndId(NotifiedSubject subject, String json) {
        assertThat(MAPPER.writeValueAsString(subject))
                .as("the stored shape of " + subject)
                .isEqualTo(json);
        assertThat(MAPPER.readValue(json, NotifiedSubject.class))
                .as("and it reads back as itself")
                .isEqualTo(subject);
    }

    @Test
    void aStoredReferenceThatNamesNoKnownThingIsRefusedNotReadAsNothing() {
        assertThatThrownBy(() -> MAPPER.readValue("{\"kind\":\"HOTEL\",\"id\":\"not-a-uuid\"}", EndpointSource.class))
                .as("an id that is not one fails the read, as any malformed payload does")
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Not a stored EndpointSource");
        assertThatThrownBy(() -> MAPPER.readValue("{\"kind\":\"TAXI\",\"id\":\"" + ID + "\"}", EndpointSource.class))
                .as("so does a kind no variant has")
                .isInstanceOf(MismatchedInputException.class);
        assertThatThrownBy(() -> MAPPER.readValue("{\"kind\":\"FLIGHT\",\"id\":\"\"}", NotifiedSubject.class))
                .isInstanceOf(MismatchedInputException.class)
                .hasMessageContaining("Not a stored NotifiedSubject");
    }

    @Test
    void anEndpointSourceStoredBeforeTheFieldExistedReadsAsPointingAtNothing() {
        assertThat(MAPPER.readValue("null", EndpointSource.class))
                .as("a missing source is null here; the event's constructor reads it as NONE")
                .isNull();
    }

    private static String pair(String kind) {
        return "{\"kind\":\"" + kind + "\",\"id\":\"" + ID + "\"}";
    }
}
