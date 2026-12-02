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
 * Reads a reservation confirmation sent by IHG (Holiday Inn and the other IHG brands) for a stay
 * booked on ihg.com. Read from a real email of 2026-12-01; the redacted copy is
 * {@code src/test/resources/booking-emails/ihg-confirmation-hand-forwarded.txt}.
 * <p>
 * Recognised by the sender ({@code …@tx.ihg.com}) and the subject, {@code Your reservation at
 * <hotel> is confirmed. #<number> - <date>}. What the body looks like as text:
 * <ul>
 *   <li>The address is the lines between {@code Address:} and {@code Front Desk:}, one fragment
 *       per line, each followed by a Google Maps link Gmail adds (a {@code <https://…>} line) and
 *       peppered with zero-width characters.</li>
 *   <li>{@code 9 Dec 2026 *- * 11 Dec 2026} for the dates, the asterisks being bold markers.</li>
 *   <li>{@code Check in 3:00 pm / Check out 11:00 am}.</li>
 *   <li>The free-cancellation deadline is a sentence the template wraps:
 *       {@code Canceling your reservation before 6:00 PM (local hotel time) on Thursday,
 *       3 December, 2026 will result in no charge.}</li>
 * </ul>
 * Hotel name, address, dates and confirmation number are required; the times, the deadline and the
 * total ({@code *Total charges} then {@code 334.92 USD}) are read when present.
 */
public class IhgConfirmationHandler implements HotelEmailHandler {

    private static final Pattern SUBJECT = Pattern.compile("^Your reservation at (.+) is confirmed\\.");
    private static final Pattern CONFIRMATION = Pattern.compile("Confirmation #\\s*([A-Za-z0-9]+)");
    private static final Pattern DATES = Pattern.compile(
            "(\\d{1,2} [A-Za-z]{3} \\d{4})\\s*\\*?\\s*-\\s*\\*?\\s*(\\d{1,2} [A-Za-z]{3} \\d{4})");
    private static final Pattern TIMES = Pattern.compile(
            "Check in\\s+(\\d{1,2}:\\d{2}\\s*[AaPp][Mm])\\s*/\\s*Check out\\s+(\\d{1,2}:\\d{2}\\s*[AaPp][Mm])");
    private static final Pattern TOTAL = Pattern.compile("Total charges\\s+(\\d[\\d,]*(?:\\.\\d+)?)\\s+([A-Z]{3})\\b");
    private static final Pattern FREE_CANCELLATION = Pattern.compile(
            "Canceling your reservation before (\\d{1,2}:\\d{2} [AaPp][Mm]) \\(local hotel time\\) on "
            + "[A-Za-z]+, (\\d{1,2} [A-Za-z]+, \\d{4}) will result in no charge");

    private static final DateTimeFormatter DAY_MONTH_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_FULL_MONTH_YEAR =
            DateTimeFormatter.ofPattern("d MMMM, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = new DateTimeFormatterBuilder()
            .parseCaseInsensitive().appendPattern("h:mm a").toFormatter(Locale.ENGLISH);

    @Override
    public Optional<HotelConfirmation> read(OriginalEmail email) {
        Matcher subject = SUBJECT.matcher(email.subject());
        if (!email.sentFrom("ihg.com") || !subject.find()) {
            return Optional.empty();
        }
        String text = email.flattened();
        Matcher confirmation = CONFIRMATION.matcher(text);
        Matcher dates = DATES.matcher(text);
        String address = address(email.lines());
        if (!confirmation.find() || !dates.find() || address.isEmpty()) {
            return Optional.empty();
        }
        try {
            Matcher times = TIMES.matcher(text);
            boolean timesFound = times.find();
            return Optional.of(new HotelConfirmation(
                    HotelEmailSender.IHG,
                    subject.group(1),
                    address,
                    LocalDate.parse(dates.group(1), DAY_MONTH_YEAR),
                    LocalDate.parse(dates.group(2), DAY_MONTH_YEAR),
                    timesFound ? clock(times.group(1)) : null,
                    timesFound ? clock(times.group(2)) : null,
                    confirmation.group(1),
                    freeCancellationUntil(text),
                    total(text)));
        } catch (DateTimeParseException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * The fragments between {@code Address:} and {@code Front Desk:}, links dropped, joined with a
     * space: {@code 1200 Harbor View Road, Lindenfeld, CA 92000 United States}.
     */
    private static String address(List<String> lines) {
        int start = lines.indexOf("Address:");
        if (start < 0) {
            return "";
        }
        List<String> fragments = new ArrayList<>();
        for (String line : lines.subList(start + 1, lines.size())) {
            if (line.equals("Front Desk:")) {
                return String.join(" ", fragments);
            }
            if (!line.startsWith("<")) {
                fragments.add(line);
            }
        }
        return ""; // no end marker: the template has changed, so do not guess where the address stops
    }

    /** {@code *Total charges} then {@code 334.92 USD}, the asterisk a bold marker; null when absent. */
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
        return LocalDate.parse(deadline.group(2), DAY_FULL_MONTH_YEAR).atTime(clock(deadline.group(1)));
    }

    private static LocalTime clock(String time) {
        return LocalTime.parse(time.replaceAll("\\s+", " ").replaceAll("(\\d)([AaPp])", "$1 $2"), CLOCK);
    }
}
