package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * A detected gap or clash in the schedule. It is {@link TemporalView} so a read can drop the
 * problems that are already in the past — an unbookable gap or an unresolvable clash that has
 * already happened is not actionable. {@link #relevantUntil()} is the instant after which the
 * problem is moot: the close of the window in which you could still have done something about it.
 */
public sealed interface ScheduleProblem extends TemporalView
        permits ScheduleProblem.MissingTravel, ScheduleProblem.MissingHotel,
                ScheduleProblem.DuplicateHotel, ScheduleProblem.OverlappingTravel,
                ScheduleProblem.SchedulingConflict, ScheduleProblem.DifferentCityConflict,
                OutdatedTransferEndpoint, ScheduleProblem.CancelledByEmail, ScheduleProblem.EmailWaiting {

    /**
     * "Anywhere on Earth" (UTC-12) — the westmost civil offset. Day-granularity problems
     * ({@link MissingHotel}, {@link DifferentCityConflict}) carry a bare {@link LocalDate} with no
     * zone, so their {@link #relevantUntil()} has to pick one. Anchoring the boundary here means the
     * problem stays surfaced until that date has passed <em>everywhere the owner could be</em> —
     * at home in SFO or on the road anywhere on the planet. These reports are the owner's safety
     * net (a missing bed for tonight is unrecoverable; a row that lingers a few extra hours is a
     * papercut), so the boundary errs west on purpose.
     * <p>
     * Relative to anchoring at UTC, this only ever pushes the boundary <em>later</em> (by up to
     * 12h), never earlier: it cannot drop a problem sooner than a UTC anchor would, so it cannot
     * hide an actionable one. The only cost is a moot problem lingering a little longer.
     */
    ZoneOffset ANYWHERE_ON_EARTH = ZoneOffset.ofHours(-12);

    /**
     * The two endpoints are in different cities and therefore usually different zones, so they are
     * {@link ZonedTimestamp}s: the gap between them is only meaningful as a comparison of instants.
     * Renderers show {@code localDateTime()} — the wall-clock at each end.
     * <p>
     * Each end also carries the country (an ISO code) of the event that put it there, so a fix
     * link can prefill it alongside the city. It is <em>not</em> a detection input — cities are
     * compared, countries are only carried — and it is {@code ""} where nothing supplied one: the
     * configured home, which is a city name and nothing more.
     */
    record MissingTravel(
            String fromCity,
            String fromCountry,
            ZonedTimestamp arrivedAt,
            String toCity,
            String toCountry,
            ZonedTimestamp nextDepartureAt,
            HomeEnd homeEnd
    ) implements ScheduleProblem {
        // The window to insert the missing leg closes when the next leg departs.
        @Override
        public Instant relevantUntil() {
            return nextDepartureAt.utc();
        }
    }

    /**
     * Which end of a {@link MissingTravel} is home, decided by the timeline that found the gap — the
     * only place that knows the home area. A home end is titled "Home" on the problem displays
     * while its city stays in the record for the booking links (docs/HomeAreaPlan.md Q12). Never
     * both: two home ends are one place for travel, so no gap is raised between them.
     */
    public enum HomeEnd { NONE, FROM, TO }

    /**
     * {@code country} is carried for the fix link's prefill, as on {@link MissingTravel}: the
     * country of whatever placed Ted in {@code city} on the first uncovered night.
     */
    record MissingHotel(
            String city,
            String country,
            LocalDate checkIn,
            LocalDate checkOut,
            String conferenceName
    ) implements ScheduleProblem {
        // No zone survives the night-bucketing, so checkout is read at start-of-day Anywhere on
        // Earth (see ANYWHERE_ON_EARTH). The last night of the stay is checkOut-1 -> checkOut, so
        // it is over once checkout morning has arrived; anchoring at UTC-12 keeps the problem live
        // until that morning has arrived even at the westmost point on Earth — never dropping it
        // while the owner, wherever they are, still has that last night ahead of them.
        @Override
        public Instant relevantUntil() {
            return checkOut.atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
        }
    }

    /**
     * Two or more stays covering the same night — Ted can only sleep in one of them, and the other
     * is usually still being paid for. Cities may differ: two rooms in one city and two rooms in
     * two cities are the same mistake, and the second is worse.
     * <p>
     * Each side carries its {@link BookingIntent}, which is <em>not</em> a detection input — a
     * tentative reservation is a reservation until it is cancelled, so it both covers its nights
     * and duplicates. The intent rides along because it is what tells Ted which of the two to
     * cancel.
     */
    record DuplicateHotel(
            LocalDate firstNight,
            LocalDate lastNight,
            List<DuplicateStay> stays
    ) implements ScheduleProblem {
        public DuplicateHotel {
            stays = List.copyOf(stays);
        }

        /** The nights covered twice run {@code firstNight} through {@code lastNight} inclusive. */
        public LocalDate checkOut() {
            return lastNight.plusDays(1);
        }

        // Moot once the last doubly-booked night is behind us, read at Anywhere on Earth for the
        // same reason MissingHotel is: no zone survives the night bucketing.
        @Override
        public Instant relevantUntil() {
            return checkOut().atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
        }
    }

    record DuplicateStay(
            HotelBookingId bookingId,
            String hotelName,
            String city,
            BookingIntent bookingIntent
    ) {}

    /**
     * Two gatherings whose instants overlap. Each side carries its <em>own</em>
     * {@link ZonedTimestamp}s and city: overlapping gatherings in different zones can fall on
     * different local dates (a San Francisco evening and a Tokyo morning), so there is no single
     * date to report — showing one gathering's date beside the other's times reads as wrong
     * exactly when the instant-based detection has done its job.
     */
    record SchedulingConflict(
            ConflictingGathering first,
            ConflictingGathering second
    ) implements ScheduleProblem {
        // The clash matters until both gatherings have ended.
        @Override
        public Instant relevantUntil() {
            Instant firstEnd = first.endsAt().utc();
            Instant secondEnd = second.endsAt().utc();
            return firstEnd.isAfter(secondEnd) ? firstEnd : secondEnd;
        }
    }

    record ConflictingGathering(
            String name,
            String city,
            ZonedTimestamp startsAt,
            ZonedTimestamp endsAt
    ) {}

    /**
     * Two booked legs whose times overlap — he can only be on one of them. The paired opposite of
     * {@link MissingTravel}: one reports a journey nothing carries him through, this one reports two
     * journeys carrying him at once.
     * <p>
     * <strong>Not "DuplicateTravel".</strong> The two legs need not be duplicates: Hamburg→Berlin
     * overlapping Hamburg→Munich is the same impossibility, and so is a flight overlapping a train.
     * The kinds are deliberately not part of the question.
     * <p>
     * Each side carries its <em>own</em> {@link ZonedTimestamp}s and cities, for the reason
     * {@link SchedulingConflict} does: two overlapping legs in different zones fall on different
     * local dates, so showing one side's date beside the other's times reads as wrong exactly when
     * the instant-based detection has done its job.
     */
    record OverlappingTravel(
            OverlappingLeg first,
            OverlappingLeg second
    ) implements ScheduleProblem {
        // Both legs are over before the clash stops mattering — the same reasoning as a
        // SchedulingConflict, whose two gatherings must both have ended.
        @Override
        public Instant relevantUntil() {
            Instant firstEnd = first.arrival().utc();
            Instant secondEnd = second.arrival().utc();
            return firstEnd.isAfter(secondEnd) ? firstEnd : secondEnd;
        }
    }

    /**
     * One side of an {@link OverlappingTravel}. Its own record rather than the timeline's
     * {@code Movement}, exactly as {@link DuplicateStay} is its own rather than the timeline's
     * {@code Stay}: a read model carries what the view needs, never the detector's working type.
     * <p>
     * {@link TravelLeg} is what makes the row actionable — it names the leg, and it says where to
     * go to deal with it.
     */
    record OverlappingLeg(
            TravelLeg leg,
            String fromCity,
            String toCity,
            ZonedTimestamp departure,
            ZonedTimestamp arrival
    ) {}

    record DifferentCityConflict(
            String gatheringName,
            String gatheringCity,
            String conferenceName,
            String conferenceCity,
            LocalDate date,
            GatheringId gatheringId,
            ConferenceId conferenceId
    ) implements ScheduleProblem {
        // Only the conflict date is carried; keep it through the end of that day, read at
        // Anywhere on Earth (see ANYWHERE_ON_EARTH) — start of the next day at UTC-12, so the
        // conflict stays live until its own date has ended everywhere the owner could be.
        @Override
        public Instant relevantUntil() {
            return date.plusDays(1).atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
        }
    }

    /**
     * A hotel emailed that a stay is cancelled, and the app still has it booked
     * ({@code docs/BookingEmailReconciliationPlan.md} D8). Raised only when the cancellation found
     * the stay <em>by its confirmation number</em>, never for a stay it only shares nights with
     * (Ted, 2026-12-02): a guess is the Hotel Emails row's to offer, not a problem to report. An
     * email Ted dismissed raises nothing; he has said it is about no stay.
     * <p>
     * {@code receivedAt} is the email's arrival instant shown in the stay's own check-in zone: a
     * problem has no viewer, and the day only says which email.
     */
    record CancelledByEmail(
            HotelBookingId hotelBookingId,
            String hotelName,
            String city,
            LocalDate checkIn,
            LocalDate checkOut,
            BookingEmailId bookingEmailId,
            HotelEmailSender sender,
            ZonedTimestamp receivedAt,
            String confirmationNumber
    ) implements ScheduleProblem {
        // Moot once the stay is over, read at Anywhere on Earth as MissingHotel is.
        @Override
        public Instant relevantUntil() {
            return checkOut.atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
        }
    }

    /**
     * A forwarded hotel email Ted has not yet matched with a stay, recorded as new or dismissed
     * ({@code docs/BookingEmailReconciliationPlan.md} D7, decided 2026-12-02, mockup
     * {@code docs/mockups/UnhandledEmailProblem.html}). Raised the moment it arrives; the delay
     * belongs to the reminder email, not to this. A cancellation that already raises
     * {@link CancelledByEmail} raises nothing here: D8 wins, so an email shows once.
     * <p>
     * {@code receivedAt} is shown in the app's configured home zone, the viewer's usual one: a
     * problem has no viewer, and the day only says which email.
     */
    record EmailWaiting(
            BookingEmailId bookingEmailId,
            ZonedTimestamp receivedAt,
            Reading reading
    ) implements ScheduleProblem {

        /** What a handler read from the email, which decides its words and its fixes. */
        public sealed interface Reading permits Confirmation, Cancellation, NotRecognized {
        }

        /** Dates are the hotel's own, as the email wrote them. */
        public record Confirmation(HotelEmailSender sender, String hotelName, LocalDate checkIn,
                                   LocalDate checkOut) implements Reading {
        }

        /** {@code names} is the stay the Hotel Emails row would act on, by the same rule. */
        public record Cancellation(HotelEmailSender sender, String hotelName, LocalDate checkIn,
                                   LocalDate checkOut, NamedStay names) implements Reading {
        }

        /** No handler read it, so all there is to go on is its envelope. */
        public record NotRecognized(String subject, String senderName, String senderAddress) implements Reading {
        }

        /**
         * Which stay a waiting cancellation names, as {@code CancellationMatch} finds it: the same
         * four states the Hotel Emails row's first slot acts on.
         */
        public sealed interface NamedStay permits NoStay, OneBooked, OneCancelled, SeveralStays {
        }

        public record NoStay() implements NamedStay {
        }

        /** Found by its nights alone; by its number, a booked stay is {@link CancelledByEmail}. */
        public record OneBooked(HotelBookingId hotelBookingId) implements NamedStay {
        }

        public record OneCancelled(HotelBookingId hotelBookingId) implements NamedStay {
        }

        public record SeveralStays(int count) implements NamedStay {
        }

        /** The check-in, or the day it arrived when no handler read any dates. */
        public LocalDate firstDay() {
            return switch (reading) {
                case Confirmation confirmation -> confirmation.checkIn();
                case Cancellation cancellation -> cancellation.checkIn();
                case NotRecognized ignored -> receivedAt.localDateTime().toLocalDate();
            };
        }

        /**
         * Dropped once the stay it is about has checked out (Ted, 2026-12-02), read at Anywhere on
         * Earth as every stay's problem is. An email with no dates has no end: it stays until Ted
         * deals with it.
         */
        @Override
        public Instant relevantUntil() {
            return switch (reading) {
                case Confirmation confirmation -> confirmation.checkOut().atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
                case Cancellation cancellation -> cancellation.checkOut().atStartOfDay(ANYWHERE_ON_EARTH).toInstant();
                case NotRecognized ignored -> Instant.MAX;
            };
        }
    }
}
