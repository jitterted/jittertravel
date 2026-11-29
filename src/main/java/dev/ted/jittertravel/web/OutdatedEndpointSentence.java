package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointDaysMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointPlaceMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The one sentence that says why a ground transfer's endpoint is no longer valid: "Motel One
 * Berlin-Alexanderplatz was canceled", "Flight LH 1234 now arrives 3:00 PM instead of 6:00 PM". The
 * Schedule Problems card, the problem-calendar band (and so the banner on a fix page, which reads the
 * band), and the itinerary strip all say it in these words, so they cannot disagree. Every wording is
 * the approved mockup's ({@code docs/mockups/StaleGroundTransfer.html}, M3, M6 and M7).
 * <p>
 * It starts with the thing that changed, by the name the itinerary shows for it; a flight or train
 * says "Flight" or "Train" first, because "LH 1234 was canceled" alone does not say what LH 1234 is.
 * Times and days are the endpoint's own, read in its own zone. No full stop: the card uses it as a
 * title, and the strip adds its own.
 */
final class OutdatedEndpointSentence {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private OutdatedEndpointSentence() {
    }

    static String of(OutdatedTransferEndpoint outdated) {
        String thing = thing(outdated);
        return switch (outdated.reason()) {
            case EndpointGone gone -> thing + switch (gone.how()) {
                case CANCELLED -> " was canceled";
                case REBOOKED -> " was rebooked onto other flights";
                // A decline is Ted's doing and a rejection's drop is derived, so not "canceled".
                case NO_LONGER_ON_THE_SCHEDULE -> " is no longer on the schedule";
            };
            case EndpointDaysMoved days -> thing + daysMoved(outdated, days);
            case EndpointTimeMoved time -> thing + timeMoved(outdated, time);
            case EndpointPlaceMoved place -> placeMoved(thing, place);
        };
    }

    /**
     * The line under the end on the Change form (mockup {@code ChangeGroundTransfer.html} C): the
     * sentence above, turned to sit under the end it belongs to. A gone end starts empty, so it says
     * what was there; a moved end stays selected, so the select already names it and the line says
     * only what is new. A full stop, because it is a line of prose and not a title.
     */
    static String underTheEnd(OutdatedTransferEndpoint outdated) {
        return switch (outdated.reason()) {
            case EndpointGone gone -> "Was " + thing(outdated) + ", which " + switch (gone.how()) {
                case CANCELLED -> "was canceled.";
                case REBOOKED -> "was rebooked onto other flights.";
                case NO_LONGER_ON_THE_SCHEDULE -> "is no longer on the schedule.";
            };
            case EndpointDaysMoved days -> capitalized(daysMoved(outdated, days));
            case EndpointTimeMoved time -> capitalized(timeMoved(outdated, time));
            case EndpointPlaceMoved place -> "Was " + place.wasVenue() + ". Save to go to the new venue.";
        };
    }

    /**
     * The green line where the card was, after Still fine (mockup M7): "Kept BER → Leonardo Hotel
     * Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM." It names the ride
     * and what it was kept with, so a tap on the wrong card is noticed at once. Only for a time
     * moved on the same day, the one move Still fine accepts (D2d).
     */
    static String kept(OutdatedTransferEndpoint outdated) {
        if (!(outdated.reason() instanceof EndpointTimeMoved time) || !time.move().canBeKeptAsItIs()) {
            throw new IllegalArgumentException("Only a same-day move can be kept: " + outdated.reason());
        }
        // verb(...) in its -ing form: "with Flight LH 1234 arriving 3:00 PM".
        String participle = switch (outdated.kind()) {
            case FLIGHT_ARRIVAL, TRAIN_ARRIVAL -> "arriving";
            case FLIGHT_DEPARTURE, TRAIN_DEPARTURE -> "leaving";
            case GATHERING, CONFERENCE, PRIVATE_EVENT ->
                    outdated.side() == TransferSide.DESTINATION ? "starting" : "ending";
            case NONE, HOTEL -> throw new IllegalArgumentException("No time to keep: " + outdated.kind());
        };
        return "Kept " + outdated.route() + ", " + day(outdated.departsAt()) + ", " + time(outdated.departsAt())
               + ", with " + thing(outdated) + " " + participle + " " + time(time.now()) + ".";
    }

    /** " now checks out Sun, Nov 22" becomes "Now checks out Sun, Nov 22." */
    private static String capitalized(String predicate) {
        String trimmed = predicate.strip();
        return Character.toUpperCase(trimmed.charAt(0)) + trimmed.substring(1) + ".";
    }

