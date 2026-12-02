package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelCancellation;
import dev.ted.jittertravel.domain.HotelEmailSender;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a reservation cancellation sent by Marriott for a stay booked on marriott.com. Read from a
 * real email of 2026-12-02, which arrived by the Gmail filter; the redacted copy is
 * {@code src/test/resources/booking-emails/marriott-cancellation-filter-forwarded.txt}.
 * <p>
 * Recognised by the sender ({@code reservations@res-marriott.com}) and the subject,
 * {@code Reservation Cancellation #<number> for <hotel>}. <strong>The subject's number is the
 * cancellation number</strong>, not the confirmation number, so the match key comes from the body.
 * Each value sits on the line after its label: {@code Cancellation Number:},
 * {@code Confirmation Number:}, {@code Check-In} and {@code Check-Out}, the dates written as in the
 * confirmation ({@code Wed, Dec 09, 2026}). All of them are required.
 */
public class MarriottCancellationHandler implements HotelEmailHandler {

    private static final Pattern SUBJECT = Pattern.compile("^Reservation Cancellation #\\s*([A-Za-z0-9]+) for (.+)$");
    private static final DateTimeFormatter WEEKDAY_MONTH_DAY_YEAR =
            DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH);

    @Override
    public Optional<HotelCancellation> read(OriginalEmail email) {
        Matcher subject = SUBJECT.matcher(email.subject());
        if (!(email.sentFrom("res-marriott.com") || email.sentFrom("marriott.com")) || !subject.matches()) {
            return Optional.empty();
        }
        List<String> lines = email.lines();
        Optional<String> cancellationNumber = after(lines, "Cancellation Number:");
        Optional<String> confirmationNumber = after(lines, "Confirmation Number:");
        Optional<String> checkIn = after(lines, "Check-In");
        Optional<String> checkOut = after(lines, "Check-Out");
        if (cancellationNumber.isEmpty() || confirmationNumber.isEmpty() || checkIn.isEmpty() || checkOut.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new HotelCancellation(
                    HotelEmailSender.MARRIOTT,
                    subject.group(2),
                    confirmationNumber.get(),
                    cancellationNumber.get(),
                    LocalDate.parse(checkIn.get(), WEEKDAY_MONTH_DAY_YEAR),
                    LocalDate.parse(checkOut.get(), WEEKDAY_MONTH_DAY_YEAR)));
        } catch (DateTimeParseException unreadable) {
            return Optional.empty();
        }
    }

    /** The line after the first line that is exactly {@code label}. */
    private static Optional<String> after(List<String> lines, String label) {
        int at = lines.indexOf(label);
        return at < 0 || at + 1 >= lines.size()
                ? Optional.empty()
                : Optional.of(lines.get(at + 1));
    }
}
