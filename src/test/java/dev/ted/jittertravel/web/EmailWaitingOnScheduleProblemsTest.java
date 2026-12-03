package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ScheduleProblem;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a hotel email waiting to be handled reads on {@code /schedule-problems}
 * ({@code docs/BookingEmailReconciliationPlan.md} D7, mockup {@code docs/mockups/UnhandledEmailProblem.html},
 * decided 2026-12-02): Ted's titles, the row's own actions as its fixes, and a band only when it has dates.
 */
class EmailWaitingOnScheduleProblemsTest {

    private static final String CONFIRMATION_ID = "11111111-1111-1111-1111-111111111111";
    private static final String CANCELLATION_ID = "44444444-4444-4444-4444-444444444444";
    private static final String STAY_ID = "33333333-3333-3333-3333-333333333333";
    private static final ScheduleProblem.EmailWaiting CONFIRMATION = HotelEmailFixtures.westbrookConfirmationWaiting();
    private static final ScheduleProblem.EmailWaiting UNRECOGNIZED = HotelEmailFixtures.unrecognizedWaiting();

    @Test
    void aConfirmationOffersTheRowsThreeActions() {
        String problem = "&problem=waiting%7C" + CONFIRMATION_ID + "&from=problems-list";

        assertThat(ProblemFix.forProblem(CONFIRMATION, LinkOrigin.PROBLEM_LIST))
                .containsExactly(
                        new ProblemFix("Match with stay", "/hotel-emails/" + CONFIRMATION_ID + "/link?"
                                                          + problem.substring(1)),
                        new ProblemFix("Record as new", "/book-hotel?email=" + CONFIRMATION_ID + problem),
                        new ProblemFix("Dismiss", "/hotel-emails/" + CONFIRMATION_ID + "/dismiss?"
                                                  + problem.substring(1)));
    }

    @Test
    void aCancellationActsOnTheStayItNamesAndHasNoRecordAsNew() {
        String problem = "problem=waiting%7C" + CANCELLATION_ID + "&from=problems-list";
        String dismiss = "/hotel-emails/" + CANCELLATION_ID + "/dismiss?" + problem;

        assertThat(fixesFor(new ScheduleProblem.EmailWaiting.OneBooked(HotelEmailFixtures.STAY)))
                .containsExactly(new ProblemFix("Match and Cancel this stay",
                                "/booked-hotels/" + STAY_ID + "/cancel?email=" + CANCELLATION_ID + "&" + problem),
                        new ProblemFix("Dismiss", dismiss));
        assertThat(fixesFor(new ScheduleProblem.EmailWaiting.SeveralStays(2)))
                .containsExactly(new ProblemFix("Choose the matching stay",
                                "/hotel-emails/" + CANCELLATION_ID + "/choose?" + problem),
                        new ProblemFix("Dismiss", dismiss));
        assertThat(fixesFor(new ScheduleProblem.EmailWaiting.NoStay()))
                .containsExactly(new ProblemFix("Dismiss", dismiss));
    }

    @Test
    void aStayAlreadyMarkedAsCancelledOpensTheListAtTheRowWhoseButtonMatchesIt() {
        assertThat(fixesFor(new ScheduleProblem.EmailWaiting.OneCancelled(HotelEmailFixtures.STAY)).getFirst())
                .as("The query goes before the #fragment, where the browser reads it")
                .isEqualTo(new ProblemFix("Match with this cancelled stay",
                        "/hotel-emails?problem=waiting%7C" + CANCELLATION_ID + "&from=problems-list#email-"
                        + CANCELLATION_ID));
    }

    @Test
    void itIsKeyedByTheEmail() {
        assertThat(ProblemKey.of(CONFIRMATION).value())
                .isEqualTo("waiting|" + CONFIRMATION_ID);
    }

