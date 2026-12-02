package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.*;
import dev.ted.jittertravel.infrastructure.StoredEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class BookedHotelsProjectorTest {

    private static final ZoneId ZONE = ZoneId.of("America/Chicago");
    private static final LocalDateTime CHECK_IN = LocalDateTime.of(2026, 6, 14, 15, 0);
    private static final LocalDateTime CHECK_OUT = LocalDateTime.of(2026, 6, 15, 11, 0);
    // ALL ignores now, so any instant works for those cases.
    private static final Instant NOW = Instant.parse("2020-01-01T00:00:00Z");

    @Test
    void hotelBookedAddsEntryWithTentativeStatus() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked event = sampleHotelBooked(BookingIntent.TENTATIVE);

        projector.handle(Stream.of(stored(event)));

        List<BookedHotelView> views = projector.views(TimeView.ALL, NOW);
        assertThat(views).hasSize(1);
        BookedHotelView view = views.getFirst();
        assertThat(view.hotelBookingId()).isEqualTo(event.hotelBookingId());
        assertThat(view.hotelName()).isEqualTo("Grand Hotel");
        assertThat(view.city()).isEqualTo("Springfield");
        assertThat(view.qualifier()).isEqualTo("IL");
        assertThat(view.checkIn().localDateTime()).isEqualTo(CHECK_IN);
        assertThat(view.checkOut().localDateTime()).isEqualTo(CHECK_OUT);
        assertThat(view.status()).isEqualTo(BookingIntent.TENTATIVE);
    }

    @Test
    void aLinkedEmailsTotalIsOnTheStayAndSurvivesAChange() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked booked = sampleHotelBooked(BookingIntent.FINAL);
        BookingEmailId email = BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        StayTotal total = new StayTotal(new BigDecimal("334.92"), "USD");

        projector.handle(Stream.of(
                stored(booked),
                stored(new HotelConfirmationRead(email, HotelEmailSender.IHG, "Grand Hotel", "", CHECK_IN.toLocalDate(),
                        CHECK_OUT.toLocalDate(), null, null, "61234567", null, total)),
                stored(new BookingEmailLinked(email, booked.hotelBookingId(), NOW)),
                stored(new HotelChanged(booked.hotelBookingId(), "Grand Hotel Renamed", booked.address(),
                        booked.checkIn(), booked.checkOut(), BookingIntent.FINAL, "", null))));

        assertThat(projector.views(TimeView.ALL, NOW))
                .singleElement()
                .extracting(BookedHotelView::total)
                .as("From the linked email, still there after the stay was changed")
                .isEqualTo(total);
    }

    @Test
    void aStayWithNoLinkedEmailHasNoTotal() {
        BookedHotelsProjector projector = new BookedHotelsProjector();

        projector.handle(Stream.of(stored(sampleHotelBooked(BookingIntent.FINAL))));

        assertThat(projector.views(TimeView.ALL, NOW))
                .singleElement()
                .extracting(BookedHotelView::total)
                .isNull();
    }

    @Test
    void hotelBookedAsFinalKeepsFinalStatus() {
        BookedHotelsProjector projector = new BookedHotelsProjector();

        projector.handle(Stream.of(stored(sampleHotelBooked(BookingIntent.FINAL))));

        assertThat(projector.views(TimeView.ALL, NOW))
                .singleElement()
                .extracting(BookedHotelView::status)
                .isEqualTo(BookingIntent.FINAL);
    }

    @Test
    void futureFilterKeepsInProgressStayButDropsCheckedOutStay() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        LocalDateTime now = LocalDateTime.of(2026, 6, 15, 12, 0);
        // checked in yesterday, checks out tomorrow -> still "upcoming" by checkOut
        HotelBooked inProgress = hotelBooked("Currently Here",
                now.minusDays(1), now.plusDays(1));
        // already checked out -> past
        HotelBooked checkedOut = hotelBooked("Already Left",
                now.minusDays(5), now.minusDays(3));

        projector.handle(Stream.of(stored(inProgress), stored(checkedOut)));

        // Evaluate "now" as the same instant the stays are anchored to (their zone).
        Instant nowInstant = now.atZone(ZONE).toInstant();
        assertThat(projector.views(TimeView.FUTURE, nowInstant))
                .extracting(BookedHotelView::hotelName)
                .containsExactly("Currently Here");
        assertThat(projector.views(TimeView.ALL, nowInstant))
                .extracting(BookedHotelView::hotelName)
                .containsExactlyInAnyOrder("Currently Here", "Already Left");
    }

    @Test
    void futureFilterComparesInstantsSoZoneDecidesPastVsFuture() {
        // The bug: past/future was decided by wall-clock in the server zone, so a stay
        // away from that zone could linger (or vanish) by the offset. Both hotels here
        // share the SAME checkout wall-clock (Jun 23, 8:00 PM) but sit in different zones;
        // against one instant they must resolve differently — Tokyo's checkout instant has
        // already passed, Los Angeles's has not.
        BookedHotelsProjector projector = new BookedHotelsProjector();
        LocalDateTime checkInLocal = LocalDateTime.of(2026, 6, 22, 15, 0);
        LocalDateTime checkOutLocal = LocalDateTime.of(2026, 6, 23, 20, 0);
        HotelBooked tokyo = hotelBookedInZone("Tokyo Stay",
                ZoneId.of("Asia/Tokyo"), checkInLocal, checkOutLocal);       // checkout 11:00Z
        HotelBooked losAngeles = hotelBookedInZone("LA Stay",
                ZoneId.of("America/Los_Angeles"), checkInLocal, checkOutLocal); // checkout 03:00Z next day

        projector.handle(Stream.of(stored(tokyo), stored(losAngeles)));

        Instant now = Instant.parse("2026-06-23T12:00:00Z");
        assertThat(projector.views(TimeView.FUTURE, now))
                .extracting(BookedHotelView::hotelName)
                .containsExactly("LA Stay");
    }

    @Test
    void hotelChangedOverwritesBookingUnderSameId() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBookingId id = HotelBookingId.random();
        HotelBooked booked = new HotelBooked(id, "Grand Hotel",
                new Address("123 Main St", "Springfield", "IL", "62701", "US", null),
                zt(CHECK_IN), zt(CHECK_OUT), BookingIntent.TENTATIVE, null, null);
        HotelChanged changed = new HotelChanged(id, "Seaside Resort",
                new Address("1 Ocean Dr", "Miami", "FL", "33139", "US", null),
                zt(CHECK_IN.plusDays(10)), zt(CHECK_OUT.plusDays(11)), BookingIntent.FINAL, null, null);

        projector.handle(Stream.of(stored(booked), stored(changed)));

        List<BookedHotelView> views = projector.views(TimeView.ALL, NOW);
        assertThat(views)
                .hasSize(1);
        BookedHotelView view = views.getFirst();
        assertThat(view.hotelBookingId())
                .isEqualTo(id);
        assertThat(view.hotelName())
                .isEqualTo("Seaside Resort");
        assertThat(view.city())
                .isEqualTo("Miami");
        assertThat(view.checkIn().localDateTime())
                .isEqualTo(CHECK_IN.plusDays(10));
        assertThat(view.checkOut().localDateTime())
                .isEqualTo(CHECK_OUT.plusDays(11));
        assertThat(view.status())
                .as("the change finalized the booking, so the list must stop saying Tentative")
                .isEqualTo(BookingIntent.FINAL);
    }

    @Test
    void cancellationFlagsTheRowAndCarriesTheReasonInsteadOfRemovingIt() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked booked = sampleHotelBooked(BookingIntent.FINAL);

        projector.handle(Stream.of(stored(booked),
                stored(new HotelBookingCancelled(booked.hotelBookingId(), "Trip called off"))));

        assertThat(projector.views(TimeView.ALL, NOW))
                .singleElement()
                .satisfies(view -> {
                    assertThat(view.cancelled())
                            .as("the tombstone row is flagged, not dropped")
                            .isTrue();
                    assertThat(view.cancellationReason())
                            .isEqualTo("Trip called off");
                    assertThat(view.hotelName())
                            .as("the booking's details survive so the row can still be read")
                            .isEqualTo("Grand Hotel");
                });
    }

    @Test
    void hideLeavesCanceledStaysOutWhileShowKeepsThemAndTheCountSeesThemEitherWay() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked live = hotelBooked("Live Hotel", CHECK_IN, CHECK_OUT);
        HotelBooked canceled = hotelBooked("Canceled Hotel", CHECK_IN.plusDays(2), CHECK_OUT.plusDays(2));

        projector.handle(Stream.of(stored(live), stored(canceled),
                stored(new HotelBookingCancelled(canceled.hotelBookingId(), ""))));

        assertThat(projector.views(TimeView.ALL, CancelledView.HIDE, NOW))
                .as("hidden: only the live stay")
                .extracting(BookedHotelView::hotelName)
                .containsExactly("Live Hotel");
        assertThat(projector.views(TimeView.ALL, CancelledView.SHOW, NOW))
                .as("shown: both, in check-in order")
                .extracting(BookedHotelView::hotelName)
                .containsExactly("Live Hotel", "Canceled Hotel");
        assertThat(projector.cancelledCount(TimeView.ALL, NOW))
                .as("the switch counts the canceled stay even while it is hidden")
                .isEqualTo(1);
    }

    @Test
    void theCanceledCountHonoursTheTimeFilter() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked past = hotelBooked("Past Hotel", CHECK_IN, CHECK_OUT);
        HotelBooked upcoming = hotelBooked("Upcoming Hotel", CHECK_IN.plusDays(30), CHECK_OUT.plusDays(30));
        projector.handle(Stream.of(stored(past), stored(upcoming),
                stored(new HotelBookingCancelled(past.hotelBookingId(), "")),
                stored(new HotelBookingCancelled(upcoming.hotelBookingId(), ""))));
        Instant betweenTheStays = zt(CHECK_OUT.plusDays(1)).utc();

        assertThat(projector.cancelledCount(TimeView.FUTURE, betweenTheStays))
                .as("Upcoming counts only the canceled stay still ahead")
                .isEqualTo(1);
        assertThat(projector.cancelledCount(TimeView.ALL, betweenTheStays))
                .as("All counts both")
                .isEqualTo(2);
    }

    @Test
    void anEnteredMapsLinkIsKeptAndABlankOneIsBuiltFromTheNameAndAddress() {
        BookedHotelsProjector projector = new BookedHotelsProjector();
        HotelBooked entered = new HotelBooked(HotelBookingId.random(), "Hotel Moxy",
                new Address("123 Main St", "Springfield", "IL", "62701", "US", null),
                zt(CHECK_IN), zt(CHECK_OUT), BookingIntent.FINAL,
                "https://maps.app.goo.gl/moxy", null);
        HotelBooked blank = new HotelBooked(HotelBookingId.random(), "Hotel Adlon",
                new Address("Unter den Linden 77", "Berlin", "", "10117", "DE", null),
                zt(CHECK_IN.plusDays(1)), zt(CHECK_OUT.plusDays(1)), BookingIntent.FINAL,
                "", null);

        projector.handle(Stream.of(stored(entered), stored(blank)));

        assertThat(projector.views(TimeView.ALL, NOW))
                .extracting(BookedHotelView::mapsUrl)
                .as("the link Ted pasted, then a search for the hotel at its address")
                .containsExactly(
                        "https://maps.app.goo.gl/moxy",
                        "https://www.google.com/maps/search/Hotel+Adlon+Unter+den+Linden+77+Berlin+Germany");
    }

    @Test
    void cancellingAnUnknownBookingAddsNoRow() {
        BookedHotelsProjector projector = new BookedHotelsProjector();

        projector.handle(Stream.of(
                stored(new HotelBookingCancelled(HotelBookingId.random(), "Never booked"))));

        assertThat(projector.views(TimeView.ALL, NOW))
                .isEmpty();
    }

    private static HotelBooked hotelBooked(String name, LocalDateTime checkIn, LocalDateTime checkOut) {
        return new HotelBooked(
                HotelBookingId.random(),
                name,
                new Address("123 Main St", "Springfield", "IL", "62701", "US", null),
                zt(checkIn),
                zt(checkOut),
                BookingIntent.TENTATIVE,
                null,
                null
        );
    }

    private static HotelBooked hotelBookedInZone(String name, ZoneId zone,
                                                 LocalDateTime checkIn, LocalDateTime checkOut) {
        return new HotelBooked(
                HotelBookingId.random(),
                name,
                new Address("123 Main St", "Springfield", "IL", "62701", "US", null),
                ZonedTimestamp.fromLocal(checkIn, zone),
                ZonedTimestamp.fromLocal(checkOut, zone),
                BookingIntent.TENTATIVE,
                null,
                null
        );
    }

    private static HotelBooked sampleHotelBooked(BookingIntent intent) {
        return new HotelBooked(
                HotelBookingId.random(),
                "Grand Hotel",
                new Address("123 Main St", "Springfield", "IL", "62701", "US", null),
                zt(CHECK_IN),
                zt(CHECK_OUT),
                intent,
                null,
                null
        );
    }

    private static ZonedTimestamp zt(LocalDateTime local) {
        return ZonedTimestamp.fromLocal(local, ZONE);
    }

    private static StoredEvent stored(Event event) {
        return new StoredEvent(1, event.getClass(), UUID.randomUUID(), Instant.now(), event, UUID.randomUUID());
    }
}
