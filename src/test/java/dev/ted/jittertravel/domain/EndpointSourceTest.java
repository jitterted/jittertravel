package dev.ted.jittertravel.domain;

import org.junit.jupiter.api.Test;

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
