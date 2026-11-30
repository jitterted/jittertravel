package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AcceptTransferEndpointMove;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource.Kind;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.NoEndpointMoveToAccept;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

/**
 * Plain unit test of the Still fine controller (D2d): which ends it offers the page for, where each
 * way out goes, and that the green line is left only when something was kept. The projector and the
 * service are stubs; the rule they apply is tested where it lives.
 */
@ExtendWith(MockitoExtension.class)
class AcceptTransferEndpointMoveControllerTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final UUID RIDE = UUID.fromString("770e8400-e29b-41d4-a716-446655440000");

    @Mock
    AcceptTransferEndpointMove acceptTransferEndpointMove;

    @Mock
    ScheduleGapProjector scheduleGapProjector;

    @Test
    void theFormSaysWhichRideAndWhatMoved() {
        reported(flightMoved(EndpointMove.MOVED_THE_SAME_DAY));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller().stillFineForm(RIDE.toString(), "origin", "problems-list", null, model);

        assertThat(view)
                .isEqualTo(AcceptTransferEndpointMoveController.VIEW);
        assertThat(model.getAttribute("route"))
                .isEqualTo("BER → Leonardo Hotel Berlin Mitte");
        assertThat(model.getAttribute("when"))
                .isEqualTo("Fri, Nov 20, 7:30 PM → 8:15 PM");
        assertThat(model.getAttribute("sentence"))
                .isEqualTo("Flight LH 1234 now arrives 3:00 PM instead of 6:00 PM");
        assertThat(model.getAttribute("end"))
                .as("posted back with the form")
                .isEqualTo("origin");
    }

    @Test
    void aMoveOntoAnotherDayHasNoFormAndGoesBack() {
        reported(flightMoved(EndpointMove.MOVED_TO_ANOTHER_DAY));

        assertThat(controller().stillFineForm(RIDE.toString(), "origin", "problems-calendar", null, new ExtendedModelMap()))
                .isEqualTo("redirect:/schedule-problems?view=calendar");
    }

    @Test
    void anEndReportedForSomethingElseHasNoForm() {
        reported(new OutdatedTransferEndpoint(GroundTransferId.of(RIDE), "BER → Leonardo Hotel Berlin Mitte",
                berlin(19, 30), berlin(20, 15), TransferSide.ORIGIN, Kind.FLIGHT_ARRIVAL, "LH 1234",
                new EndpointGone(EndpointGone.How.CANCELLED)));

        assertThat(controller().stillFineForm(RIDE.toString(), "origin", null, null, new ExtendedModelMap()))
                .as("with no origin, the report itself")
                .isEqualTo("redirect:/schedule-problems");
    }

    @Test
    void aMadeUpEndOrIdGoesBackWithoutAsking() {
        assertThat(controller().stillFineForm(RIDE.toString(), "middle", null, null, new ExtendedModelMap()))
                .isEqualTo("redirect:/schedule-problems");
        assertThat(controller().stillFineForm("not-a-ride", "origin", null, null, new ExtendedModelMap()))
                .isEqualTo("redirect:/schedule-problems");
    }

    @Test
    void keepingItLeavesTheGreenLineAndGoesBackWhereTheLinkWasClicked() {
        reported(flightMoved(EndpointMove.MOVED_THE_SAME_DAY));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller().stillFine(RIDE.toString(), "origin", "problems-list", null, redirect);

        assertThat(view)
                .isEqualTo("redirect:/schedule-problems?view=list");
        assertThat(redirect.getFlashAttributes().get(AcceptTransferEndpointMoveController.KEPT))
                .isEqualTo("Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM.");
        assertThat(redirect.getFlashAttributes().get(AcceptTransferEndpointMoveController.KEPT_RIDE))
                .as("which ride, so the itinerary can draw the line on its card")
                .isEqualTo(RIDE.toString());
        then(acceptTransferEndpointMove).should()
                .accept(any(), any());
    }

    @Test
    void aRefusedKeepLeavesNoLine() {
        reported(flightMoved(EndpointMove.MOVED_THE_SAME_DAY));
        willThrow(new NoEndpointMoveToAccept("moved again")).given(acceptTransferEndpointMove).accept(any(), any());
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        String view = controller().stillFine(RIDE.toString(), "origin", null, null, redirect);

        assertThat(view)
                .isEqualTo("redirect:/schedule-problems");
        assertThat(redirect.getFlashAttributes())
                .as("nothing was kept, so nothing is said")
                .isEmpty();
    }

    @Test
    void aPostForAnEndWithNothingToKeepNeverReachesTheCommand() {
        reported(flightMoved(EndpointMove.NO_LONGER_FITS_THE_RIDE));

        String view = controller().stillFine(RIDE.toString(), "origin", "problems-calendar", null,
                                             new RedirectAttributesModelMap());

        assertThat(view)
                .as("back where the link was clicked, having done nothing")
                .isEqualTo("redirect:/schedule-problems?view=calendar");
        then(acceptTransferEndpointMove).should(never())
                .accept(any(), any());
    }

    private AcceptTransferEndpointMoveController controller() {
        return new AcceptTransferEndpointMoveController(acceptTransferEndpointMove, scheduleGapProjector);
    }

    private void reported(OutdatedTransferEndpoint outdated) {
        given(scheduleGapProjector.outdatedTransferEndpoint(GroundTransferId.of(RIDE), TransferSide.ORIGIN))
                .willReturn(Optional.of(outdated));
    }

    /** M7's ride: BER to the hotel at 7:30 PM, after LH 1234, which was to land at 6:00 PM and now lands at 3:00. */
    private static OutdatedTransferEndpoint flightMoved(EndpointMove move) {
        return new OutdatedTransferEndpoint(GroundTransferId.of(RIDE), "BER → Leonardo Hotel Berlin Mitte",
                berlin(19, 30), berlin(20, 15), TransferSide.ORIGIN, Kind.FLIGHT_ARRIVAL, "LH 1234",
                new EndpointTimeMoved(berlin(18, 0), berlin(15, 0), move));
    }

    private static ZonedTimestamp berlin(int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, hour, minute), BERLIN);
    }
}
