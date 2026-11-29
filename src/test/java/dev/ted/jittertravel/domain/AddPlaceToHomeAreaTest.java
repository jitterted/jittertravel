package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddPlaceToHomeAreaTest {

    private static final Instant ADDED_AT = Instant.parse("2026-11-28T18:00:00Z");

    @Test
    void recordsThePlaceAndWhenItWasAdded() {
        AddPlaceToHomeArea command = new AddPlaceToHomeArea("Redwood Shores", ADDED_AT);

        assertThat(command.events().map(Event.class::cast))
                .containsExactly(new PlaceAddedToHomeArea("Redwood Shores", ADDED_AT));
    }

    @Test
    void thePlaceIsTrimmed() {
        assertThat(new AddPlaceToHomeArea(" Redwood Shores ", ADDED_AT).place())
                .isEqualTo("Redwood Shores");
    }

    @Test
    void aBlankPlaceIsRefusedBeforeAnythingIsWritten() {
        assertThatThrownBy(() -> new AddPlaceToHomeArea("  ", ADDED_AT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingPlaceIsRefusedToo() {
        assertThatThrownBy(() -> new AddPlaceToHomeArea(null, ADDED_AT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
