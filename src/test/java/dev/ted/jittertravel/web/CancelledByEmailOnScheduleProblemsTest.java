package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ScheduleProblem;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How "cancelled by email but still booked" reads on {@code /schedule-problems}
 * ({@code docs/BookingEmailReconciliationPlan.md} D8, mockup
 * {@code docs/mockups/CancelledByEmailProblem.html}, option B and the band, Ted 2026-12-02).
 */
class CancelledByEmailOnScheduleProblemsTest {

    private static final ScheduleProblem.CancelledByEmail WESTBROOK = HotelEmailFixtures.westbrookCancelledByEmail();

    @Test
    void itsOneFixOpensTheCancelPageWithTheEmail() {
        assertThat(ProblemFix.forProblem(WESTBROOK, LinkOrigin.PROBLEM_LIST))
                .containsExactly(new ProblemFix("Cancel this matched stay",
                        "/booked-hotels/33333333-3333-3333-3333-333333333333/cancel"
                        + "?email=44444444-4444-4444-4444-444444444444"
                        + "&problem=emailed%7C44444444-4444-4444-4444-444444444444&from=problems-list"));
    }

    @Test
    void itIsKeyedByTheEmail() {
        assertThat(ProblemKey.of(WESTBROOK).value())
                .isEqualTo("emailed|44444444-4444-4444-4444-444444444444");
    }

    @Test
    void itsBandCoversTheStaysNightsInTheHotelLane() {
        ProblemBand band = ProblemBand.from(WESTBROOK);

        assertThat(band)
                .extracting(ProblemBand::marker, ProblemBand::lane, ProblemBand::firstDay, ProblemBand::lastDay,
                        ProblemBand::title, ProblemBand::detail)
                .containsExactly(ProblemBand.Marker.CANCELLED_BY_EMAIL, ProblemBand.Lane.DUPLICATE,
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10),
                        "Cancelled by email — Fairfield Westbrook", "Still booked · Marriott email Dec 1");
    }

    @Test
    void theListLeadsWithTheStayAboveTheColumns() {
        String html = ScheduleProblemsRenderer.render(List.of(WESTBROOK), Optional.empty());

        assertThat(html)
                .contains("<p class=\"column-heading column-heading--duplicate\">Cancelled by Email</p>")
                .contains("<div class=\"problem-title\">Fairfield Westbrook — cancelled by email, still booked</div>")
                .contains("<div class=\"problem-detail\">Nights of Wed, Dec 9 through Thu, Dec 10 — check out Fri, Dec 11</div>")
                .contains("Marriott cancellation email received ")
                .contains(">Dec 1</time> · Confirmation 0X1234ABCD</div>")
                .contains(">Cancel this matched stay &rarr;</a>");
        assertThat(html.indexOf("Cancelled by Email</p>"))
                .as("Above the Missing Travel and Missing Hotel columns")
                .isLessThan(html.indexOf("<div class=\"problem-columns\">"));
    }
}
