package dev.ted.jittertravel.domain;

import dev.ted.jittertravel.domain.CancellationMatch.ByNights;
import dev.ted.jittertravel.domain.CancellationMatch.ByNumber;
import dev.ted.jittertravel.domain.CancellationMatch.None;
import dev.ted.jittertravel.domain.CancellationMatch.StayOnRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CancellationMatchTest {

    private static final LocalDate CHECK_IN = LocalDate.of(2026, 12, 9);
    private static final LocalDate CHECK_OUT = LocalDate.of(2026, 12, 11);
    private static final HotelCancellationRead CANCELLATION = new HotelCancellationRead(
            BookingEmailId.of(UUID.fromString("44444444-4444-4444-4444-444444444444")), HotelEmailSender.MARRIOTT,
            "Fairfield by Marriott Inn & Suites Westbrook", "0X1234ABCD", "0C5678WXYZ", CHECK_IN, CHECK_OUT);

    private static StayOnRecord stay(String id, LocalDate checkIn, LocalDate checkOut, Set<String> numbers,
                                     boolean cancelled) {
        return new StayOnRecord(HotelBookingId.of(UUID.fromString(id)), checkIn, checkOut, numbers, cancelled);
    }

    private static final StayOnRecord NUMBERED = stay("11111111-1111-1111-1111-111111111111",
            LocalDate.of(2027, 1, 5), LocalDate.of(2027, 1, 7), Set.of("0X1234ABCD"), false);
    private static final StayOnRecord SAME_NIGHTS = stay("22222222-2222-2222-2222-222222222222",
            CHECK_IN, CHECK_OUT, Set.of(), false);
    private static final StayOnRecord SAME_NIGHTS_CANCELLED = stay("33333333-3333-3333-3333-333333333333",
            CHECK_IN, CHECK_OUT, Set.of(), true);
    private static final StayOnRecord SAME_NIGHTS_OTHER_NUMBER = stay("55555555-5555-5555-5555-555555555555",
            CHECK_IN, CHECK_OUT, Set.of("9Z9999ZZZZ"), false);

    @Test
    void theStayCarryingTheConfirmationNumberIsCertainWhateverItsNights() {
        assertThat(CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS, NUMBERED)))
                .as("The number wins over a stay that only shares the nights")
                .isEqualTo(new ByNumber(NUMBERED));
    }

    @Test
    void aCancelledStayCarryingTheNumberIsStillItsStay() {
        StayOnRecord cancelled = stay("11111111-1111-1111-1111-111111111111", CHECK_IN, CHECK_OUT,
                Set.of("0X1234ABCD"), true);

        assertThat(CancellationMatch.of(CANCELLATION, List.of(cancelled)))
                .isEqualTo(new ByNumber(cancelled));
    }

    @Test
    void withoutTheNumberAStayWithExactlyTheseNightsIsSuggested() {
        assertThat(CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS)))
                .isEqualTo(new ByNights(List.of(SAME_NIGHTS)));
    }

    @Test
    void aStayCarryingADifferentNumberIsNeverSuggested() {
        assertThat(CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS_OTHER_NUMBER)))
                .as("Known to be another booking")
                .isEqualTo(new None());
    }

    @Test
    void nightsMustMatchAtBothEnds() {
        StayOnRecord oneNightLonger = stay("66666666-6666-6666-6666-666666666666",
                CHECK_IN, CHECK_OUT.plusDays(1), Set.of(), false);
        StayOnRecord oneNightEarlier = stay("77777777-7777-7777-7777-777777777777",
                CHECK_IN.minusDays(1), CHECK_OUT, Set.of(), false);

        assertThat(CancellationMatch.of(CANCELLATION, List.of(oneNightLonger, oneNightEarlier)))
                .isEqualTo(new None());
    }

    @Test
    void twoStaysWithTheseNightsAreBothSuggestedBookedFirst() {
        assertThat(CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS_CANCELLED, SAME_NIGHTS)))
                .as("For Ted to choose between: the double booking this feature exists to catch")
                .isEqualTo(new ByNights(List.of(SAME_NIGHTS, SAME_NIGHTS_CANCELLED)));
    }

    @Test
    void twoBookedStaysWithTheseNightsComeInTheSameOrderHoweverTheyAreHeld() {
        StayOnRecord another = stay("99999999-9999-9999-9999-999999999999", CHECK_IN, CHECK_OUT, Set.of(), false);

        assertThat(CancellationMatch.of(CANCELLATION, List.of(another, SAME_NIGHTS)))
                .isEqualTo(new ByNights(List.of(SAME_NIGHTS, another)));
        assertThat(CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS, another)))
                .isEqualTo(new ByNights(List.of(SAME_NIGHTS, another)));
    }

    @Test
    void aCancellationWithoutANumberCanStillBeMatchedByNights() {
        HotelCancellationRead noNumber = new HotelCancellationRead(CANCELLATION.bookingEmailId(),
                HotelEmailSender.MARRIOTT, "Fairfield", "", "0C5678WXYZ", CHECK_IN, CHECK_OUT);
        StayOnRecord blankNumber = stay("88888888-8888-8888-8888-888888888888",
                LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 2), Set.of(""), false);

        assertThat(CancellationMatch.of(noNumber, List.of(blankNumber, SAME_NIGHTS)))
                .as("A blank number matches nothing by number")
                .isEqualTo(new ByNights(List.of(SAME_NIGHTS)));
    }

    @Test
    void itAllowsOnlyItsCandidates() {
        CancellationMatch match = CancellationMatch.of(CANCELLATION, List.of(SAME_NIGHTS, SAME_NIGHTS_CANCELLED));

        assertThat(match.allows(SAME_NIGHTS.hotelBookingId()))
                .isTrue();
        assertThat(match.allows(NUMBERED.hotelBookingId()))
                .isFalse();
        assertThat(new None().allows(SAME_NIGHTS.hotelBookingId()))
                .isFalse();
    }
}
