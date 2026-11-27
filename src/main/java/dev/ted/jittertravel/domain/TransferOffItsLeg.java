package dev.ted.jittertravel.domain;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A ground transfer's times contradict a flight or train at one or both of its ends (D5 of
 * {@code docs/GroundTransferEndpointReferencesPlan.md}): it leaves before the leg it is picked up
 * from has landed, or reaches the leg it is dropped at after that leg has left. Carries every
 * contradiction, origin first, so the form can report both at once.
 */
public class TransferOffItsLeg extends RuntimeException {

    private final List<LegContradiction> contradictions;

    public TransferOffItsLeg(List<LegContradiction> contradictions) {
        super(contradictions.stream().map(LegContradiction::message).collect(Collectors.joining("; ")));
        this.contradictions = List.copyOf(contradictions);
    }

    public List<LegContradiction> contradictions() {
        return contradictions;
    }
}
