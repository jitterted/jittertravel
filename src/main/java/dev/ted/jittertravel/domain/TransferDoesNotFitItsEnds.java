package dev.ted.jittertravel.domain;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A ground transfer does not fit what is at one or both of its ends
 * ({@code docs/GroundTransferEndpointReferencesPlan.md}):
 * <ul>
 *   <li>its times contradict a flight or train (D5): it leaves before the leg it is picked up from
 *       has landed, or reaches the leg it is dropped at after that leg has left; or</li>
 *   <li>its day is not one of a hotel's or event's own days (Ted, 2026-11-27).</li>
 * </ul>
 * Carries every problem at both ends, origin first, so the form reports them all at once. The two
 * kinds land on different inputs (a time, or the endpoint), so at most one problem reaches any input.
 */
public class TransferDoesNotFitItsEnds extends RuntimeException {

    private final List<LegContradiction> contradictions;
    private final List<RideOutsideEndpointDays> daysOutside;

    public TransferDoesNotFitItsEnds(List<LegContradiction> contradictions,
                                     List<RideOutsideEndpointDays> daysOutside) {
        super(Stream.concat(
                        contradictions.stream().map(LegContradiction::message),
                        daysOutside.stream().map(outside -> outside.side() + " " + outside.kind()
                                + " is " + outside.firstDay() + " to " + outside.lastDay()))
                .collect(Collectors.joining("; ")));
        this.contradictions = List.copyOf(contradictions);
        this.daysOutside = List.copyOf(daysOutside);
    }

    /** Only the times contradict a leg. */
    public TransferDoesNotFitItsEnds(List<LegContradiction> contradictions) {
        this(contradictions, List.of());
    }

    public List<LegContradiction> contradictions() {
        return contradictions;
    }

    public List<RideOutsideEndpointDays> daysOutside() {
        return daysOutside;
    }
}
