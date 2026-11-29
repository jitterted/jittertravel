package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.GroundTransferDetailsView;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointDaysMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What the Change form opens on (mockup {@code ChangeGroundTransfer.html} C): each end selected on
 * the option it was picked from unless the thing is gone, and the line under each end.
 */
class ChangeGroundTransferFormTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final GroundTransferId RIDE = GroundTransferId.random();
    private static final String TOUR = "gathering:11111111-1111-1111-1111-111111111111";
    private static final String MOTEL_ONE = "hotel:22222222-2222-2222-2222-222222222222";

    @Test
    void opensFilledInFromTheRide() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, MOTEL_ONE, "Taxi"), List.of());

        assertThat(form.request())
                .isEqualTo(new ChangeGroundTransferRequest(TOUR, MOTEL_ONE, "Taxi",
                        LocalDate.of(2026, 11, 20), LocalTime.of(16, 0), LocalTime.of(17, 0)));
    }

    @Test
    void withNothingWrongThereIsNoLineAtAll() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, MOTEL_ONE, ""), List.of());

        assertThat(form.originLine())
                .as("a plain edit form")
                .isEqualTo(EndLine.NONE);
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.NONE);
    }

    @Test
    void aGoneEndStartsEmptyAndSaysWhatWasThere() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, MOTEL_ONE, ""),
                List.of(outdated(TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                        "Motel One Berlin-Alexanderplatz", new EndpointGone(EndpointGone.How.CANCELLED))));

        assertThat(form.request().destination())
                .as("the thing is no longer one of the choices")
                .isEmpty();
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.problem("Was Motel One Berlin-Alexanderplatz, which was canceled."));
        assertThat(form.request().origin())
                .isEqualTo(TOUR);
        assertThat(form.originLine())
                .as("the other end, said to be fine in the form's ordinary grey")
                .isEqualTo(new EndLine("Unchanged.", false));
    }

    @Test
    void aMovedEndStaysSelectedAndSaysWhatIsNew() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, MOTEL_ONE, ""),
                List.of(outdated(TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                        "Motel One Berlin-Alexanderplatz",
                        new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)))));

        assertThat(form.request().destination())
                .isEqualTo(MOTEL_ONE);
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.problem("Now checks in Sat, Nov 21."));
    }

    @Test
    void bothEndsOutdatedEachSayTheirOwn() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, MOTEL_ONE, ""),
                List.of(outdated(TransferSide.ORIGIN, EndpointSource.Kind.GATHERING, "Palace tour",
                                new EndpointGone(EndpointGone.How.CANCELLED)),
                        outdated(TransferSide.DESTINATION, EndpointSource.Kind.HOTEL,
                                "Motel One Berlin-Alexanderplatz", new EndpointGone(EndpointGone.How.CANCELLED))));

        assertThat(form.originLine())
                .isEqualTo(EndLine.problem("Was Palace tour, which was canceled."));
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.problem("Was Motel One Berlin-Alexanderplatz, which was canceled."));
    }

    @Test
    void aRidePlannedBeforeReferencesAsksForBothEndsAgain() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride("", "", ""), List.of());

        assertThat(form.request().origin())
                .isEmpty();
        assertThat(form.originLine())
                .isEqualTo(EndLine.problem("Was Palace tour. Pick it again so a later change to it is noticed."));
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.problem(
                        "Was Motel One Berlin-Alexanderplatz. Pick it again so a later change to it is noticed."));
    }

    @Test
    void oneEndPlannedBeforeReferencesLeavesTheOtherUnchanged() {
        ChangeGroundTransferForm form = ChangeGroundTransferForm.of(ride(TOUR, "", ""), List.of());

        assertThat(form.originLine())
                .isEqualTo(new EndLine("Unchanged.", false));
        assertThat(form.destinationLine())
                .isEqualTo(EndLine.problem(
                        "Was Motel One Berlin-Alexanderplatz. Pick it again so a later change to it is noticed."));
    }

    private static GroundTransferDetailsView ride(String originToken, String destinationToken, String mode) {
        return new GroundTransferDetailsView(RIDE, "Palace tour", "Motel One Berlin-Alexanderplatz",
                LocalDateTime.of(2026, 11, 20, 16, 0), LocalDateTime.of(2026, 11, 20, 17, 0), mode,
                originToken, destinationToken);
    }

    private static OutdatedTransferEndpoint outdated(TransferSide side, EndpointSource.Kind kind, String name,
                                                     OutdatedTransferEndpoint.Reason reason) {
        return new OutdatedTransferEndpoint(RIDE, "Palace tour → Motel One Berlin-Alexanderplatz",
                berlin(16, 0), berlin(17, 0), side, kind, name, reason);
    }

    private static ZonedTimestamp berlin(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }
}
