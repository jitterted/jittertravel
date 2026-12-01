package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ReferencingTransfer;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The amber line on a cancel page that says which ground transfers the cancel leaves behind
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}, M2, and M6 on Change Gathering): "1 ground
 * transfer goes to this hotel", a line per ride, then what happens to them. A consequence, as a
 * recording page should show, and amber because the rides can be fixed afterwards. It neither blocks
 * nor changes the action.
 * <p>
 * Every page that records something able to make a ride's end outdated shows it (Ted, 2026-11-30):
 * the cancel pages, and the change pages whose events {@code ScheduleGapProjector} checks an end
 * against. A change page's closing says what would make the ride listed, since a change may not.
 * <p>
 * The title says which way the rides go (D2i, Ted 2026-11-30): "goes to" a place, "leaves from" it,
 * "go to or from" it when both; a flight or train is "met", since a ride goes to the airport, not to
 * the flight. The list under it names each route, so the title needs no more than that.
 * <p>
 * Read by {@code fragments/transfers-left-behind.html} as {@code ${transfersLeftBehind}}; a
 * controller adds it only when there is at least one ride, so a page with none renders as before.
 */
public record TransfersLeftBehind(String title, List<String> rides, String closing) {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.ENGLISH);

    /**
     * What is being cancelled or changed, as the title names it. A cancel always leaves the rides
     * behind; a change only might, so a change page's constant carries the condition its closing
     * sentence opens with, for one ride and for several.
     */
    enum Thing {
        HOTEL("this hotel", false),
        FLIGHT("this flight", true),
        FLIGHTS("these flights", true),
        TRAIN("this train", true),
        PRIVATE_EVENT("this event", false),
        CONFERENCE("this conference", false),
        /** Change Gathering (M6): nothing is cancelled, the venue may move. */
        VENUE("this venue", false, "the venue changes", "the venue changes"),
        /** Change Hotel: only the days count, since a ride is held to a hotel's days, never its times. */
        HOTEL_DATES("this hotel", false, "the new dates no longer match", "the new dates no longer match"),
        FLIGHT_TIMES("this flight", true, "the new times no longer match", "the new times no longer match"),
        TRAIN_TIMES("this train", true, "the new times no longer match", "the new times no longer match"),
        /** Change Flight Itinerary: a rebooking replaces legs, and a replaced leg is gone. */
        REBOOKED_FLIGHTS("these flights", true,
                "the rebooking replaces the flight it meets", "the rebooking replaces a flight they meet"),
        CONFERENCE_DATES("this conference", false, "the new dates no longer match", "the new dates no longer match"),
        /** Record Talk, where acceptance is the way in: a rejection or a withdrawal drops the conference. */
        TALK_REJECTED_OR_WITHDRAWN("this conference", false,
                "the talk was rejected or withdrawn", "the talk was rejected or withdrawn");

        private final String noun;
        private final boolean met;
        private final String conditionForOne;
        private final String conditionForSeveral;

        Thing(String noun, boolean met) {
            this(noun, met, null, null);
        }

        Thing(String noun, boolean met, String conditionForOne, String conditionForSeveral) {
            this.noun = noun;
            this.met = met;
            this.conditionForOne = conditionForOne;
            this.conditionForSeveral = conditionForSeveral;
        }

        private boolean isACancel() {
            return conditionForOne == null;
        }
    }

    public TransfersLeftBehind {
        rides = List.copyOf(rides);
    }

    /** Null for no rides, so the page's {@code th:if} leaves nothing behind. */
    static TransfersLeftBehind of(List<ReferencingTransfer> referencing, Thing thing) {
        if (referencing.isEmpty()) {
            return null;
        }
        boolean one = referencing.size() == 1;
        String title = (one ? "1 ground transfer " : referencing.size() + " ground transfers ")
                       + verb(referencing, thing, one) + " " + thing.noun;
        List<String> rides = referencing.stream()
                .map(ride -> ride.route() + ", " + when(ride.departsAt()))
                .toList();
        String them = one ? "it" : "them";
        String listed = "Schedule Problems will list " + them + " until you change or cancel " + them + ".";
        String closing = thing.isACancel()
                ? (one ? "It stays" : "They stay") + " planned. " + listed
                : "If " + (one ? thing.conditionForOne : thing.conditionForSeveral) + ", " + listed;
        return new TransfersLeftBehind(title, rides, closing);
    }

    private static String verb(List<ReferencingTransfer> referencing, Thing thing, boolean one) {
        if (thing.met) {
            return one ? "meets" : "meet";
        }
        boolean anyTo = referencing.stream().anyMatch(ride -> ride.sides().contains(TransferSide.DESTINATION));
        boolean anyFrom = referencing.stream().anyMatch(ride -> ride.sides().contains(TransferSide.ORIGIN));
        if (anyTo && anyFrom) {
            return one ? "goes to or from" : "go to or from";
        }
        if (anyFrom) {
            return one ? "leaves from" : "leave from";
        }
        return one ? "goes to" : "go to";
    }

    /** "Fri, Nov 20, 4:00 PM": the ride's own day and departure, in its own zone. */
    private static String when(ZonedTimestamp departsAt) {
        return departsAt.localDateTime().format(WHEN);
    }
}
