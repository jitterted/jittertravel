package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The route is the one string Schedule Problems and the cancel pages both name a ride by, so it is
 * built in one place: each end's owner label, origin first.
 */
class TransferEndpointLabelTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private final TransferEndpointLabel label = new TransferEndpointLabel();

    @Test
    void theRouteIsEachEndsOwnerLabelOriginFirst() {
        assertThat(label.ownerRoute(ride("BER", "", "", "Leonardo Hotel Berlin Mitte")))
                .isEqualTo("BER → Leonardo Hotel Berlin Mitte");
    }

    @Test
    void anEndWithNoCodeAndNoNameIsItsCity() {
        assertThat(label.ownerRoute(ride("", "", "BER", "")))
                .isEqualTo("Potsdam → BER");
    }

    private static GroundTransferPlanned ride(String originCode, String originName,
                                              String destinationCode, String destinationName) {
        Address potsdam = new Address("", "Potsdam", "", "", "DE", "");
        Address berlin = new Address("", "Berlin", "", "", "DE", "");
        return new GroundTransferPlanned(GroundTransferId.random(),
                originCode, originName, potsdam,
                destinationCode, destinationName, berlin,
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, 19, 30), BERLIN),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, 20, 15), BERLIN), "",
                EndpointSource.NONE, EndpointSource.NONE, null, null);
    }
}
