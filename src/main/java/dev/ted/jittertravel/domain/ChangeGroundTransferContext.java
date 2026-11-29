package dev.ted.jittertravel.domain;

/**
 * Decision facts for {@link ChangeGroundTransferCommand}, folded from the authoritative event
 * stream (R1 in {@code EventSourcingRulesHeuristics.md}).
 *
 * @param transferExists whether the transfer is planned and not cancelled. A change keeps it
 *                       planned, so a second change of the same ride is allowed.
 */
public record ChangeGroundTransferContext(
        boolean transferExists
) implements DecisionContext {
}
