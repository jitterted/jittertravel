package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Change form's script: picking a new end keeps what still fits (D2g D, Ted 2026-11-27). The
 * plan form's script sets the date and that end's time on every pick; here a pick changes only what
 * the new end makes impossible, so a 4:00–5:00 PM ride after a tour that ends at 4:00 PM is not
 * turned into 2:15–3:00 PM by picking a hotel that checks in at 3:00 PM.
 * <p>
 * The script is lifted verbatim out of the shipped template, and the markup built here, as in
 * {@link GroundTransferPrefillJsTest}; that the real options carry {@code data-first-day},
 * {@code data-last-day} and {@code data-leg} is asserted in {@code ChangeGroundTransferWebIntegrationTest}.
 */
class ChangeGroundTransferPrefillJsTest extends JsBehaviorTest {

    private static final Path FORM = Path.of("src/main/resources/templates/change-ground-transfer.html");

    private static final String LANDING_AT_SIX = option("airport:BER:leg", "2026-11-20", "2026-11-20", true,
                                                        "2026-11-20", "18:00");
    private static final String ARRIVAL_THE_DAY_BEFORE = option("airport:BER:early", "2026-11-19", "2026-11-19",
                                                                true, "2026-11-19", "18:00");
    private static final String TRAIN_LEAVING_AT_FIVE = option("train:t:departure", "2026-11-20", "2026-11-20",
                                                               true, "2026-11-20", "17:00");
    private static final String LEONARDO_FROM_THE_20TH = option("hotel:leonardo", "2026-11-20", "2026-11-23", false,
                                                                "2026-11-20", "15:00");
    private static final String LEONARDO_FROM_THE_21ST = option("hotel:later", "2026-11-21", "2026-11-23", false,
                                                                "2026-11-21", "15:00");
    private static final String MOMENTLESS = "<option value=\"hotel:xyz\" data-first-day=\"\" data-last-day=\"\""
                                             + " data-leg=\"false\" data-date=\"\" data-time=\"\">Nowhere</option>";

    /** Mockup D, option 1, exactly: the ride's day is one of the stay's days, so nothing changes. */
    @Test
    void aHotelThatHasTheRidesDayChangesNothing() {
        loadForm("2026-11-20", "16:00", "17:00");

        page.selectOption("#destination", "hotel:leonardo");

        assertThat(valueOf("date")).isEqualTo("2026-11-20");
        assertThat(valueOf("departureTime")).isEqualTo("16:00");
        assertThat(valueOf("arrivalTime"))
                .as("not moved to the 3:00 PM check-in, which would put the ride before the tour ends")
                .isEqualTo("17:00");
    }

    /** "Had you picked a hotel checking in Sat, Nov 21, Date would become 11/21 and Arrival 3:00 PM." */
    @Test
    void aHotelWithoutTheRidesDayMovesTheRideAsThePlanFormDoes() {
        loadForm("2026-11-20", "16:00", "17:00");

        page.selectOption("#destination", "hotel:later");

        assertThat(valueOf("date")).isEqualTo("2026-11-21");
        assertThat(valueOf("arrivalTime")).isEqualTo("15:00");
        assertThat(valueOf("departureTime"))
                .as("16:00 would come after the new arrival, so it is pulled 45 minutes before it")
                .isEqualTo("14:15");
    }

    @Test
    void aLandingTheRideLeavesBeforeMovesTheDepartureToIt() {
        loadForm("2026-11-20", "16:00", "17:00");

        page.selectOption("#origin", "airport:BER:leg");

        assertThat(valueOf("departureTime"))
                .as("the ride cannot leave before the plane gets in")
                .isEqualTo("18:00");
        assertThat(valueOf("arrivalTime"))
                .as("and the far end is nudged to keep the pair valid")
                .isEqualTo("18:45");
    }

    @Test
    void aLandingTheRideAlreadyLeavesAfterChangesNothing() {
        loadForm("2026-11-20", "19:30", "20:15");

        page.selectOption("#origin", "airport:BER:leg");

        assertThat(valueOf("departureTime")).isEqualTo("19:30");
        assertThat(valueOf("arrivalTime")).isEqualTo("20:15");
    }

    @Test
    void aTrainTheRideWouldReachTooLateMovesTheArrivalToIt() {
        loadForm("2026-11-20", "16:30", "17:30");

        page.selectOption("#destination", "train:t:departure");

        assertThat(valueOf("arrivalTime")).isEqualTo("17:00");
        assertThat(valueOf("departureTime"))
                .as("16:30 is still before 17:00, so it stays")
                .isEqualTo("16:30");
    }

    @Test
    void aLegOnAnotherDayMovesTheRideToItsDay() {
        loadForm("2026-11-20", "19:30", "20:15");

        page.selectOption("#origin", "airport:BER:early");

        assertThat(valueOf("date")).isEqualTo("2026-11-19");
        assertThat(valueOf("departureTime")).isEqualTo("18:00");
    }

    @Test
    void anOptionWithNoMomentChangesNothing() {
        loadForm("2026-11-20", "16:00", "17:00");

        page.selectOption("#destination", "hotel:xyz");

        assertThat(valueOf("date")).isEqualTo("2026-11-20");
        assertThat(valueOf("arrivalTime")).isEqualTo("17:00");
    }

    private static String option(String token, String firstDay, String lastDay, boolean leg,
                                 String date, String time) {
        return "<option value=\"%s\" data-first-day=\"%s\" data-last-day=\"%s\" data-leg=\"%s\" data-date=\"%s\" data-time=\"%s\">%s</option>"
                .formatted(token, firstDay, lastDay, leg, date, time, token);
    }

    private void loadForm(String date, String departureTime, String arrivalTime) {
        loadRendered("""
                <!DOCTYPE html><html lang="en"><body>
                <select id="origin" name="origin">
                  <option value=""></option>
                  %s
                  %s
                </select>
                <select id="destination" name="destination">
                  <option value=""></option>
                  %s
                  %s
                  %s
                  %s
                </select>
                <input type="date" id="date" name="date" value="%s"/>
                <input type="time" id="departureTime" name="departureTime" value="%s"/>
                <input type="time" id="arrivalTime" name="arrivalTime" value="%s"/>
                %s
                </body></html>
                """.formatted(LANDING_AT_SIX, ARRIVAL_THE_DAY_BEFORE,
                              TRAIN_LEAVING_AT_FIVE, LEONARDO_FROM_THE_20TH, LEONARDO_FROM_THE_21ST, MOMENTLESS,
                              date, departureTime, arrivalTime, shippedScript()));
    }

    private String shippedScript() {
        String template = new TemplateSources().read(FORM);
        int open = template.lastIndexOf("<script>");
        int close = template.lastIndexOf("</script>");
        assertThat(open)
                .as("the change form must carry its keep-what-fits script")
                .isGreaterThan(-1);
        return template.substring(open, close + "</script>".length());
    }

    private String valueOf(String fieldId) {
        return page.inputValue("#" + fieldId);
    }
}
