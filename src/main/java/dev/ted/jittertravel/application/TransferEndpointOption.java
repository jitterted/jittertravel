package dev.ted.jittertravel.application;

/**
 * One choice in a ground-transfer form's From or To select.
 *
 * @param prefillDate the moment's day, which picking the option fills into the Date input
 * @param prefillTime the moment's time, filled into that end's time input
 * @param firstDay    the first day the end covers ({@code yyyy-MM-dd}): a leg's one day, a stay's
 *                    check-in, an event's start. With {@code lastDay} it lets the Change form keep a
 *                    ride's date when a newly picked end still has it (D2g D).
 * @param lastDay     the last day it covers
 * @param leg         whether it is a flight or train leg, held to its time as well as its day
 */
public record TransferEndpointOption(String token, String label, String city,
                                     String prefillDate, String prefillTime,
                                     String firstDay, String lastDay, boolean leg) {

    public TransferEndpointOption {
        city = blankWhenNull(city);
        prefillDate = blankWhenNull(prefillDate);
        prefillTime = blankWhenNull(prefillTime);
        firstDay = blankWhenNull(firstDay);
        lastDay = blankWhenNull(lastDay);
    }

    /** An option covering only its moment's day, and not a leg: what a test needs when days do not matter. */
    public TransferEndpointOption(String token, String label, String city, String prefillDate, String prefillTime) {
        this(token, label, city, prefillDate, prefillTime, prefillDate, prefillDate, false);
    }

    private static String blankWhenNull(String value) {
        return value == null ? "" : value;
    }
}