    @Test
    void anEmailWithDatesIsABandOverItsNightsInTheHotelLane() {
        ProblemBand band = ProblemBand.from(CONFIRMATION);

        assertThat(band)
                .extracting(ProblemBand::marker, ProblemBand::lane, ProblemBand::firstDay, ProblemBand::lastDay,
                        ProblemBand::title, ProblemBand::detail)
                .containsExactly(ProblemBand.Marker.EMAIL_WAITING, ProblemBand.Lane.DUPLICATE,
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10),
                        "Fairfield Westbrook — confirmation from Marriott", "Waiting · received Dec 1");
        assertThat(ProblemBand.drawnOnCalendar(CONFIRMATION))
                .isTrue();
    }

    @Test
    void aCancellationsBandSaysWhatItsStayIs() {
        ProblemBand band = ProblemBand.from(HotelEmailFixtures.westbrookCancellationWaiting(
                new ScheduleProblem.EmailWaiting.SeveralStays(2)));

        assertThat(band.detail())
                .isEqualTo("Waiting · 2 stays have these nights · received Dec 1");
    }

    @Test
    void anEmailNoHandlerReadIsNotDrawnAndTheCalendarSaysWhereItIs() {
        assertThat(ProblemBand.drawnOnCalendar(UNRECOGNIZED))
                .as("No dates, so the list only (Ted, 2026-12-02)")
                .isFalse();

        String html = ProblemCalendarRenderer.render(List.of(CONFIRMATION, UNRECOGNIZED), List.of(),
                LocalDate.of(2026, 12, 2));

        assertThat(html)
                .contains("<p class=\"undrawn-note\">1 hotel email waiting to be handled has no dates, so it is "
                          + "only on the <a href=\"/schedule-problems?view=list\">List view</a>.</p>")
                .doesNotContain("No problems found");
    }

    @Test
    void theListUsesTedsTitlesUnderItsOwnHeading() {
        ScheduleProblem.EmailWaiting cancellation = HotelEmailFixtures.westbrookCancellationWaiting(
                new ScheduleProblem.EmailWaiting.OneCancelled(HotelEmailFixtures.STAY));

        String html = ScheduleProblemsRenderer.render(List.of(CONFIRMATION, cancellation, UNRECOGNIZED), Optional.empty());

        assertThat(html)
                .contains("<p class=\"column-heading column-heading--duplicate\">Hotel Emails Waiting to be Handled</p>")
                .contains("<div class=\"problem-title\">Fairfield Westbrook — confirmation from Marriott</div>")
                .contains("<div class=\"problem-title\">Fairfield Westbrook — cancellation from Marriott</div>")
                .contains("<div class=\"problem-title\">“Your reservation has been cancelled” — not recognized from IHG</div>")
                .contains("<div class=\"problem-detail\"><span>Wed, Dec 9 – Fri, Dec 11 · received ")
                .contains(">Dec 1</time> · stay already marked as cancelled</span></div>")
                .contains("<div class=\"problem-detail\"><span>received ")
                .doesNotContain(" here");
        assertThat(html.indexOf("Hotel Emails Waiting to be Handled"))
                .as("Above the Missing Travel and Missing Hotel columns")
                .isLessThan(html.indexOf("<div class=\"problem-columns\">"));
    }

    @Test
    void anEmailNoHandlerReadIsTitledWithWhateverItsEnvelopeNamesAsTheSender() {
        assertThat(ProblemBand.emailWaitingTitle(notRecognized("", "HolidayInn@tx.ihg.com")))
                .isEqualTo("“Your reservation” — not recognized from HolidayInn@tx.ihg.com");
        assertThat(ProblemBand.emailWaitingTitle(notRecognized("", "")))
                .isEqualTo("“Your reservation” — not recognized from an unknown sender");
    }

    private static ScheduleProblem.EmailWaiting notRecognized(String senderName, String senderAddress) {
        return new ScheduleProblem.EmailWaiting(UNRECOGNIZED.bookingEmailId(), UNRECOGNIZED.receivedAt(),
                new ScheduleProblem.EmailWaiting.NotRecognized("Your reservation", senderName, senderAddress));
    }

    private static List<ProblemFix> fixesFor(ScheduleProblem.EmailWaiting.NamedStay names) {
        return ProblemFix.forProblem(HotelEmailFixtures.westbrookCancellationWaiting(names), LinkOrigin.PROBLEM_LIST);
    }
}
