package dev.ted.jittertravel.domain;

/**
 * The whole ride as one event records it. Both {@link GroundTransferPlanned} and
 * {@link GroundTransferChanged} are full snapshots of a transfer under its id, so every read model
 * builds the same view from either, through this one type, and a field cannot be read from one and
 * forgotten on the other.
 * <p>
 * The accessors are the records' own components; nothing is computed here. See
 * {@link GroundTransferPlanned} for what each field means and which of them are private.
 */
public interface GroundTransferSnapshot {

    GroundTransferId groundTransferId();

    String originAirportCode();

    String originName();

    Address origin();

    String destinationAirportCode();

    String destinationName();

    Address destination();

    ZonedTimestamp departsAt();

    ZonedTimestamp arrivesAt();

    String mode();

    EndpointSource originSource();

    EndpointSource destinationSource();

    ZonedTimestamp originTimeAsPlanned();

    ZonedTimestamp destinationTimeAsPlanned();
}
