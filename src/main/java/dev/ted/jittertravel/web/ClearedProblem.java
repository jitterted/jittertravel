package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ScheduleProblem;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * One line of "This clears N problems:" on the home-area confirmation page (mockup C2): the
 * problem in the report's own words, and when.
 * <p>
 * The title is {@link ProblemBand}'s, never re-phrased, so the line cannot disagree with the band
 * that was clicked (CLAUDE.md, "The wording is reused, never rewritten"). The dates are the list
 * card's: a missing hotel runs check-in to check-out, and a gap is dated by the day he arrived at
 * its start, which for a gap out of home is the day he has to have left.
 */
record ClearedProblem(String title, String when) {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    static ClearedProblem from(ScheduleProblem problem) {
        String title = ProblemBand.from(problem).title();
        return switch (problem) {
            case ScheduleProblem.MissingHotel missingHotel -> new ClearedProblem(title,
                    DAY.format(missingHotel.checkIn()) + " – " + DAY.format(missingHotel.checkOut()));
            case ScheduleProblem.MissingTravel missingTravel -> new ClearedProblem(title,
                    DAY.format(missingTravel.arrivedAt().localDateTime()));
            // Only those two are ever cleared by a place becoming home (clearedByAddingToHomeArea).
            default -> new ClearedProblem(title, "");
        };
    }

    /** {@code "No hotel — Redwood Shores, Mar 23 – Apr 1"}. */
    String line() {
        return when.isEmpty() ? title : title + ", " + when;
    }
}
