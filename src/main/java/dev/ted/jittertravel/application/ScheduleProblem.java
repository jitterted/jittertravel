package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.GatheringId;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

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
                OutdatedTransferEndpoint {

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

        /**
         * The end that is <em>not</em> home, when exactly one end is — the place a "Home area" fix
         * would add (docs/HomeAreaPlan.md D2). Empty for a hop between two away places, where the
         * fix is the matching-location override instead.
         */
        public Optional<String> awayEndBesideHome() {
            return switch (homeEnd) {
                case FROM -> Optional.of(toCity);
                case TO -> Optional.of(fromCity);
                case NONE -> Optional.empty();
            };
        }
    }

    /**
     * Which end of a {@link MissingTravel} is in the home area, decided by the timeline that found
     * the gap — the only place that knows the added places (Q7 of docs/HomeAreaPlan.md). Never both:
     * two home ends are one place for travel, so no gap is raised between them.
     */
    enum HomeEnd { NONE, FROM, TO }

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
}
