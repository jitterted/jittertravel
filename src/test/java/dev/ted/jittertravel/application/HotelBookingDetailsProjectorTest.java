package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingCancelled;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class HotelBookingDetailsProjectorTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final Instant NOW = Instant.parse("2026-12-01T20:00:00Z");
    private static final HotelBookingId STAY = HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333"));
    private static final BookingEmailId OLDER = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
    private static final BookingEmailId NEWER = BookingEmailId.of(UUID.fromString("22222222-2222-2222-2222-222222222222"));
    private static final StayTotal TOTAL = new StayTotal(new BigDecimal("334.92"), "USD");

    private final HotelBookingDetailsProjector projector = new HotelBookingDetailsProjector();
    private final AtomicLong sequence = new AtomicLong();

    @Test
    void aStayWithNoLinkedEmailHasItsFactsAndNothingFromAnEmail() {
        apply(booked());

        HotelBookingDetailsView stay = found();
        assertThat(stay.hotelName())
                .isEqualTo("Holiday Inn Lindenfeld - Bayside");
        assertThat(stay.emails())
                .as("No email linked")
                .isEmpty();
        assertThat(stay.total())
                .isEmpty();
        assertThat(stay.confirmation())
                .isEmpty();
        assertThat(stay.bookedVia())
                .isEmpty();
    }

    @Test
    void aLinkedConfirmationSuppliesTheTotalNumberAndSender() {
        apply(booked(), received(OLDER, NOW), read(OLDER, "61234567", TOTAL), new BookingEmailLinked(OLDER, STAY, NOW));

        HotelBookingDetailsView stay = found();

        assertThat(stay.total()).hasValue(TOTAL);
        assertThat(stay.bookedVia()).hasValue(HotelEmailSender.IHG);
        assertThat(stay.confirmation())
                .isPresent()
                .map(HotelBookingDetailsView.LinkedEmail::messageId)
                .as("The email the Gmail link opens")
                .hasValue(new EmailMessageId("<" + OLDER.id() + "@hotel.example>"));
    }

    @Test
    void emailsAreNewestFirstAndTheNewestThatStatesATotalWins() {
        apply(booked(),
                received(OLDER, NOW.minusSeconds(3600)), read(OLDER, "61234567", TOTAL),
                received(NEWER, NOW), new BookingEmailLinked(OLDER, STAY, NOW),
                new BookingEmailLinked(NEWER, STAY, NOW));

        HotelBookingDetailsView stay = found();

        assertThat(stay.emails())
                .extracting(HotelBookingDetailsView.LinkedEmail::receivedAt)
                .containsExactly(NOW, NOW.minusSeconds(3600));
        assertThat(stay.total())
                .as("The newer email stated none, so the older one's total stands")
                .hasValue(TOTAL);
    }

    @Test
    void aCancelledStayIsStillFoundWithItsReason() {
        apply(booked(), new HotelBookingCancelled(STAY, "found cheaper"));

        HotelBookingDetailsView stay = found();
        assertThat(stay.cancelled())
                .as("Still on its details page, marked cancelled")
                .isTrue();
        assertThat(stay.cancellationReason())
                .isEqualTo("found cheaper");
    }

    @Test
    void aStayWithNoMapsUrlGetsOneFromItsAddress() {
        apply(booked());

        assertThat(found().mapsUrl())
                .startsWith("https://");
    }

    /** Asserts the stay is there before handing it over, so a missing one fails as an assertion. */
    private HotelBookingDetailsView found() {
        Optional<HotelBookingDetailsView> stay = projector.find(STAY);
        assertThat(stay)
                .as("No details for stay " + STAY)
                .isPresent();
        return stay.get();
    }

    @Test
    void anUnknownStayIsEmpty() {
        assertThat(projector.find(STAY)).isEmpty();
    }

    private void apply(Event... events) {
        projector.handle(Stream.of(events).map(event -> new StoredEvent(sequence.incrementAndGet(),
                event.getClass(), UUID.randomUUID(), NOW, event, UUID.randomUUID())));
    }

    private static HotelBooked booked() {
        return new HotelBooked(STAY, "Holiday Inn Lindenfeld - Bayside",
                new Address("1200 Harbor View Road", "Lindenfeld", "CA", "92000", "US", "Lindenfeld"),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 9, 15, 0), PACIFIC),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 12, 11, 11, 0), PACIFIC),
                BookingIntent.FINAL, "", null);
    }

    private static BookingEmailReceived received(BookingEmailId id, Instant at) {
        return new BookingEmailReceived(id, new EmailMessageId("<" + id.id() + "@hotel.example>"),
                "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com", "Your reservation", at);
    }

    private static HotelConfirmationRead read(BookingEmailId id, String number, StayTotal total) {
        return new HotelConfirmationRead(id, HotelEmailSender.IHG, "Holiday Inn Lindenfeld - Bayside", "",
                LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11), null, null, number, null, total);
    }
}
