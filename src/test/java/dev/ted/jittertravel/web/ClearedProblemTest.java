package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.ScheduleProblem;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** The lines of mockup C2, word for word. */
class ClearedProblemTest {

    private static final ZoneId PACIFIC = ZoneId.of("America/Los_Angeles");

    @Test
    void aMissingHotelRunsFromCheckInToCheckOut() {
        ScheduleProblem hotel = new ScheduleProblem.MissingHotel("Redwood Shores", "US",
                LocalDate.of(2027, 3, 23), LocalDate.of(2027, 4, 1), "JavaOne 2027");

        assertThat(ClearedProblem.from(hotel).line())
                .isEqualTo("No hotel — Redwood Shores, Mar 23 – Apr 1");
    }

    @Test
    void aGapOutOfHomeIsDatedByTheDayItIsNeeded() {
        ZonedTimestamp needed = at(2027, 3, 23, 9);
        ScheduleProblem out = new ScheduleProblem.MissingTravel("San Francisco", "US", needed,
                "Redwood Shores", "US", needed, ScheduleProblem.HomeEnd.FROM);

        assertThat(ClearedProblem.from(out).line())
                .isEqualTo("No travel — San Francisco → Redwood Shores, Mar 23");
    }

    @Test
    void aGapBackHomeIsDatedByTheDayTheConferenceEnded() {
        ScheduleProblem back = new ScheduleProblem.MissingTravel("Redwood Shores", "US", at(2027, 3, 25, 17),
                "San Francisco", "US", at(2027, 4, 1, 9), ScheduleProblem.HomeEnd.TO);

        assertThat(ClearedProblem.from(back).line())
                .isEqualTo("No travel — Redwood Shores → San Francisco, Mar 25");
    }

    private static ZonedTimestamp at(int year, int month, int day, int hour) {
        return ZonedTimestamp.fromLocal(LocalDateTime.of(year, month, day, hour, 0), PACIFIC);
    }
}
