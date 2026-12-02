package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.BookingIntent;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ZonedTimestamp;

import java.time.Instant;

/**
 * A booked hotel as shown on {@code /booked-hotels}.
 * <p>
 * {@code cancelBy} is the free-cancellation deadline ({@code null} when none was recorded), and
 * {@code cancelDeadlinePassed} says whether it is behind us. The flag is resolved in
 * {@link BookedHotelsProjector#views} rather than by the renderer because {@code now} enters at the
 * controller boundary and renderers take no clock. Both are display-only: a stay is cancellable at
 * any time no matter what the deadline says.
 * <p>
 * {@code locationForMatching} is the address field of the same name — the place the <em>schedule</em>
 * reasons about this stay in, which is not always {@code city} (a venue in a hamlet is matched to
 * the town everything else names). It is never displayed; it exists so the ground-transfer form can
 * preselect the stay a missing-travel gap is about, and a gap says Johannesberg where the address
 * says Rückersbach.
 * <p>
 * {@code cancelled} marks a stay that has been cancelled. Unlike every other hotel read model, this
 * one keeps a tombstone row rather than dropping the booking, so the list can show what happened;
 * {@code cancellationReason} is the free text from the cancellation ({@code ""} when none was
 * given).
 * <p>
 * {@code total} is what the stay costs according to the hotel email linked to it, {@code null}
 * when no linked email stated one. It sits under the deadline because the two answer "which of
 * these do I cancel, and by when" (mockup {@code docs/mockups/HotelBookingDetails.html}, D3).
 */
public record BookedHotelView(
        HotelBookingId hotelBookingId,
        String hotelName,
        String city,
        String locationForMatching,
        String qualifier,
        ZonedTimestamp checkIn,
        ZonedTimestamp checkOut,
        BookingIntent status,
        String mapsUrl,
        ZonedTimestamp cancelBy,
        boolean cancelDeadlinePassed,
        boolean cancelled,
        String cancellationReason,
        StayTotal total
) implements TemporalView, CancellableView {

    public BookedHotelView {
        if (cancellationReason == null) {
            cancellationReason = "";
        }
    }

    /** No total known. */
    public BookedHotelView(HotelBookingId hotelBookingId, String hotelName, String city,
                           String locationForMatching, String qualifier, ZonedTimestamp checkIn,
                           ZonedTimestamp checkOut, BookingIntent status, String mapsUrl,
                           ZonedTimestamp cancelBy, boolean cancelDeadlinePassed, boolean cancelled,
                           String cancellationReason) {
        this(hotelBookingId, hotelName, city, locationForMatching, qualifier, checkIn, checkOut, status,
                mapsUrl, cancelBy, cancelDeadlinePassed, cancelled, cancellationReason, null);
    }

    /** A copy carrying the total from the stay's linked email. */
    public BookedHotelView withTotal(StayTotal newTotal) {
        return new BookedHotelView(hotelBookingId, hotelName, city, locationForMatching, qualifier,
                checkIn, checkOut, status, mapsUrl, cancelBy, cancelDeadlinePassed, cancelled,
                cancellationReason, newTotal);
    }

    /**
     * A hotel stay is "upcoming" until the guest checks out — cancelled stays included, so a
     * cancellation you just made is visible in the default FUTURE view instead of only under ALL.
     * Each {@link ZonedTimestamp} keeps both the UTC instant (used here, so the FUTURE filter is
     * correct no matter where the hotel is or what zone the server runs in) and the entry zone
     * (used to render the wall-clock the traveler entered).
     */
    @Override
    public Instant relevantUntil() {
        return checkOut.utc();
    }

    /** A copy with the advisory deadline evaluated against {@code now}. */
    BookedHotelView withDeadlineEvaluatedAt(Instant now) {
        return new BookedHotelView(hotelBookingId, hotelName, city, locationForMatching, qualifier,
                checkIn, checkOut,
                status, mapsUrl, cancelBy,
                cancelBy != null && !now.isBefore(cancelBy.utc()),
                cancelled, cancellationReason, total);
    }

    /** A copy marked cancelled, carrying the reason the cancellation recorded. */
    BookedHotelView cancelledWith(String reason) {
        return new BookedHotelView(hotelBookingId, hotelName, city, locationForMatching, qualifier,
                checkIn, checkOut,
                status, mapsUrl, cancelBy, cancelDeadlinePassed,
                true, reason, total);
    }
}
