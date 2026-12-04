package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailWords;
import dev.ted.jittertravel.application.HotelEmailView;
import dev.ted.jittertravel.application.StayChoice;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One forwarded hotel email, in the words every hotel-emails surface uses for it: the list row, the
 * card at the top of the link and dismiss pages, and the banner on a {@code /book-hotel} filled in
 * from it. One place, so the four cannot describe the same email differently.
 *
 * @param recognized  whether a handler read it
 * @param chip        {@code Confirmation}, {@code Cancellation} or {@code Not recognized}
 * @param title       the hotel's name, or the subject when nothing was read
 * @param details     the address, then the dates line; empty when nothing was read
 * @param numbers     {@code Confirmation 61234567}, and a cancellation's {@code Cancellation 0C5678WXYZ}:
 *                    each a line of its own, smaller and indented, because a number is what Ted reads
 *                    off and compares (Ted, 2026-12-02: clarity over the vertical space it costs)
 * @param origin      who it came from and when it arrived
 * @param senderLabel short name for sentences: {@code the IHG email}
 */
public record HotelEmailCard(
        String bookingEmailId,
        boolean recognized,
        String chip,
        String title,
        List<String> details,
        List<String> numbers,
        String origin,
        String senderLabel
) {

    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter RECEIVED = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);

    public HotelEmailCard {
        details = List.copyOf(details);
        numbers = List.copyOf(numbers);
    }

    /**
     * The pill's class, one per kind, so a confirmation and a cancellation never look alike (Ted,
     * 2026-12-02).
     */
    public String chipClass() {
        return switch (chip) {
            case "Confirmation" -> "confirmation";
            case "Cancellation" -> "cancellation";
            default -> "unrecognized";
        };
    }

    /** {@code zone} is the viewer's, for when the email arrived; the stay's dates are the hotel's own. */
    public static HotelEmailCard of(HotelEmailView view, ZoneId zone) {
        String id = view.bookingEmailId().id().toString();
        String received = "received " + RECEIVED.format(view.receivedAt().atZone(zone));
        if (view.cancellationRead().isPresent()) {
            HotelCancellationRead read = view.cancellationRead().get();
            return new HotelEmailCard(id, true, "Cancellation", read.hotelName(),
                    List.of(dates(read.checkIn(), read.checkOut())),
                    numbers(read.confirmationNumber(), read.cancellationNumber()),
                    "via " + senderName(read.sender()) + " · " + received, senderName(read.sender()));
        }
        return view.confirmationRead()
                .map(read -> new HotelEmailCard(id, true, "Confirmation", read.hotelName(), details(read),
                        numbers(read.confirmationNumber(), ""),
                        "via " + senderName(read.sender()) + " · " + received, senderName(read.sender())))
                .orElseGet(() -> new HotelEmailCard(id, false, "Not recognized",
                        view.subject().isBlank() ? "(no subject)" : view.subject(),
                        List.of(),
                        List.of(),
                        "from " + sender(view) + " · " + received,
                        sender(view)));
    }

    /**
     * The confirmation number is what an email is matched by, the cancellation number what to quote
     * to the hotel. A blank one is left out.
     */
    private static List<String> numbers(String confirmationNumber, String cancellationNumber) {
        List<String> numbers = new ArrayList<>();
        if (!confirmationNumber.isBlank()) {
            numbers.add("Confirmation " + confirmationNumber);
        }
        if (!cancellationNumber.isBlank()) {
            numbers.add("Cancellation " + cancellationNumber);
        }
        return numbers;
    }

    /** {@code 9 Dec – 11 Dec 2026}, or both years when the stay crosses one. */
    static String dates(LocalDate checkIn, LocalDate checkOut) {
        String start = checkIn.getYear() == checkOut.getYear()
                ? DAY_MONTH.format(checkIn)
                : DAY_MONTH_YEAR.format(checkIn);
        return start + " – " + DAY_MONTH_YEAR.format(checkOut);
    }

    /** A stay as a link choice or a linked outcome reads: {@code Fairfield Westbrook, 9 Dec – 11 Dec 2026}. */
    static String stay(StayChoice stay) {
        return stay.hotelName() + ", " + dates(stay.checkIn(), stay.checkOut());
    }

    static String when(Instant instant, ZoneId zone) {
        return RECEIVED.format(instant.atZone(zone));
    }

    private static List<String> details(HotelConfirmationRead read) {
        List<String> details = new ArrayList<>();
        if (!read.address().isBlank()) {
            details.add(read.address());
        }
        long nights = ChronoUnit.DAYS.between(read.checkIn(), read.checkOut());
        StringBuilder line = new StringBuilder(dates(read.checkIn(), read.checkOut()))
                .append(" · ").append(nights).append(nights == 1 ? " night" : " nights");
        LocalDateTime freeUntil = read.freeCancellationUntil();
        if (freeUntil != null) {
            line.append(" · Free cancellation until ")
                    .append(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH).format(freeUntil));
        }
        details.add(line.toString());
        return details;
    }

    /** The sender as every hotel-email surface names it: {@code IHG}, {@code Marriott}. */
    static String senderName(HotelEmailSender sender) {
        return WORDS.sender(sender);
    }

    private static final HotelEmailWords WORDS = new HotelEmailWords();

    private static String sender(HotelEmailView view) {
        if (!view.senderAddress().isBlank()) {
            return view.senderAddress();
        }
        return view.senderName().isBlank() ? "an unknown sender" : view.senderName();
    }
}
