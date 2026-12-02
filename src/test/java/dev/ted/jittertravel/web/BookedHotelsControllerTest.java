package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookedHotelsProjector;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The controller reads {@code ?cancelled=} and hands the projector's answer to the renderer; a real
 * projector fed real events, so what the page lists is what the events say.
 */
class BookedHotelsControllerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    private final BookedHotelsProjector projector = new BookedHotelsProjector();
    private final HotelEmailsProjector hotelEmailsProjector = new HotelEmailsProjector();
    private final BookedHotelsController controller =
            new BookedHotelsController(projector, hotelEmailsProjector, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void theLinkToHotelEmailsCountsTheOnesWaiting() {
        BookingEmailId email = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        hotelEmailsProjector.handle(Stream.of(new StoredEvent(1, BookingEmailReceived.class, UUID.randomUUID(), NOW,
                new BookingEmailReceived(email, new EmailMessageId("<m@hotel.example>"), "Hotel",
                        "booking@hotel.example", "Your booking", NOW), UUID.randomUUID())));

        assertThat(controller.bookedHotels(null, null).getBody())
                .contains("<p class=\"hotel-emails-line\"><a href=\"/hotel-emails\" class=\"hotel-emails-link\">"
                          + "Hotel Emails</a><span class=\"hotel-emails-waiting\">1 waiting to be matched</span></p>");
    }

    @Test
    void withNothingWaitingTheLinkStaysAndNoCountShows() {
        assertThat(controller.bookedHotels(null, null).getBody())
                .contains("<p class=\"hotel-emails-line\"><a href=\"/hotel-emails\" class=\"hotel-emails-link\">"
                          + "Hotel Emails</a></p>")
                .doesNotContain("<span class=\"hotel-emails-waiting\">");
    }

    @Test
    void canceledStaysAreHiddenByDefaultAndTheSwitchCountsThem() {
        bookLiveAndCanceledStays();

        String body = controller.bookedHotels(null, null).getBody();

        assertThat(body)
                .contains(">Hotel Moxy</a>")
                .doesNotContain("Hotel Adlon")
                .contains("aria-pressed=\"false\"")
                .contains("Show Canceled Hotels<b>1</b>");
    }

    @Test
    void cancelledShowListsTheCanceledStayAndKeepsTheTimeFilter() {
        bookLiveAndCanceledStays();

        String body = controller.bookedHotels("all", "show").getBody();

        assertThat(body)
                .contains(">Hotel Moxy</a>")
                .as("The canceled stay is listed, its name opening its details (HotelBookingDetails mockup D2)")
                .contains("/details\" class=\"hotel-details-link\">Hotel Adlon</a></td>")
                .contains("aria-pressed=\"true\"")
                .contains("<a href=\"/booked-hotels?filter=all&amp;cancelled=show\" class=\"active\">All</a>");
    }

    private void bookLiveAndCanceledStays() {
        HotelBooked live = hotelBooked("Hotel Moxy", LocalDateTime.of(2026, 7, 1, 15, 0));
        HotelBooked canceled = hotelBooked("Hotel Adlon", LocalDateTime.of(2026, 7, 10, 15, 0));
        projector.handle(Stream.of(stored(live), stored(canceled),
                stored(new HotelBookingCancelled(canceled.hotelBookingId(), ""))));
    }

    private static HotelBooked hotelBooked(String name, LocalDateTime checkIn) {
        return new HotelBooked(
                HotelBookingId.random(),
                name,
                new Address("1 Hauptstraße", "Berlin", "", "10115", "DE", null),
                ZonedTimestamp.fromLocal(checkIn, ZONE),
                ZonedTimestamp.fromLocal(checkIn.plusDays(2), ZONE),
                BookingIntent.FINAL,
                null,
                null);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID());
    }
}
