package dev.ted.jittertravel.domain;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The rules a ride must meet against its own ends, shared by {@link PlanGroundTransferCommand} and
 * {@link ChangeGroundTransferCommand}: a change is held to exactly what planning is (mockup
 * {@code ChangeGroundTransfer.html} E), so the rules have one home rather than two copies to drift.
 * <p>
 * Every rule here needs nothing beyond the form's own values, so each command calls it from its
 * compact constructor and a refusal never reaches the command log (Ted, 2026-10-22;
 * {@code docs/archived/ValidateBeforeTheWalPlan.md}).
 * <p>
 * No future-date check (D6): a transfer is normally entered mid-trip, for a day that has already
 * started or even already passed, to close a gap the trip has already raised. The rules constrain
 * the date <em>relative to the endpoints</em>, never relative to now.
 */
final class GroundTransferFit {

    /** The most the two endpoints' windows may be apart — an overnight hop is still one hop. */
    private static final Duration ENDPOINTS_APART_AT_MOST = Duration.ofHours(24);

    private GroundTransferFit() {
    }

    /**
     * The time range first, then each end on its own, so a hotel or event whose days miss the ride
     * is reported under that end rather than as the date fitting neither place: picking the right
     * end is the fix. Then the date against both ends together.
     *
     * @param originWindow      when the origin is "there", or {@code null} when it has none
     * @param destinationWindow the destination's window, or {@code null}
     */
    static void require(ZonedTimestamp departsAt, ZonedTimestamp arrivesAt,
                        EndpointSource originSource, TransferEndpointWindow originWindow,
                        EndpointSource destinationSource, TransferEndpointWindow destinationWindow) {
        if (departsAt == null || arrivesAt == null || !arrivesAt.utc().isAfter(departsAt.utc())) {
            throw new InvalidGroundTransferTimeRange("Arrival time must be after departure time");
        }
        requireEachEndToFit(departsAt, arrivesAt,
                originSource, originWindow, destinationSource, destinationWindow);
        requireDateToFitTheEndpoints(departsAt, originWindow, destinationWindow);
    }

    /**
     * D5 (Ted, 2026-11-17): a hop from a flight or train cannot leave before it lands, and a hop to
     * one cannot arrive after it leaves — "otherwise I might accidentally put in the wrong time for
     * the transfer and that's what I see in my calendar." Strict, with no margin: leaving exactly as
     * the leg lands is allowed. Hotels and events keep the day check alone. The message names the
     * kind of leg rather than the leg, so it stays one line under a third-width field.
     * <p>
     * And a hotel or event end must have the ride's day among its own days
     * ({@link EndpointSource#excludesDay}, Ted, 2026-11-27): a ride the day before a conference
     * goes to the hotel at the venue, not to the conference.
     * <p>
     * Both ends are checked and every problem is reported together, origin first.
     */
    private static void requireEachEndToFit(ZonedTimestamp departsAt, ZonedTimestamp arrivesAt,
                                            EndpointSource originSource,
                                            TransferEndpointWindow originWindow,
                                            EndpointSource destinationSource,
                                            TransferEndpointWindow destinationWindow) {
        LocalDate rideDay = departsAt.atEntryZone().toLocalDate();
        List<RideOutsideEndpointDays> daysOutside = new ArrayList<>();
        if (originSource.excludesDay(originWindow, rideDay)) {
            daysOutside.add(outside(TransferSide.ORIGIN, originSource, originWindow));
        }
        if (destinationSource.excludesDay(destinationWindow, rideDay)) {
            daysOutside.add(outside(TransferSide.DESTINATION, destinationSource, destinationWindow));
        }
        List<LegContradiction> contradictions = new ArrayList<>();
        if (originSource.isContradictedBy(originSource.momentFor(TransferSide.ORIGIN, originWindow),
                                          departsAt, arrivesAt)) {
            contradictions.add(new LegContradiction(TransferSide.ORIGIN, contradiction(originSource)));
        }
        if (destinationSource.isContradictedBy(
                destinationSource.momentFor(TransferSide.DESTINATION, destinationWindow),
                departsAt, arrivesAt)) {
            contradictions.add(new LegContradiction(TransferSide.DESTINATION, contradiction(destinationSource)));
        }
        if (!contradictions.isEmpty() || !daysOutside.isEmpty()) {
            throw new TransferDoesNotFitItsEnds(contradictions, daysOutside);
        }
    }

    /** Capitalized as Ted wrote it, so the kind reads as the label of the thing picked. */
    private static String contradiction(EndpointSource source) {
        return switch (source.kind()) {
            case FLIGHT_ARRIVAL -> "Leaves before Flight arrives";
            case TRAIN_ARRIVAL -> "Leaves before Train arrives";
            case FLIGHT_DEPARTURE -> "Arrives after Flight departs";
            case TRAIN_DEPARTURE -> "Arrives after Train departs";
            case NONE, HOTEL, GATHERING, CONFERENCE, PRIVATE_EVENT ->
                    throw new IllegalArgumentException("Not a flight or train: " + source.kind());
        };
    }

    /** The end's days in its own zone, which is how the form will say them. */
    private static RideOutsideEndpointDays outside(TransferSide side, EndpointSource source,
                                                   TransferEndpointWindow window) {
        return new RideOutsideEndpointDays(side, source.kind(),
                window.start().atEntryZone().toLocalDate(), window.end().atEntryZone().toLocalDate());
    }

    /**
     * Both halves apply only to the windows that are known: with two, they must be no more than a
     * day apart (overlapping counts as zero apart); with at least one, the typed date must be one
     * of that window's days in its own zone. A stay is a window, check-in through check-out, so a
     * mid-stay ride to a gathering is accepted (Ted, 2026-10-06).
     */
    private static void requireDateToFitTheEndpoints(ZonedTimestamp departsAt,
                                                     TransferEndpointWindow originWindow,
                                                     TransferEndpointWindow destinationWindow) {
        var known = Stream.of(originWindow, destinationWindow)
                .filter(Objects::nonNull)
                .toList();
        if (known.size() == 2
            && known.get(0).gapTo(known.get(1)).compareTo(ENDPOINTS_APART_AT_MOST) > 0) {
            throw new InvalidGroundTransferDate("Date must be within a day of both places");
        }
        var typedDate = departsAt.atEntryZone().toLocalDate();
        if (!known.isEmpty() && known.stream().noneMatch(window -> window.coversDay(typedDate))) {
            throw new InvalidGroundTransferDate("Date must be within a day of both places");
        }
    }
}
