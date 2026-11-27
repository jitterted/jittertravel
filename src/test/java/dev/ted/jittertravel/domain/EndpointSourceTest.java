package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EndpointSourceTest {

    @Test
    void aNullIdIsTheEmptyId() {
        assertThat(new EndpointSource(EndpointSource.Kind.NONE, null))
                .as("no null Strings in the domain")
                .isEqualTo(EndpointSource.NONE);
    }

    @Test
    void aKindIsRequired() {
        assertThatThrownBy(() -> new EndpointSource(null, "88888888-8888-8888-8888-888888888888"))
                .isInstanceOf(NullPointerException.class);
    }

    /** SoCraTes-shaped: Aug 27 to Aug 30, in Berlin's zone. */
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final TransferEndpointWindow AUG_27_TO_30 = new TransferEndpointWindow(
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 27, 9, 0), BERLIN),
            ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 30, 13, 0), BERLIN));

    @ParameterizedTest
    @EnumSource(value = EndpointSource.Kind.class, names = {"HOTEL", "GATHERING", "CONFERENCE", "PRIVATE_EVENT"})
    void aHotelOrEventExcludesExactlyTheDaysOutsideItsOwn(EndpointSource.Kind kind) {
        EndpointSource source = new EndpointSource(kind, "some-id");

        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 26)))
                .as("the day before it starts: no margin")
                .isTrue();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 27)))
                .as("its first day")
                .isFalse();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 30)))
                .as("its last day")
                .isFalse();
        assertThat(source.excludesDay(AUG_27_TO_30, LocalDate.of(2026, 8, 31)))
                .as("the day after it ends: no margin")
                .isTrue();
        assertThat(source.excludesDay(null, LocalDate.of(2026, 8, 26)))
                .as("days not known exclude nothing")
                .isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = EndpointSource.Kind.class,
                names = {"NONE", "FLIGHT_ARRIVAL", "FLIGHT_DEPARTURE", "TRAIN_ARRIVAL", "TRAIN_DEPARTURE"})
    void aLegOrABareAirportIsNeverHeldToADay(EndpointSource.Kind kind) {
        assertThat(new EndpointSource(kind, "some-id").excludesDay(AUG_27_TO_30, LocalDate.of(2026, 9, 15)))
                .as("a leg is held to its time instead, and an overnight landing is ridden from the next day")
                .isFalse();
    }

    @Test
    void aTransferPlannedWithoutSourcesPointsAtNothing() {
        GroundTransferPlanned planned = new GroundTransferPlanned(
                GroundTransferId.random(), "DEN", "", new Address("", "Denver", "", "", "US", "Denver"),
                "", "Marriott Lone Tree", new Address("", "Lone Tree", "CO", "", "US", "Lone Tree"),
                null, null, "", null, null);

        assertThat(planned.originSource())
                .as("a stored payload from before the field binds null, which means no source")
                .isEqualTo(EndpointSource.NONE);
        assertThat(planned.destinationSource())
                .isEqualTo(EndpointSource.NONE);
    }
}
