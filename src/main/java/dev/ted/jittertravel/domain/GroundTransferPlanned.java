package dev.ted.jittertravel.domain;

/**
 * A short hop with no booking — the taxi from the airport to the hotel, the subway back — has been
 * planned. It exists to fill a missing-travel gap: it enters the schedule timeline as a movement,
 * exactly as a flight or a train leg does. See {@code docs/archived/GroundTransferPlan.md}.
 * <p>
 * <strong>Flat, not a sealed {@code TransferPoint} hierarchy.</strong> A sealed
 * {@code AirportPoint | PlacePoint} reads better, but a polymorphic record inside an event payload
 * needs Jackson type information in the stored JSON, and every stored payload is a compatibility
 * commitment. Two {@code String}s and an {@link Address} per end cost nothing at rest.
 * <p>
 * The privacy split is per field, and the redactor's rule is simple: <em>if the airport code is
 * non-blank, publish the code; otherwise publish city / region / country.</em> The
 * {@code originName}/{@code destinationName} (a hotel name) and the street are <strong>never</strong>
 * published — see the redaction rules in CLAUDE.md.
 * <p>
 * Both {@link Address}es are <strong>snapshots</strong>, copied at submit time: changing the hotel
 * later must not silently rewrite a transfer already recorded.
 * <p>
 * <strong>{@code mode} is free text, and it is private.</strong> How the hop is made has no closed
 * set of values — a subway line, a hotel shuttle, a friend's car, on foot — so an enum would end in
 * an {@code OTHER} plus this same field. It does <em>not</em> reopen D12 (no free-text endpoints):
 * an endpoint has to resolve to an address and a zone, whereas the mode resolves to nothing and
 * nothing branches on it. Blank means "not recorded". It never reaches the anonymous calendar:
 * a line name is a service identifier, like a train's {@code serviceId}, and "Susan is driving" is
 * a third party — {@code PublicCalendarProjector} does not read this field.
 * <p>
 * <strong>{@code originSource}/{@code destinationSource} say what each end was picked from</strong>
 * (see {@link EndpointSource}), so a transfer can be reported when the hotel, leg or event at one of
 * its ends is cancelled or moves. Additive, like {@code mode}: a payload stored before them binds
 * null, read as {@link EndpointSource#NONE}. They are private too — a booking id would tie a public
 * transfer to a private hotel — and {@code PublicCalendarProjector} does not read them.
 * <p>
 * <strong>{@code originTimeAsPlanned}/{@code destinationTimeAsPlanned} are the moments the ride was
 * planned around</strong> (D2b): a leg's arrival or departure, an event's end (ride from it) or start
 * (ride to it). A move of more than two hours from them is reported. {@code null} for a hotel (held
 * to its days, never a time), a bare airport, and every payload stored before them, which is then
 * never checked for a move. Private like the sources: a clock time of a booking is exactly what the
 * anonymous calendar must not show.
 */
public record GroundTransferPlanned(
        GroundTransferId groundTransferId,
        String originAirportCode,
        String originName,
        Address origin,
        String destinationAirportCode,
        String destinationName,
        Address destination,
        ZonedTimestamp departsAt,
        ZonedTimestamp arrivesAt,
        String mode,
        EndpointSource originSource,
        EndpointSource destinationSource,
        ZonedTimestamp originTimeAsPlanned,
        ZonedTimestamp destinationTimeAsPlanned
) implements Event, GroundTransferSnapshot {
    public GroundTransferPlanned {
        originAirportCode = blankWhenNull(originAirportCode);
        originName = blankWhenNull(originName);
        destinationAirportCode = blankWhenNull(destinationAirportCode);
        destinationName = blankWhenNull(destinationName);
        // Null only ever arrives from a stored payload written before the field existed, which is
        // an unrecorded mode. Whitespace is left alone here on purpose: mode is free text nothing
        // compares, so a stray space costs nothing. The fields that *are* compared normalize
        // themselves — see Address, which both endpoints are.
        mode = blankWhenNull(mode);
        // Same story: null is a payload from before the sources existed, which points at nothing.
        originSource = originSource == null ? EndpointSource.NONE : originSource;
        destinationSource = destinationSource == null ? EndpointSource.NONE : destinationSource;
    }

    /**
     * Convenience overload for call sites that are not about endpoint sources: both ends point at
     * nothing. Not used by Jackson, which binds through the canonical constructor.
     */
    public GroundTransferPlanned(GroundTransferId groundTransferId,
                                 String originAirportCode, String originName, Address origin,
                                 String destinationAirportCode, String destinationName, Address destination,
                                 ZonedTimestamp departsAt, ZonedTimestamp arrivesAt, String mode) {
        this(groundTransferId, originAirportCode, originName, origin,
             destinationAirportCode, destinationName, destination, departsAt, arrivesAt, mode,
             EndpointSource.NONE, EndpointSource.NONE, null, null);
    }

    private static String blankWhenNull(String value) {
        return value == null ? "" : value;
    }
}
