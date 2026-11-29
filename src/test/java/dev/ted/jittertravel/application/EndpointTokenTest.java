package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.EndpointSource.Kind;
import dev.ted.jittertravel.domain.EndpointSources;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Change form opens on the option each end was picked from, so a recorded source has to turn
 * back into the token that option carries — the inverse of what the resolver reads.
 */
class EndpointTokenTest {

    private static final String ID = "3f1c2a9e-7b4d-4e8a-9c1f-2d5e6a7b8c9d";

    static Stream<Arguments> everyKind() {
        return Stream.of(
                Arguments.of(Kind.HOTEL, "", "hotel:" + ID),
                Arguments.of(Kind.FLIGHT_ARRIVAL, "BER", "airport:BER:" + ID),
                Arguments.of(Kind.FLIGHT_DEPARTURE, "FRA", "airport:FRA:" + ID),
                Arguments.of(Kind.TRAIN_ARRIVAL, "", "train:" + ID + ":arrival"),
                Arguments.of(Kind.TRAIN_DEPARTURE, "", "train:" + ID + ":departure"),
                Arguments.of(Kind.GATHERING, "", "gathering:" + ID),
                Arguments.of(Kind.CONFERENCE, "", "conference:" + ID),
                Arguments.of(Kind.PRIVATE_EVENT, "", "private-event:" + ID));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyKind")
    void aSourceIsTheTokenItsOptionCarries(Kind kind, String airportCode, String token) {
        assertThat(GroundTransferEndpointResolver.tokenOf(EndpointSources.of(kind, UUID.fromString(ID)), airportCode))
                .as("the token for " + kind)
                .hasValue(token);
    }

    @Test
    void anEndThatPointsAtNothingHasNoToken() {
        assertThat(GroundTransferEndpointResolver.tokenOf(EndpointSource.NONE, "BER"))
                .as("a ride planned before sources leaves its select empty")
                .isEmpty();
    }
}
