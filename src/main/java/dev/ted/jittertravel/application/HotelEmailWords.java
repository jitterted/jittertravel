package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.HotelEmailSender;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * How a waiting hotel email is named, in Ted's words (2026-12-02), wherever it is named: the
 * Schedule Problems card, its band and banner, and the morning reminder email (slice 3 of
 * {@code docs/BookingEmailReconciliationPlan.md}, approved 2026-12-03). One home, so the email and
 * the page cannot drift apart: "the wording is reused, never rewritten".
 * <p>
 * Presentation, which is why it is here and not in {@code domain}: {@code application} already
 * pre-formats views, and both {@code web} and the email in {@code infrastructure} can reach it.
 */
public class HotelEmailWords {

    private static final DateTimeFormatter NIGHT = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH);

    /** "Fairfield Westbrook — confirmation from Marriott". */
    public String confirmation(HotelEmailSender sender, String hotelName) {
        return hotelOf(hotelName) + " — confirmation from " + sender(sender);
    }

    /** "Motel One Altstadt — cancellation from Motel One". */
    public String cancellation(HotelEmailSender sender, String hotelName) {
        return hotelOf(hotelName) + " — cancellation from " + sender(sender);
    }

    /**
     * "“Your reservation has been cancelled” — not recognized from IHG": an email no handler read
     * has only its envelope, so the display name it came with, else its address.
     */
    public String notRecognized(String subject, String senderName, String senderAddress) {
        return "“" + (subject.isBlank() ? "(no subject)" : subject) + "” — not recognized from "
               + envelopeSender(senderName, senderAddress);
    }

    /** The sender as every hotel-email surface names it: {@code IHG}, {@code Marriott}. */
    public String sender(HotelEmailSender sender) {
        return switch (sender) {
            case IHG -> "IHG";
            case MARRIOTT -> "Marriott";
        };
    }

    /** "Wed, Dec 9 – Fri, Dec 11": check-in to check-out, as the hotel wrote them. */
    public String nights(LocalDate checkIn, LocalDate checkOut) {
        return checkIn.format(NIGHT) + " – " + checkOut.format(NIGHT);
    }

    private static String hotelOf(String hotelName) {
        return hotelName.isBlank() ? "A hotel" : hotelName;
    }

    private static String envelopeSender(String senderName, String senderAddress) {
        if (!senderName.isBlank()) {
            return senderName;
        }
        return senderAddress.isBlank() ? "an unknown sender" : senderAddress;
    }
}
