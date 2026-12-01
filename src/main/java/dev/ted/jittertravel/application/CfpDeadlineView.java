package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;
import java.time.ZonedDateTime;

/**
 * A conference view that carries a recorded CFP deadline, so every page asks "is this CFP still
 * open?" the same way.
 * <p>
 * Two surfaces ask it: the {@code /conferences} dashboard, which groups by it and hides the Submit
 * link by it, and the conference's detail page, which counts down to it and offers "Submit a talk"
 * by it. Each did its own {@code isAfter(now)} until 2026-09-28, and the two copies were one edit
 * away from disagreeing about the same conference at the same moment.
 * <p>
 * <strong>Open means a deadline is recorded and has not passed.</strong> An unrecorded deadline is
 * not open (there is nothing to count down), and the deadline instant itself is already closed.
 * {@code now} comes from the boundary, like every other clock read.
 */
public interface CfpDeadlineView {

    /** The recorded deadline, or {@code null} when none has been recorded. */
    ZonedTimestamp cfpClosesOn();

    default boolean cfpOpenAt(Instant now) {
        return cfpClosesOn() != null
               && cfpClosesOn().utc().isAfter(now);
    }

    /**
     * Whether the recorded deadline's <em>day</em> is over, in the deadline's own zone: false all
     * through the closing day, true from the next morning. This is what stops offering "Submitted"
     * as a move (Ted, 2026-11-30), deliberately a day looser than {@link #cfpOpenAt}, because Ted may
     * submit on the closing day and record it later that evening. False when no deadline is
     * recorded: then nothing says submitting is over.
     */
    default boolean cfpClosingDayPassed(Instant now) {
        if (cfpClosesOn() == null) {
            return false;
        }
        ZonedDateTime closes = cfpClosesOn().atEntryZone();
        return now.atZone(closes.getZone()).toLocalDate().isAfter(closes.toLocalDate());
    }
}
