package dev.ted.jittertravel.web;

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
 * @param recognised  whether a handler read it
 * @param chip        {@code Confirmation}, {@code Cancellation} or {@code Not recognised}
 * @param title       the hotel's name, or the subject when nothing was read
 * @param details     the address, then the dates line; empty when nothing was read
 * @param origin      who it came from and when it arrived
 * @param senderLabel short name for sentences: {@code the IHG email}
 */
public record HotelEmailCard(
        String bookingEmailId,
        boolean recognised,
        String chip,
        String title,
        List<String> details,
        String origin,
        String senderLabel
) {

    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter RECEIVED = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH);

    public HotelEmailCard {
        details = List.copyOf(details);
    }

    /** {@code zone} is the viewer's, for when the email arrived; the stay's dates are the hotel's own. */
    public static HotelEmailCard of(HotelEmailView view, ZoneId zone) {
        String id = view.bookingEmailId().id().toString();
        String received = "received " + RECEIVED.format(view.receivedAt().atZone(zone));
        if (view.cancellationRead().isPresent()) {
            HotelCancellationRead read = view.cancellationRead().get();
            return new HotelEmailCard(id, true, "Cancellation", read.hotelName(), List.of(cancellationLine(read)),
                    "via " + senderName(read.sender()) + " · " + received, senderName(read.sender()));
        }
        return view.confirmationRead()
                .map(read -> new HotelEmailCard(id, true, "Confirmation", read.hotelName(), details(read),
                        "via " + senderName(read.sender()) + " · " + received, senderName(read.sender())))
                .orElseGet(() -> new HotelEmailCard(id, false, "Not recognised",
                        view.subject().isBlank() ? "(no subject)" : view.subject(),
                        List.of(),
                        "from " + sender(view) + " · " + received,
                        sender(view)));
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

    /**
     * {@code 9 Dec – 11 Dec 2026 · Confirmation 0X1234ABCD · Cancellation 0C5678WXYZ}: the dates say
     * which stay in words, the confirmation number is what it is matched by, the cancellation number
     * what to quote to the hotel. No address: a cancellation is matched by number, not place.
     */
    private static String cancellationLine(HotelCancellationRead read) {
        StringBuilder line = new StringBuilder(dates(read.checkIn(), read.checkOut()));
        if (!read.confirmationNumber().isBlank()) {
            line.append(" · Confirmation ").append(read.confirmationNumber());
        }
        if (!read.cancellationNumber().isBlank()) {
            line.append(" · Cancellation ").append(read.cancellationNumber());
        }
        return line.toString();
    }

    private static List<String> details(HotelConfirmationRead read) {
        List<String> details = new ArrayList<>();
        if (!read.address().isBlank()) {
            details.add(read.address());
        }
        long nights = ChronoUnit.DAYS.between(read.checkIn(), read.checkOut());
        StringBuilder line = new StringBuilder(dates(read.checkIn(), read.checkOut()))
                .append(" · ").append(nights).append(nights == 1 ? " night" : " nights");
        if (!read.confirmationNumber().isBlank()) {
            line.append(" · Confirmation ").append(read.confirmationNumber());
        }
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
        return switch (sender) {
            case IHG -> "IHG";
            case MARRIOTT -> "Marriott";
        };
    }

    private static String sender(HotelEmailView view) {
        if (!view.senderAddress().isBlank()) {
            return view.senderAddress();
        }
        return view.senderName().isBlank() ? "an unknown sender" : view.senderName();
    }
}
