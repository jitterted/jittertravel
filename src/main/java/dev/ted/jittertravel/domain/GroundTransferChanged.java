package dev.ted.jittertravel.domain;

/**
 * A planned ground transfer was changed: a new end picked for one that was cancelled or moved, a
 * time corrected, the mode filled in (plan D6, {@code docs/GroundTransferEndpointReferencesPlan.md}).
 * <p>
 * <strong>A full snapshot</strong>, like {@link HotelChanged} and {@link TrainChanged}: every field
 * {@link GroundTransferPlanned} has, under the same {@link GroundTransferId}, so a read model simply
 * replaces what it held. The change form round-trips the mode and both sources for that reason; a
 * field the form forgot would be cleared here rather than kept.
 * <p>
 * Born with the shape {@link GroundTransferPlanned} has today (country codes, sources and times as
 * planned), so it starts at schema version 1 and no upcaster knows it. The privacy rules are
 * {@link GroundTransferPlanned}'s: {@code PublicCalendarProjector} reads the endpoints and the times
 * at day granularity, and never the names, the mode or the sources.
 */
public record GroundTransferChanged(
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
    public GroundTransferChanged {
        originAirportCode = blankWhenNull(originAirportCode);
        originName = blankWhenNull(originName);
        destinationAirportCode = blankWhenNull(destinationAirportCode);
        destinationName = blankWhenNull(destinationName);
        mode = blankWhenNull(mode);
        originSource = originSource == null ? EndpointSource.NONE : originSource;
        destinationSource = destinationSource == null ? EndpointSource.NONE : destinationSource;
    }

    private static String blankWhenNull(String value) {
        return value == null ? "" : value;
    }
}
