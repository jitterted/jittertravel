package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.CancellationOffer;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.web.HotelEmailRow.Action;
import dev.ted.jittertravel.web.HotelEmailRow.Outcome;
import dev.ted.jittertravel.web.HotelEmailRow.StayLine;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What each row of {@code /hotel-emails} offers. That the template draws it is
 * {@link HotelEmailsWebIntegrationTest}'s claim.
 */
class HotelEmailRowTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    @Test
    void aWaitingConfirmationOffersAllThreeActionsInOrder() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.ihgWaiting(), PACIFIC, false);

        assertThat(row.actions())
                .as("Match with stay, Record as new, Dismiss")
                .containsExactly(
                        Action.link("Match with stay", "/hotel-emails/11111111-1111-1111-1111-111111111111/link"),
                        Action.link("Record as new", "/book-hotel?email=11111111-1111-1111-1111-111111111111"),
                        Action.link("Dismiss", "/hotel-emails/11111111-1111-1111-1111-111111111111/dismiss"));
        assertThat(row.offersPrompt())
                .as("Recognised, so no prompt")
                .isFalse();
        assertThat(row.handled())
                .isFalse();
        assertThat(row.outcome())
                .as("Nothing done with it yet")
                .isNull();
    }

    @Test
    void aWaitingUnrecognisedEmailOffersTheSameThreeAndThePrompt() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.unknownWaiting(), PACIFIC, false);

        assertThat(row.actions())
                .extracting(Action::label)
                .containsExactly("Match with stay", "Record as new", "Dismiss");
        assertThat(row.offersPrompt())
                .as("No handler read it, so the prompt to write one")
                .isTrue();
    }

    private static final String CANCELLATION_BASE = "/hotel-emails/44444444-4444-4444-4444-444444444444";
    private static final Action DISMISS_CANCELLATION = Action.link("Dismiss", CANCELLATION_BASE + "/dismiss");
    private static final Action RECORD_AS_NEW_HELD = Action.heldEmpty("Record as new");

    private static StayChoice westbrookCancelled() {
        StayChoice booked = HotelEmailFixtures.westbrook();
        return new StayChoice(booked.hotelBookingId(), booked.hotelName(), booked.city(), booked.country(),
                booked.checkIn(), booked.checkOut(), booked.checkOutAt(), true);
    }

    private static HotelEmailRow cancellationRow(CancellationOffer offer) {
        return HotelEmailRow.of(HotelEmailFixtures.marriottCancellationWaiting(), Optional.of(offer), PACIFIC, false);
    }

    @Test
    void aCancellationNamingNoStayOffersDismissAloneAndSaysSo() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(false, List.of()));

        assertThat(row.actions())
                .as("Never matched by a pick, never recorded as new: those two slots held empty")
                .containsExactly(Action.heldEmpty("Match with stay"), RECORD_AS_NEW_HELD, DISMISS_CANCELLATION);
        assertThat(row.actions())
                .extracting(Action::held)
                .containsExactly(true, true, false);
        assertThat(row.stayLine())
                .isEqualTo(new StayLine("No stay"," has these nights or this confirmation number"));
        assertThat(row.offersPrompt())
                .as("Recognised")
                .isFalse();
    }

    @Test
    void aCancellationWhoseStayIsStillBookedByNumberOffersToCancelIt() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(true, List.of(HotelEmailFixtures.westbrook())));

        assertThat(row.actions())
                .as("Red: it cancels a stay")
                .containsExactly(
                        Action.cancelling("Cancel this matched stay",
                                "/booked-hotels/33333333-3333-3333-3333-333333333333/cancel?email=44444444-4444-4444-4444-444444444444"),
                        RECORD_AS_NEW_HELD, DISMISS_CANCELLATION);
        assertThat(row.stayLine())
                .isEqualTo(new StayLine("Still booked:"," Fairfield Westbrook, 9 Dec – 11 Dec 2026"));
    }

    @Test
    void aCancellationWhoseStayIsOnlySuggestedByNightsSaysItMatchesAndCancels() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(false, List.of(HotelEmailFixtures.westbrook())));

        assertThat(row.actions().getFirst())
                .isEqualTo(Action.cancelling("Match and Cancel this stay",
                        "/booked-hotels/33333333-3333-3333-3333-333333333333/cancel?email=44444444-4444-4444-4444-444444444444"));
        assertThat(row.stayLine())
                .as("A guess, and says why it was suggested")
                .isEqualTo(new StayLine("Same nights, still booked:"," Fairfield Westbrook, 9 Dec – 11 Dec 2026"));
    }

    @Test
    void aCancellationWhoseStayIsAlreadyCancelledMatchesInOneClick() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(true, List.of(westbrookCancelled())));

        assertThat(row.actions())
                .containsExactly(
                        Action.oneClick("Match with this cancelled stay",
                                CANCELLATION_BASE + "/match-cancelled?stay=33333333-3333-3333-3333-333333333333"),
                        RECORD_AS_NEW_HELD, DISMISS_CANCELLATION);
        assertThat(row.actions().getFirst().post())
                .as("A write, so a form")
                .isTrue();
        assertThat(row.stayLine())
                .isEqualTo(new StayLine("Already marked as cancelled:"," Fairfield Westbrook, 9 Dec – 11 Dec 2026"));
    }

    @Test
    void aCancellationSuggestedACancelledStayByNightsSaysSo() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(false, List.of(westbrookCancelled())));

        assertThat(row.stayLine())
                .isEqualTo(new StayLine("Same nights, already marked as cancelled:"," Fairfield Westbrook, 9 Dec – 11 Dec 2026"));
    }

    @Test
    void aCancellationWhoseNightsTwoStaysShareOffersAChoice() {
        HotelEmailRow row = cancellationRow(new CancellationOffer(false,
                List.of(HotelEmailFixtures.westbrook(), westbrookCancelled())));

        assertThat(row.actions())
                .as("The why above the link, in its slot")
                .containsExactly(Action.explained("2 stays have these nights", "Choose the matching stay",
                                CANCELLATION_BASE + "/choose"),
                        RECORD_AS_NEW_HELD, DISMISS_CANCELLATION);
        assertThat(row.stayLine())
                .as("Not said twice")
                .isNull();
    }

    @Test
    void eachNumberIsALineOfItsOwnAndEachKindItsOwnPill() {
        HotelEmailCard confirmation = HotelEmailCard.of(HotelEmailFixtures.ihgWaiting(), PACIFIC);
        HotelEmailCard cancellation = HotelEmailCard.of(HotelEmailFixtures.marriottCancellationWaiting(), PACIFIC);
        HotelEmailCard unrecognised = HotelEmailCard.of(HotelEmailFixtures.unknownWaiting(), PACIFIC);

        assertThat(confirmation.numbers())
                .containsExactly("Confirmation 61234567");
        assertThat(confirmation.details())
                .as("The number is no longer on the dates line")
                .containsExactly("1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                        "9 Dec – 11 Dec 2026 · 2 nights · Free cancellation until 3 Dec, 18:00");
        assertThat(cancellation.numbers())
                .containsExactly("Confirmation 0X1234ABCD", "Cancellation 0C5678WXYZ");
        assertThat(cancellation.details())
                .containsExactly("9 Dec – 11 Dec 2026");
        assertThat(unrecognised.numbers())
                .isEmpty();
        assertThat(List.of(confirmation.chipClass(), cancellation.chipClass(), unrecognised.chipClass()))
                .containsExactly("confirmation", "cancellation", "unrecognised");
    }

    @Test
    void aBlankNumberIsLeftOut() {
        HotelEmailView waiting = HotelEmailFixtures.marriottCancellationWaiting();
        HotelCancellationRead read = waiting.cancellationRead().orElseThrow();
        HotelEmailView noNumbers = new HotelEmailView(waiting.bookingEmailId(), waiting.senderName(),
                waiting.senderAddress(), waiting.subject(), waiting.receivedAt(), null,
                new HotelCancellationRead(read.bookingEmailId(), read.sender(), read.hotelName(), "", "",
                        read.checkIn(), read.checkOut()),
                new HotelEmailView.Waiting());

        assertThat(HotelEmailCard.of(noNumbers, PACIFIC).numbers())
                .isEmpty();
    }

    @Test
    void anEmailThatIsNotACancellationHasNoStayLine() {
        assertThat(HotelEmailRow.of(HotelEmailFixtures.ihgWaiting(), PACIFIC, false).stayLine())
                .isNull();
    }

    @Test
    void aMatchedEmailOffersNothingAndSaysWhichStay() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.ihgLinked(), PACIFIC, false);

        assertThat(row.actions())
                .isEmpty();
        assertThat(row.handled())
                .isTrue();
        assertThat(row.outcome())
                .isEqualTo(new Outcome("Matched", "Fairfield Westbrook, 9 Dec – 11 Dec 2026",
                        "/booked-hotels?filter=all", "1 Dec, 12:10"));
    }

    @Test
    void aMatchWithAStayThisListNeverSawNamesNoStayAndLinksNowhere() {
        HotelEmailView waiting = HotelEmailFixtures.ihgWaiting();
        HotelEmailView linkedToNothingKnown = new HotelEmailView(waiting.bookingEmailId(), waiting.senderName(),
                waiting.senderAddress(), waiting.subject(), waiting.receivedAt(), waiting.confirmation(),
                new HotelEmailView.Linked(Optional.empty(), Instant.parse("2026-12-01T20:10:00Z")));

        HotelEmailRow row = HotelEmailRow.of(linkedToNothingKnown, PACIFIC, false);

        assertThat(row.outcome())
                .isEqualTo(new Outcome("Matched", "a stay", "", "1 Dec, 12:10"));
    }

    @Test
    void aDismissedEmailOffersNothingNotEvenThePrompt() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.unknownDismissed(), PACIFIC, false);

        assertThat(row.actions())
                .isEmpty();
        assertThat(row.offersPrompt())
                .as("Accounted for, so its handler is no longer wanted")
                .isFalse();
        assertThat(row.outcome())
                .isEqualTo(new Outcome("Dismissed", "", "", "1 Dec, 12:12"));
    }

    @Test
    void anUnrecognisedEmailWithNoAddressIsNamedBySender() {
        HotelEmailView noAddress = new HotelEmailView(HotelEmailFixtures.UNKNOWN_EMAIL, "Strandhotel Möwe", "",
                "Your Booking", HotelEmailFixtures.RECEIVED, null, new HotelEmailView.Waiting());

        assertThat(HotelEmailRow.of(noAddress, PACIFIC, false).card().origin())
                .isEqualTo("from Strandhotel Möwe · received 1 Dec, 11:55");
    }

    @Test
    void theRowKnowsWhereItsOwnPagesAreAndWhetherItsJsonIsHeld() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.ihgWaiting(), PACIFIC, true);

        assertThat(row.base())
                .isEqualTo("/hotel-emails/11111111-1111-1111-1111-111111111111");
        assertThat(row.downloadable())
                .isTrue();
    }
}
