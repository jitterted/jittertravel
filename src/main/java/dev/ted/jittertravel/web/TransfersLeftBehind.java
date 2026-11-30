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
 * The title says which way the rides go (D2i, Ted 2026-11-30): "goes to" a place, "leaves from" it,
 * "go to or from" it when both; a flight or train is "met", since a ride goes to the airport, not to
 * the flight. The list under it names each route, so the title needs no more than that.
 * <p>
 * Read by {@code fragments/transfers-left-behind.html} as {@code ${transfersLeftBehind}}; a
 * controller adds it only when there is at least one ride, so a page with none renders as before.
 */
public record TransfersLeftBehind(String title, List<String> rides, String closing) {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.ENGLISH);

    /** What is being cancelled or moved, as the title names it. */
    enum Thing {
        HOTEL("this hotel", false),
        FLIGHT("this flight", true),
        FLIGHTS("these flights", true),
        TRAIN("this train", true),
        PRIVATE_EVENT("this event", false),
        CONFERENCE("this conference", false),
        /** Change Gathering (M6): nothing is cancelled, the venue may move. */
        VENUE("this venue", false);

        private final String noun;
        private final boolean met;

        Thing(String noun, boolean met) {
            this.noun = noun;
            this.met = met;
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
        String closing = thing == Thing.VENUE
                ? "If the venue changes, Schedule Problems will list " + them + " until you change or cancel " + them + "."
                : (one ? "It stays" : "They stay") + " planned. Schedule Problems will list " + them
                  + " until you change or cancel " + them + ".";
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
