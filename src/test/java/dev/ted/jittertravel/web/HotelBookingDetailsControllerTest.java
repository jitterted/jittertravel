package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBookingDetailsProjector;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HotelBookingDetailsControllerTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));

    private final HotelBookingDetailsProjector projector = new HotelBookingDetailsProjector();
    private final HotelBookingDetailsController controller =
            new HotelBookingDetailsController(projector, new ViewerTodayZone(PACIFIC), " pat@example.com ");

    @Test
    void aBookedStayRendersItsDetails() {
        HotelBooked booked = new HotelBooked(STAY, "Holiday Inn Lindenfeld - Bayside",
                new Address("1200 Harbor View Road", "Lindenfeld", "CA", "92000", "US", "Lindenfeld"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 9, 15, 0), PACIFIC),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 11, 11, 0), PACIFIC),
                BookingIntent.FINAL, "", null);
        projector.handle(Stream.of(new StoredEvent(1, HotelBooked.class, UUID.randomUUID(),
                Instant.parse("2026-12-01T20:00:00Z"), booked, UUID.randomUUID())));

        ResponseEntity<String> page = controller.details(STAY.id().toString(), new MockHttpServletRequest());

        assertThat(page.getStatusCode().value())
                .isEqualTo(200);
        assertThat(page.getBody())
                .contains("<title>Holiday Inn Lindenfeld - Bayside</title>");
    }

    @Test
    void anUnknownOrMalformedIdIs404() {
        assertThat(controller.details(STAY.id().toString(), new MockHttpServletRequest()).getStatusCode().value())
                .as("Never booked")
                .isEqualTo(404);
        assertThat(controller.details("not-an-id", new MockHttpServletRequest()).getStatusCode().value())
                .isEqualTo(404);
    }
}