    private static String thing(OutdatedTransferEndpoint outdated) {
        return switch (outdated.kind()) {
            case FLIGHT_ARRIVAL, FLIGHT_DEPARTURE -> "Flight " + outdated.endpointName();
            case TRAIN_ARRIVAL, TRAIN_DEPARTURE -> "Train " + outdated.endpointName();
            case NONE, HOTEL, GATHERING, CONFERENCE, PRIVATE_EVENT -> outdated.endpointName();
        };
    }

    /** The end that moved, with its new date: whichever side of the ride's day it now misses. */
    private static String daysMoved(OutdatedTransferEndpoint outdated, EndpointDaysMoved days) {
        LocalDate rideDay = outdated.departsAt().atEntryZone().toLocalDate();
        return switch (outdated.kind()) {
            case HOTEL -> rideDay.isBefore(days.firstDay())
                    ? " now checks in " + days.firstDay().format(DAY)
                    : " now checks out " + days.lastDay().format(DAY);
            case CONFERENCE -> " now runs " + ContextBand.dayRange(days.firstDay(), days.lastDay());
            case GATHERING, PRIVATE_EVENT -> " now starts " + days.firstDay().format(DAY);
            case NONE, FLIGHT_ARRIVAL, FLIGHT_DEPARTURE, TRAIN_ARRIVAL, TRAIN_DEPARTURE ->
                    throw new IllegalArgumentException("Not held to its days: " + outdated.kind());
        };
    }

    private static String timeMoved(OutdatedTransferEndpoint outdated, EndpointTimeMoved time) {
        String verb = verb(outdated);
        return switch (time.move()) {
            case NO_LONGER_FITS_THE_RIDE -> switch (outdated.kind()) {
                case FLIGHT_ARRIVAL, TRAIN_ARRIVAL -> " now arrives " + time(time.now()) + ", after this transfer leaves";
                case FLIGHT_DEPARTURE, TRAIN_DEPARTURE -> " now leaves " + time(time.now()) + ", before this transfer gets there";
                case NONE, HOTEL, GATHERING, CONFERENCE, PRIVATE_EVENT ->
                        throw new IllegalArgumentException("Only a leg can be on the wrong side: " + outdated.kind());
            };
            case MOVED_THE_SAME_DAY -> " now " + verb + " " + time(time.now()) + " instead of " + time(time.asPlanned());
            case MOVED_TO_ANOTHER_DAY -> " now " + verb + " " + day(time.now()) + ", " + time(time.now())
                                         + " instead of " + day(time.asPlanned());
            case WITHIN_TWO_HOURS -> throw new IllegalArgumentException("Not a move worth reporting");
        };
    }

    /** What the moment is: a leg arrives or leaves; an event starts (ridden to) or ends (ridden from). */
    private static String verb(OutdatedTransferEndpoint outdated) {
        return switch (outdated.kind()) {
            case FLIGHT_ARRIVAL, TRAIN_ARRIVAL -> "arrives";
            case FLIGHT_DEPARTURE, TRAIN_DEPARTURE -> "leaves";
            case GATHERING, CONFERENCE, PRIVATE_EVENT -> outdated.side() == TransferSide.DESTINATION ? "starts" : "ends";
            case NONE, HOTEL -> throw new IllegalArgumentException("No time to move: " + outdated.kind());
        };
    }

    /**
     * M6: a new venue name says where it is now; the same name at a new street or city says the
     * address, because "is now at Darmstadtium" would read as no change at all.
     */
    private static String placeMoved(String thing, EndpointPlaceMoved place) {
        if (!place.wasVenue().trim().equalsIgnoreCase(place.nowVenue().trim())) {
            return thing + " is now at " + place.nowVenue();
        }
        boolean streetMoved = !place.wasAddress().street().trim()
                .equalsIgnoreCase(place.nowAddress().street().trim());
        return place.wasVenue() + "’s address is now "
               + (streetMoved ? place.nowAddress().street() : place.nowAddress().city());
    }

    /** "Fri, Nov 20, 7:30 PM → 8:15 PM": the ride's day and times, in its own zone. */
    static String rideWhen(OutdatedTransferEndpoint outdated) {
        return day(outdated.departsAt()) + ", " + time(outdated.departsAt()) + " → " + time(outdated.arrivesAt());
    }

    private static String time(ZonedTimestamp moment) {
        return moment.localDateTime().format(TIME);
    }

    private static String day(ZonedTimestamp moment) {
        return moment.localDateTime().format(DAY);
    }
}
