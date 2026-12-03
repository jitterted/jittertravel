package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.HotelEmails;
import dev.ted.jittertravel.application.RecentDeliveries;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.ReadOnlyModeException;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailNotWaiting;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelBookingNotFound;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Where each refusal lands, one row per {@code catch}: the page re-renders with the reason, never a
 * redirect to a page that cannot show it. The service is a stub programmed to throw; whether the
 * real service raises each refusal is {@code HotelEmailsTest}'s to say.
 */
class HotelEmailsControllerTest {

    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final BookingEmailId WAITING = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId DISMISSED = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final String STAY = "33333333-3333-3333-3333-333333333333";

    private final HotelEmailsProjector projector = new HotelEmailsProjector();
    private final RecentDeliveries recentDeliveries = new RecentDeliveries();

    HotelEmailsControllerTest() {
        projector.handle(Stream.of(received(WAITING), received(DISMISSED), new BookingEmailDismissed(DISMISSED, NOW))
                .map(HotelEmailsControllerTest::stored));
    }

    static Stream<Arguments> linkRefusals() {
        return Stream.of(
                arguments(new BookingEmailNotWaiting("done"), "This email has already been matched or dismissed."),
                arguments(new HotelBookingNotFound("gone"), "That stay is no longer booked. Pick another, or record a new one."),
                arguments(new ReadOnlyModeException("read-only"),
                        "JitterTravel is in read-only mode, so nothing can be saved right now."));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("linkRefusals")
    void aRefusedLinkReRendersTheLinkPageWithTheReason(RuntimeException refusal, String error) {
        Model model = new ConcurrentModel();

        String view = controller(refusal).link(WAITING.id().toString(), STAY, new MockHttpServletRequest(), model,
                new RedirectAttributesModelMap());

        assertThat(view)
                .as("Stays on the page that can show it")
                .isEqualTo("hotel-email-link");
        assertThat(model.getAttribute("error"))
                .isEqualTo(error);
    }

    static Stream<Arguments> dismissRefusals() {
        return Stream.of(
                arguments(new BookingEmailNotWaiting("done"), "This email has already been matched or dismissed."),
                arguments(new ReadOnlyModeException("read-only"),
                        "JitterTravel is in read-only mode, so nothing can be saved right now."));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("dismissRefusals")
    void aRefusedDismissalReRendersTheDismissPageWithTheReason(RuntimeException refusal, String error) {
        Model model = new ConcurrentModel();

        String view = controller(refusal).dismiss(WAITING.id().toString(), new MockHttpServletRequest(), model,
                new RedirectAttributesModelMap());

        assertThat(view)
                .isEqualTo("hotel-email-dismiss");
        assertThat(model.getAttribute("error"))
                .isEqualTo(error);
    }

    @Test
    void anEmailAlreadyAccountedForSendsItsPagesToAll() {
        HotelEmailsController controller = controller(null);
        String id = DISMISSED.id().toString();

        assertThat(controller.linkPage(id, new MockHttpServletRequest(), new ConcurrentModel()))
                .isEqualTo("redirect:/hotel-emails?show=all");
        assertThat(controller.dismissPage(id, new MockHttpServletRequest(), new ConcurrentModel()))
                .isEqualTo("redirect:/hotel-emails?show=all");
    }

    @Test
    void anUnknownOrMalformedIdIsSentToAllAndThePromptIs404() {
        HotelEmailsController controller = controller(null);
        String unknown = UUID.fromString("99999999-9999-9999-9999-999999999999").toString();

        assertThat(controller.link("not-an-id", STAY, new MockHttpServletRequest(), new ConcurrentModel(),
                new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/hotel-emails?show=all");
        assertThat(controller.link(WAITING.id().toString(), "not-a-stay", new MockHttpServletRequest(),
                new ConcurrentModel(), new RedirectAttributesModelMap()))
                .as("A malformed stay id")
                .isEqualTo("redirect:/hotel-emails?show=all");
        assertThat(controller.dismiss(unknown, new MockHttpServletRequest(), new ConcurrentModel(),
                new RedirectAttributesModelMap()))
                .isEqualTo("redirect:/hotel-emails?show=all");
        assertThat(controller.prompt(unknown).getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void aHeldDeliveryDownloadsUnderItsArrivalAndSubject() {
        recentDeliveries.keep(WAITING, "{\"Subject\": \"Your booking\"}");

        ResponseEntity<String> download = controller(null).download(WAITING.id().toString());

        assertThat(download.getBody())
                .as("The delivery as Brevo sent it")
                .isEqualTo("{\"Subject\": \"Your booking\"}");
        assertThat(download.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .as("Saved, not shown, under a name that needs no renaming")
                .isEqualTo("attachment; filename=\"brevo-delivery-2026-12-01T200000Z-Your-booking.json\"");
    }

    @Test
    void aDeliveryNoLongerHeldIs404() {
        assertThat(controller(null).download(WAITING.id().toString()).getStatusCode().value())
                .as("Forgotten on restart, or pushed out by ten newer")
                .isEqualTo(404);
        assertThat(controller(null).download("not-an-id").getStatusCode().value())
                .isEqualTo(404);
    }

    @Test
    void theFileNameFoldsTheSubjectIntoLettersDigitsAndHyphens() {
        HotelEmailView email = new HotelEmailView(WAITING, "", "",
                "  Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027!  ", NOW, null,
                new HotelEmailView.Waiting());

        assertThat(HotelEmailsController.fileName(email))
                .as("Accents folded, punctuation and spaces become single hyphens, none at the ends")
                .isEqualTo("brevo-delivery-2026-12-01T200000Z-Your-Booking-at-Strandhotel-Mowe-from-3-Mar-2027-6-Mar-2027.json");
    }

    @Test
    void aForwardPrefixIsNotPartOfTheFileName() {
        HotelEmailView forwarded = new HotelEmailView(WAITING, "", "", "Fwd: FW: Your Booking", NOW, null,
                new HotelEmailView.Waiting());
        HotelEmailView notAPrefix = new HotelEmailView(WAITING, "", "", "Your Fwd: notes", NOW, null,
                new HotelEmailView.Waiting());

        assertThat(HotelEmailsController.fileName(forwarded))
                .as("Every stacked forward prefix goes, whatever its case")
                .isEqualTo("brevo-delivery-2026-12-01T200000Z-Your-Booking.json");
        assertThat(HotelEmailsController.fileName(notAPrefix))
                .as("Only at the start")
                .isEqualTo("brevo-delivery-2026-12-01T200000Z-Your-Fwd-notes.json");
    }

    @Test
    void aLongSubjectIsCutAndAnEmptyOneLeavesOnlyTheArrival() {
        HotelEmailView longSubject = new HotelEmailView(WAITING, "", "", "word ".repeat(40), NOW, null,
                new HotelEmailView.Waiting());
        HotelEmailView noSubject = new HotelEmailView(WAITING, "", "", "", NOW, null, new HotelEmailView.Waiting());

        assertThat(HotelEmailsController.fileName(longSubject))
                .as("At most 100 characters of subject, never ending in a hyphen")
                .isEqualTo("brevo-delivery-2026-12-01T200000Z-" + "word-".repeat(19) + "word.json");
        assertThat(HotelEmailsController.fileName(noSubject))
                .isEqualTo("brevo-delivery-2026-12-01T200000Z.json");
    }

    private HotelEmailsController controller(RuntimeException refusal) {
        return new HotelEmailsController(projector, refusing(refusal), recentDeliveries,
                new ViewerTodayZone(ZoneId.of("America/Los_Angeles")), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** A stub: throws what it was given, and does nothing else. */
    private static HotelEmails refusing(RuntimeException refusal) {
        return new HotelEmails(null, null, null, List.of()) {
            @Override
            public void link(UUID commandId, BookingEmailId bookingEmailId, HotelBookingId hotelBookingId, Instant now) {
                throw refusal;
            }

            @Override
            public void dismiss(UUID commandId, BookingEmailId bookingEmailId, Instant now) {
                throw refusal;
            }
        };
    }

    private static BookingEmailReceived received(BookingEmailId id) {
        return new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "Hotel", "booking@hotel.example", "Your booking", NOW);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID());
    }
}
