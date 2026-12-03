package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.web.HotelEmailRow.Action;
import dev.ted.jittertravel.web.HotelEmailRow.Outcome;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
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
                        new Action("Match with stay", "/hotel-emails/11111111-1111-1111-1111-111111111111/link"),
                        new Action("Record as new", "/book-hotel?email=11111111-1111-1111-1111-111111111111"),
                        new Action("Dismiss", "/hotel-emails/11111111-1111-1111-1111-111111111111/dismiss"));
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

    @Test
    void aCancellationOffersDismissAloneInItsOwnSlot() {
        HotelEmailRow row = HotelEmailRow.of(HotelEmailFixtures.marriottCancellationWaiting(), PACIFIC, false);

        assertThat(row.actions())
                .as("Never matched by a pick, never recorded as new: those two slots held empty")
                .containsExactly(
                        new Action("Match with stay", ""),
                        new Action("Record as new", ""),
                        new Action("Dismiss", "/hotel-emails/44444444-4444-4444-4444-444444444444/dismiss"));
        assertThat(row.actions())
                .extracting(Action::held)
                .containsExactly(true, true, false);
        assertThat(row.offersPrompt())
                .as("Recognised")
                .isFalse();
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
