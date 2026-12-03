package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelConfirmation;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a reservation confirmation sent by Marriott (Fairfield and the other Marriott brands) for a
 * stay booked on marriott.com. Read from a real email of 2026-12-01; the redacted copy is
 * {@code src/test/resources/booking-emails/marriott-confirmation-hand-forwarded.txt}.
 * <p>
 * Recognized by the sender ({@code reservations@res-marriott.com}) and the subject,
 * {@code Reservation Confirmation #<number> for <hotel>}. What the body looks like as text:
 * <ul>
 *   <li>The address follows {@code [image: Address]} on one line, wrapping onto the next, with
 *       <strong>no separator between street and city</strong>
 *       ({@code 400 West Example Boulevard Westbrook, California 92001 USA}). It is kept whole; Ted
 *       splits it with Parse on {@code /book-hotel}.</li>
 *   <li>{@code Check-In}, then the date ({@code Wed, Dec 09, 2026}) and the time
 *       ({@code 03:00 PM}) on the next two lines; the same for {@code Check-Out}.</li>
 *   <li>{@code FREE cancellation until 05:59 PM hotel time on Mon, 07 Dec, 2026.}</li>
 * </ul>
 * Hotel name, address, dates and confirmation number are required; the times, the deadline and the
 * total ({@code Total for Stay 397.40 USD}) are read when present.
 */
public class MarriottConfirmationHandler implements HotelEmailHandler {

    private static final Pattern SUBJECT = Pattern.compile("^Reservation Confirmation #\\s*([A-Za-z0-9]+) for (.+)$");
    private static final String ADDRESS_LABEL = "[image: Address]";
    private static final Pattern TOTAL = Pattern.compile("Total for Stay\\s+(\\d[\\d,]*(?:\\.\\d+)?)\\s+([A-Z]{3})\\b");
    private static final Pattern FREE_CANCELLATION = Pattern.compile(
            "FREE cancellation until (\\d{1,2}:\\d{2} [AaPp][Mm]) hotel time on [A-Za-z]{3}, (\\d{1,2} [A-Za-z]{3}, \\d{4})");

    private static final DateTimeFormatter WEEKDAY_MONTH_DAY_YEAR =
            DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("h:mm a").toFormatter(Locale.ENGLISH);

    @Override
    public Optional<HotelConfirmation> read(OriginalEmail email) {
        Matcher subject = SUBJECT.matcher(email.subject());
        if (!(email.sentFrom("res-marriott.com") || email.sentFrom("marriott.com")) || !subject.matches()) {
            return Optional.empty();
        }
        List<String> lines = email.lines();
        String address = address(lines);
        int checkIn = lines.indexOf("Check-In");
        int checkOut = lines.indexOf("Check-Out");
        if (address.isEmpty() || checkIn < 0 || checkOut < 0
            || checkIn + 1 >= lines.size() || checkOut + 1 >= lines.size()) {
            return Optional.empty();
        }
        try {
            return Optional.of(new HotelConfirmation(
                    HotelEmailSender.MARRIOTT,
                    subject.group(2),
                    address,
                    LocalDate.parse(lines.get(checkIn + 1), WEEKDAY_MONTH_DAY_YEAR),
                    LocalDate.parse(lines.get(checkOut + 1), WEEKDAY_MONTH_DAY_YEAR),
                    timeAfter(lines, checkIn + 1),
                    timeAfter(lines, checkOut + 1),
                    subject.group(1),
                    freeCancellationUntil(email.flattened()),
                    total(email.flattened())));
        } catch (DateTimeParseException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * The first {@code [image: Address]} line, and the lines after it up to the next
     * {@code [image: …]}: the template prints the hotel block twice, and both say the same.
     */
    private static String address(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(ADDRESS_LABEL)) {
                List<String> fragments = new ArrayList<>();
                fragments.add(lines.get(i).substring(ADDRESS_LABEL.length()).trim());
                for (String next : lines.subList(i + 1, lines.size())) {
                    if (next.startsWith("[image:")) {
                        break;
                    }
                    if (!next.startsWith("<")) { // the Google Maps link Gmail adds after an address
                        fragments.add(next);
                    }
                }
                return String.join(" ", fragments).trim();
            }
        }
        return "";
    }

    /** The clock time on the line after a date, or {@code null} when that line is not one. */
    private static LocalTime timeAfter(List<String> lines, int dateLine) {
        if (dateLine + 1 >= lines.size()) {
            return null;
        }
        try {
            return LocalTime.parse(lines.get(dateLine + 1), CLOCK);
        } catch (DateTimeParseException notATime) {
            return null;
        }
    }

    /** {@code Total for Stay 397.40 USD}; null when absent. */
    private static StayTotal total(String text) {
        Matcher total = TOTAL.matcher(text);
        if (!total.find()) {
            return null;
        }
        return new StayTotal(new BigDecimal(total.group(1).replace(",", "")), total.group(2));
    }

    private static LocalDateTime freeCancellationUntil(String text) {
        Matcher deadline = FREE_CANCELLATION.matcher(text);
        if (!deadline.find()) {
            return null;
        }
        return LocalDate.parse(deadline.group(2), DAY_MONTH_YEAR).atTime(LocalTime.parse(deadline.group(1), CLOCK));
    }
}
