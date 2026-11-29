package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotifiedSubjectTest {

    @Test
    void aSubjectNamesWhatItIsAbout() {
        assertThatThrownBy(() -> new NotifiedSubject.Flight(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NotifiedSubject.FlightItinerary(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NotifiedSubject.Conference(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eachVariantIsNamedByItsKind() {
        assertThat(NotifiedSubject.flight(FlightId.random()).kind())
                .isEqualTo(NotifiedSubject.Kind.FLIGHT);
        assertThat(NotifiedSubject.itinerary(FlightItineraryId.of(UUID.randomUUID())).kind())
                .isEqualTo(NotifiedSubject.Kind.FLIGHT_ITINERARY);
        assertThat(NotifiedSubject.conference(ConferenceId.random()).kind())
                .isEqualTo(NotifiedSubject.Kind.CONFERENCE);
    }

    @Test
    void aFlightAndAnItinerarySharingAnIdAreDifferentSubjects() {
        UUID id = UUID.randomUUID();

        assertThat(NotifiedSubject.flight(FlightId.of(id)))
                .as("the subject is the kind and the id together")
                .isNotEqualTo(NotifiedSubject.itinerary(FlightItineraryId.of(id)));
    }
}
