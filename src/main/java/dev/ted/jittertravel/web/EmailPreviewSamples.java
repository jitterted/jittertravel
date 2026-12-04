package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ConferenceNews;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.ItineraryChangeNews.ChangedJourney;
import dev.ted.jittertravel.application.ItineraryChangeNews.JourneyEnds;
import dev.ted.jittertravel.domain.AirportCode;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * The fixed sample flights the email preview is built from (Ted, 2026-10-05): the same example every
 * time, so a preview is repeatable and shows a multi-leg trip even when none is booked. None of it is
 * real. The ids are fixed rather than random because the domain's {@code random()} factories are for
 * tests only.
 */
final class EmailPreviewSamples {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");
    private static final ZoneId CHICAGO = ZoneId.of("America/Chicago");
    private static final ZoneId OTTAWA = ZoneId.of("America/Toronto");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /** A flight booked on its own. */
    List<FlightBooked> singleFlight() {
        return List.of(trip().getFirst());
    }

    /** A four-leg trip, out and back by way of Chicago and Ottawa. */
    List<FlightBooked> trip() {
        return List.of(
                leg(1, "UA2091", "SFO", at(PACIFIC, 18, 6, 10), "ORD", at(CHICAGO, 18, 12, 45)),
                leg(2, "UA3509", "ORD", at(CHICAGO, 18, 14, 0), "YOW", at(OTTAWA, 18, 17, 5)),
                leg(3, "UA3510", "YOW", at(OTTAWA, 25, 9, 0), "ORD", at(CHICAGO, 25, 10, 30)),
                leg(4, "UA2092", "ORD", at(CHICAGO, 25, 13, 0), "SFO", at(PACIFIC, 25, 15, 55)));
    }

    /**
     * The same trip after the airline moved its return: UA3510 out of Ottawa became an earlier
     * UA3508, so the journey home now starts more than 2 hours sooner and family are told (D5).
     */
    List<FlightBooked> changedTrip() {
        List<FlightBooked> trip = trip();
        return List.of(trip.get(0), trip.get(1),
                leg(5, "UA3508", "YOW", at(OTTAWA, 25, 6, 30), "ORD", at(CHICAGO, 25, 7, 55)),
                trip.get(3));
    }

    /** What {@link #changedTrip()} changed: the old return leg, at its old times. */
    List<FlightBooked> changedFrom() {
        return List.of(trip().get(2));
    }

    /**
     * The journey home of {@link #changedTrip()}, as its "What changed" entry: it leaves Ottawa
     * earlier and still lands in San Francisco on time.
     */
    List<ChangedJourney> changedJourneys() {
        List<FlightBooked> trip = trip();
        ZonedTimestamp home = trip.get(3).arrivalDateTime();
        return List.of(new ChangedJourney(
                new JourneyEnds(AirportCode.of("YOW"), trip.get(2).departureDateTime(), AirportCode.of("SFO"), home),
                new JourneyEnds(AirportCode.of("YOW"), changedTrip().get(2).departureDateTime(), AirportCode.of("SFO"), home)));
    }

    /** A conference with every optional line present: a venue, a talk and a link. */
    ConferenceNews conference() {
        // "Germany", not "DE": a stored country is a code now, and the email names it, as
        // CityLabel.qualifier does — the preview shows what is actually sent.
        return new ConferenceNews("SoCraTes 2026", "Seminarzentrum Rückersbach", "Johannesberg", "Germany",
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 24, 9, 0), BERLIN),
                ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 8, 27, 9, 0), BERLIN),
                "https://socrates-conference.de", ConferenceNews.SpeakingLine.TALK_ACCEPTED);
    }

    private FlightBooked leg(int number, String flightNumber, String from, ZonedTimestamp departs,
                             String to, ZonedTimestamp arrives) {
        return new FlightBooked(FlightId.of(new UUID(0L, number)), "United Airlines", flightNumber,
                AirportCode.of(from), departs, AirportCode.of(to), arrives);
    }

    /**
     * The two waiting hotel emails the morning reminder's preview lists, oldest first, as in the
     * wording Ted approved (2026-12-03): one no handler read, one cancellation with its nights.
     * Stand-in names only.
     */
    List<HotelEmailView> waitingHotelEmails() {
        BookingEmailId unread = BookingEmailId.of(UUID.fromString("00000000-0000-0000-0000-00000000e001"));
        BookingEmailId cancellation = BookingEmailId.of(UUID.fromString("00000000-0000-0000-0000-00000000e002"));
        return List.of(
                new HotelEmailView(unread, "IHG", "reservations@example.com", "Your reservation has been cancelled",
                        Instant.parse("2026-11-30T17:00:00Z"), null, null, new HotelEmailView.Waiting()),
                new HotelEmailView(cancellation, "Marriott", "reservations@example.com", "Reservation cancelled",
                        Instant.parse("2026-12-01T17:00:00Z"), null,
                        new HotelCancellationRead(cancellation, HotelEmailSender.MARRIOTT, "Fairfield Westbrook",
                                "", "", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)),
                        new HotelEmailView.Waiting()));
    }

    private ZonedTimestamp at(ZoneId zone, int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 10, day, hour, minute), zone);
    }
}
