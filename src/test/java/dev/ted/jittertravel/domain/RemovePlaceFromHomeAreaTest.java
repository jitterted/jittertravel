package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RemovePlaceFromHomeAreaTest {

    private static final Instant REMOVED_AT = Instant.parse("2026-11-28T19:00:00Z");

    @Test
    void recordsThePlaceAndWhenItWasRemoved() {
        RemovePlaceFromHomeArea command = new RemovePlaceFromHomeArea(" Redwood Shores ", REMOVED_AT);

        assertThat(command.events().map(Event.class::cast))
                .containsExactly(new PlaceRemovedFromHomeArea("Redwood Shores", REMOVED_AT));
    }

    @Test
    void aBlankPlaceIsRefusedBeforeAnythingIsWritten() {
        assertThatThrownBy(() -> new RemovePlaceFromHomeArea(" ", REMOVED_AT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
