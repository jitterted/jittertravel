package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointDaysMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointGone;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointPlaceMoved;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint.EndpointTimeMoved;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.EndpointMove;
import dev.ted.jittertravel.domain.EndpointSource.Kind;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every sentence, word for word as the approved mockup has it ({@code docs/mockups/StaleGroundTransfer.html},
 * M3, M6 and M7). The table is the specification: a new reason or kind is a new row.
 */
class OutdatedEndpointSentenceTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Address MITTE_HALL = new Address("Torstr. 1", "Berlin", "", "", "DE", "Berlin");

    static Stream<Arguments> everySentence() {
        return Stream.of(
                // Gone
                row(Kind.HOTEL, TransferSide.DESTINATION, "Motel One Berlin-Alexanderplatz", 20,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Motel One Berlin-Alexanderplatz was canceled"),
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Flight LH 1234 was canceled"),
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointGone(EndpointGone.How.REBOOKED),
                    "Flight LH 1234 was rebooked onto other flights"),
                row(Kind.TRAIN_ARRIVAL, TransferSide.ORIGIN, "ICE 571", 23,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Train ICE 571 was canceled"),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Dev Summit was canceled"),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointGone(EndpointGone.How.NO_LONGER_ON_THE_SCHEDULE),
                    "Dev Summit is no longer on the schedule"),
                row(Kind.PRIVATE_EVENT, TransferSide.DESTINATION, "Dinner with friends", 20,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Dinner with friends was canceled"),
                // Days moved: the end that moved, with its new date
                row(Kind.HOTEL, TransferSide.DESTINATION, "Leonardo Hotel Berlin Mitte", 20,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)),
                    "Leonardo Hotel Berlin Mitte now checks in Sat, Nov 21"),
                row(Kind.HOTEL, TransferSide.ORIGIN, "Leonardo Hotel Berlin Mitte", 23,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 22)),
                    "Leonardo Hotel Berlin Mitte now checks out Sun, Nov 22"),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27)),
                    "Dev Summit now runs Nov 26–27"),
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 21)),
                    "Berlin Crafters Meetup now starts Sat, Nov 21"),
                row(Kind.PRIVATE_EVENT, TransferSide.DESTINATION, "Dinner with friends", 20,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 22)),
                    "Dinner with friends now starts Sun, Nov 22"),
                // Time moved to the wrong side of the ride
                row(Kind.TRAIN_ARRIVAL, TransferSide.ORIGIN, "ICE 571", 23,
                    new EndpointTimeMoved(berlin(23, 16, 0), berlin(23, 18, 10), EndpointMove.NO_LONGER_FITS_THE_RIDE),
                    "Train ICE 571 now arrives 6:10 PM, after this transfer leaves"),
                row(Kind.FLIGHT_DEPARTURE, TransferSide.DESTINATION, "LH 1234", 24,
                    new EndpointTimeMoved(berlin(24, 13, 0), berlin(24, 11, 20), EndpointMove.NO_LONGER_FITS_THE_RIDE),
                    "Flight LH 1234 now leaves 11:20 AM, before this transfer gets there"),
                // Time moved more than two hours (M7, sentence C)
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY),
                    "Flight LH 1234 now arrives 3:00 PM instead of 6:00 PM"),
                row(Kind.TRAIN_DEPARTURE, TransferSide.DESTINATION, "ICE 571", 23,
                    new EndpointTimeMoved(berlin(23, 10, 30), berlin(23, 13, 15), EndpointMove.MOVED_THE_SAME_DAY),
                    "Train ICE 571 now leaves 1:15 PM instead of 10:30 AM"),
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointTimeMoved(berlin(20, 18, 30), berlin(20, 21, 30), EndpointMove.MOVED_THE_SAME_DAY),
                    "Berlin Crafters Meetup now starts 9:30 PM instead of 6:30 PM"),
                row(Kind.CONFERENCE, TransferSide.ORIGIN, "Dev Summit", 25,
                    new EndpointTimeMoved(berlin(25, 17, 0), berlin(25, 15, 0), EndpointMove.MOVED_THE_SAME_DAY),
                    "Dev Summit now ends 3:00 PM instead of 5:00 PM"),
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointTimeMoved(berlin(20, 18, 0), berlin(19, 18, 0), EndpointMove.MOVED_TO_ANOTHER_DAY),
                    "Flight LH 1234 now arrives Thu, Nov 19, 6:00 PM instead of Fri, Nov 20"),
                // Place moved (M6)
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointPlaceMoved("Mitte Hall", MITTE_HALL, "c-base",
                                           new Address("Rungestr. 20", "Berlin", "", "", "DE", "Berlin")),
                    "Berlin Crafters Meetup is now at c-base"),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointPlaceMoved("Darmstadtium", new Address("Kongressweg 1", "Darmstadt", "", "", "DE", "Darmstadt"),
                                           "Darmstadtium", new Address("Schloßgraben 1", "Darmstadt", "", "", "DE", "Darmstadt")),
                    "Darmstadtium’s address is now Schloßgraben 1"),
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointPlaceMoved("Mitte Hall", MITTE_HALL,
                                           "mitte hall", new Address("Torstr. 1", "Potsdam", "", "", "DE", "Potsdam")),
                    "Mitte Hall’s address is now Potsdam"));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("everySentence")
    void saysWhatChangedInTheApprovedWords(OutdatedTransferEndpoint outdated, String sentence) {
        assertThat(OutdatedEndpointSentence.of(outdated))
                .isEqualTo(sentence);
    }

    /**
     * The line under the end on the Change form ({@code docs/mockups/ChangeGroundTransfer.html} C):
     * the card's sentence turned to sit under the end it belongs to, with a full stop, because it is
     * a line of prose rather than a title.
     */
    static Stream<Arguments> everyLineUnderAnEnd() {
        return Stream.of(
                row(Kind.HOTEL, TransferSide.DESTINATION, "Motel One Berlin-Alexanderplatz", 20,
                    new EndpointGone(EndpointGone.How.CANCELLED),
                    "Was Motel One Berlin-Alexanderplatz, which was canceled."),
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointGone(EndpointGone.How.REBOOKED),
                    "Was Flight LH 1234, which was rebooked onto other flights."),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointGone(EndpointGone.How.NO_LONGER_ON_THE_SCHEDULE),
                    "Was Dev Summit, which is no longer on the schedule."),
                row(Kind.HOTEL, TransferSide.ORIGIN, "Leonardo Hotel Berlin Mitte", 23,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 22)),
                    "Now checks out Sun, Nov 22."),
                row(Kind.HOTEL, TransferSide.DESTINATION, "Leonardo Hotel Berlin Mitte", 20,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23)),
                    "Now checks in Sat, Nov 21."),
                row(Kind.CONFERENCE, TransferSide.DESTINATION, "Dev Summit", 24,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27)),
                    "Now runs Nov 26–27."),
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointDaysMoved(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 21)),
                    "Now starts Sat, Nov 21."),
                row(Kind.TRAIN_ARRIVAL, TransferSide.ORIGIN, "ICE 571", 23,
                    new EndpointTimeMoved(berlin(23, 16, 0), berlin(23, 18, 10), EndpointMove.NO_LONGER_FITS_THE_RIDE),
                    "Now arrives 6:10 PM, after this transfer leaves."),
                row(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234", 20,
                    new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY),
                    "Now arrives 3:00 PM instead of 6:00 PM."),
                row(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup", 20,
                    new EndpointPlaceMoved("Mitte Hall", MITTE_HALL, "c-base",
                                           new Address("Rungestr. 20", "Berlin", "", "", "DE", "Berlin")),
                    "Was Mitte Hall. Save to go to the new venue."));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("everyLineUnderAnEnd")
    void underTheEndItSaysWhatHappenedToIt(OutdatedTransferEndpoint outdated, String line) {
        assertThat(OutdatedEndpointSentence.underTheEnd(outdated))
                .isEqualTo(line);
    }

    /**
     * The green line after Still fine (M7), word for word for the mockup's example, and the same
     * sentence for every kind of end Still fine can keep.
     */
    static Stream<Arguments> everyKeptLine() {
        return Stream.of(
                kept(Kind.FLIGHT_ARRIVAL, TransferSide.ORIGIN, "LH 1234",
                     "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM."),
                kept(Kind.TRAIN_DEPARTURE, TransferSide.DESTINATION, "ICE 571",
                     "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Train ICE 571 leaving 3:00 PM."),
                kept(Kind.GATHERING, TransferSide.DESTINATION, "Berlin Crafters Meetup",
                     "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Berlin Crafters Meetup starting 3:00 PM."),
                kept(Kind.CONFERENCE, TransferSide.ORIGIN, "Dev Summit",
                     "Kept BER → Leonardo Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Dev Summit ending 3:00 PM."));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("everyKeptLine")
    void keptSaysWhichRideAndWhatItWasKeptWith(OutdatedTransferEndpoint outdated, String line) {
        assertThat(OutdatedEndpointSentence.kept(outdated))
                .isEqualTo(line);
    }

    /** The ride from M7: BER to the hotel, 7:30 to 8:15 PM on Fri, Nov 20; its end moved from 6:00 to 3:00 PM. */
    private static Arguments kept(Kind kind, TransferSide side, String name, String line) {
        return Arguments.of(new OutdatedTransferEndpoint(GroundTransferId.random(), "BER → Leonardo Hotel Berlin Mitte",
                berlin(20, 19, 30), berlin(20, 20, 15), side, kind, name,
                new EndpointTimeMoved(berlin(20, 18, 0), berlin(20, 15, 0), EndpointMove.MOVED_THE_SAME_DAY)), line);
    }

    /** A ride on the given day of Nov 2026, 9:00 to 9:45 AM in Berlin. */
    private static Arguments row(Kind kind, TransferSide side, String name, int rideDay,
                                 OutdatedTransferEndpoint.Reason reason, String sentence) {
        return Arguments.of(new OutdatedTransferEndpoint(GroundTransferId.random(), "A → B",
                berlin(rideDay, 9, 0), berlin(rideDay, 9, 45), side, kind, name, reason), sentence);
    }

    private static ZonedTimestamp berlin(int day, int hour, int minute) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, day, hour, minute), BERLIN);
    }
}
