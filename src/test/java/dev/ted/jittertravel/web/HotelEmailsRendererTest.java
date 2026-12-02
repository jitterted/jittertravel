package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailView;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class HotelEmailsRendererTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    @Test
    void aRecognisedEmailShowsWhatWasReadAndItsThreeActions() {
        String html = HotelEmailsRenderer.render(List.of(HotelEmailFixtures.ihgWaiting()), false, 1, "", PACIFIC, Set.of());

        assertThat(html)
                .as("Chip and hotel name")
                .contains("<span class=\"hotel-email-chip\">Confirmation</span>Holiday Inn Lindenfeld - Bayside")
                .as("The address as the email wrote it")
                .contains("<div class=\"hotel-email-line\">1200 Harbor View Road, Lindenfeld, CA 92000 United States</div>")
                .as("Dates, nights, confirmation and the free-cancellation deadline in the hotel's own time")
                .contains("<div class=\"hotel-email-line\">9 Dec – 11 Dec 2026 · 2 nights · Confirmation 61234567 · Free cancellation until 3 Dec, 18:00</div>")
                .as("Arrival in the viewer's zone")
                .contains("<div class=\"hotel-email-line\">via IHG · received 1 Dec, 11:55</div>")
                .as("Match with stay, Record as new, Dismiss, in that order")
                .contains("<div class=\"hotel-email-actions\">"
                          + "<a href=\"/hotel-emails/11111111-1111-1111-1111-111111111111/link\">Match with stay</a>"
                          + "<a href=\"/book-hotel?email=11111111-1111-1111-1111-111111111111\">Record as new</a>"
                          + "<a href=\"/hotel-emails/11111111-1111-1111-1111-111111111111/dismiss\">Dismiss</a></div>")
                .as("A recognised email needs no prompt")
                .doesNotContain("Get the prompt to write one");
    }

    @Test
    void anUnrecognisedEmailShowsItsSubjectSenderAndThePromptLink() {
        String html = HotelEmailsRenderer.render(List.of(HotelEmailFixtures.unknownWaiting()), false, 1, "", PACIFIC, Set.of());

        assertThat(html)
                .as("Not recognised, titled by its subject")
                .contains("<span class=\"hotel-email-chip unrecognised\">Not recognised</span>Your Booking at Strandhotel Möwe from 3 Mar 2027 - 6 Mar 2027")
                .as("Who sent it")
                .contains("<div class=\"hotel-email-line\">from booking@strandhotel-moewe.example · received 1 Dec, 11:55</div>")
                .as("The prompt hangs off the sub-line, not a fourth action")
                .contains("<a href=\"/hotel-emails/22222222-2222-2222-2222-222222222222/prompt\" class=\"hotel-email-prompt-link\">Get the prompt to write one</a>")
                .as("The same three actions as a recognised row")
                .contains("<a href=\"/hotel-emails/22222222-2222-2222-2222-222222222222/link\">Match with stay</a>");
    }

    @Test
    void aCancellationShowsItsNumbersAndOffersOnlyDismissInDismisssOwnSlot() {
        String html = HotelEmailsRenderer.render(List.of(HotelEmailFixtures.marriottCancellationWaiting()), false, 1, "",
                PACIFIC, Set.of());

        assertThat(html)
                .as("Chipped as a cancellation, titled by the hotel")
                .contains("<span class=\"hotel-email-chip\">Cancellation</span>Fairfield by Marriott Inn &amp; Suites Westbrook")
                .as("Which stay in words, the match key, and the number to quote")
                .contains("<div class=\"hotel-email-line\">9 Dec – 11 Dec 2026 · Confirmation 0X1234ABCD · Cancellation 0C5678WXYZ</div>")
                .contains("<div class=\"hotel-email-line\">via Marriott · received 1 Dec, 11:55</div>")
                .as("Never matched by a pick and never recorded as new: Dismiss alone, the other two slots held")
                .contains("<div class=\"hotel-email-actions\">"
                          + "<span class=\"held-slot\" aria-hidden=\"true\">Match with stay</span>"
                          + "<span class=\"held-slot\" aria-hidden=\"true\">Record as new</span>"
                          + "<a href=\"/hotel-emails/44444444-4444-4444-4444-444444444444/dismiss\">Dismiss</a></div>")
                .doesNotContain("44444444-4444-4444-4444-444444444444/link")
                .doesNotContain("/book-hotel?email=44444444-4444-4444-4444-444444444444")
                .as("Recognised, so no prompt")
                .doesNotContain("Get the prompt to write one");
    }

    @Test
    void anAccountedForEmailShowsItsOutcomeAndNoActions() {
        String html = HotelEmailsRenderer.render(
                List.of(HotelEmailFixtures.ihgLinked(), HotelEmailFixtures.unknownDismissed()), true, 2, "", PACIFIC, Set.of());

        assertThat(html)
                .as("Matched, with which stay")
                .contains("<div class=\"hotel-email-outcome\"><span class=\"done\">Matched</span> with "
                          + "<a href=\"/booked-hotels?filter=all\">Fairfield Westbrook, 9 Dec – 11 Dec 2026</a> · 1 Dec, 12:10</div>")
                .as("Dismissed, and when")
                .contains("<div class=\"hotel-email-outcome\"><span class=\"done\">Dismissed</span> · 1 Dec, 12:12</div>")
                .as("Handled rows are marked, so their titles mute")
                .contains("<div class=\"hotel-email handled\">")
                .as("No Match with stay, Record as new or Dismiss on a handled row")
                .doesNotContain("<div class=\"hotel-email-actions\">")
                .as("No prompt for a dismissed email")
                .doesNotContain("Get the prompt to write one");
    }

    @Test
    void theToolbarSaysWhereToForwardAndWhichListIsShown() {
        assertThat(HotelEmailsRenderer.render(List.of(), false, 0, "", PACIFIC, Set.of()))
                .as("Waiting is current; All is a link")
                .contains("<span class=\"active\" aria-current=\"page\">Waiting</span><a href=\"/hotel-emails?show=all\">All</a>")
                .contains("<span>Forward to <strong>hotel@inbound.jittertravel.com</strong></span>");
        assertThat(HotelEmailsRenderer.render(List.of(), true, 0, "", PACIFIC, Set.of()))
                .as("All is current; Waiting is a link")
                .contains("<a href=\"/hotel-emails\">Waiting</a><span class=\"active\" aria-current=\"page\">All</span>");
    }

    @Test
    void nothingWaitingSaysSoAndOffersTheRest() {
        assertThat(HotelEmailsRenderer.render(List.of(), false, 14, "", PACIFIC, Set.of()))
                .as("The good news, plainly, with the way to the handled ones")
                .contains("<strong>Every hotel email is accounted for.</strong>")
                .contains("<a href=\"/hotel-emails?show=all\">See all 14</a>");
        assertThat(HotelEmailsRenderer.render(List.of(), false, 0, "", PACIFIC, Set.of()))
                .as("Nothing to see under All either")
                .doesNotContain("See all");
        assertThat(HotelEmailsRenderer.render(List.of(), true, 0, "", PACIFIC, Set.of()))
                .as("All, with nothing ever forwarded, says how to start")
                .contains("<strong>No hotel emails yet.</strong>Forward a booking confirmation to hotel@inbound.jittertravel.com and it appears here.");
    }

    @Test
    void anEmailStillHeldInMemoryOffersItsJsonOnTheReceivedLine() {
        String html = HotelEmailsRenderer.render(
                List.of(HotelEmailFixtures.ihgWaiting(), HotelEmailFixtures.unknownWaiting()), false, 2, "", PACIFIC,
                Set.of(HotelEmailFixtures.IHG_EMAIL));

        assertThat(html)
                .as("Held: the link sits after the arrival, not among the three actions")
                .contains("<div class=\"hotel-email-line\">via IHG · received 1 Dec, 11:55 · "
                          + "<a href=\"/hotel-emails/11111111-1111-1111-1111-111111111111.json\" "
                          + "class=\"hotel-email-download\">Download JSON</a></div>")
                .as("Not held any more (a restart, or ten newer): no link to a 404")
                .contains("<div class=\"hotel-email-line\">from booking@strandhotel-moewe.example · received 1 Dec, 11:55</div>")
                .doesNotContain("22222222-2222-2222-2222-222222222222.json");
    }

    @Test
    void anUnrecognisedEmailWithNoAddressIsNamedBySender() {
        HotelEmailView noAddress = new HotelEmailView(HotelEmailFixtures.UNKNOWN_EMAIL, "Strandhotel Möwe", "",
                "Your Booking", HotelEmailFixtures.RECEIVED, null, new HotelEmailView.Waiting());

        assertThat(HotelEmailsRenderer.render(List.of(noAddress), false, 1, "", PACIFIC, Set.of()))
                .contains("<div class=\"hotel-email-line\">from Strandhotel Möwe · received 1 Dec, 11:55</div>");
    }

    @Test
    void aFinishedActionLeavesAGreenLine() {
        assertThat(HotelEmailsRenderer.render(List.of(), false, 1, "Matched the IHG email with Fairfield Westbrook.", PACIFIC, Set.of()))
                .contains("<div class=\"hotel-emails-done\" role=\"status\">Matched the IHG email with Fairfield Westbrook.</div>");
        assertThat(HotelEmailsRenderer.render(List.of(), false, 1, "", PACIFIC, Set.of()))
                .as("Only after an action")
                .doesNotContain("hotel-emails-done\" role");
    }
}
