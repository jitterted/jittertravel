package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.GroundTransferDetailsView;
import dev.ted.jittertravel.application.OutdatedTransferEndpoint;
import dev.ted.jittertravel.domain.TransferSide;

import java.util.List;
import java.util.Optional;

/**
 * What the Change Ground Transfer form opens on (mockup {@code ChangeGroundTransfer.html} C, approved
 * 2026-11-27 as plan D2g): the ride's values, each end selected on the option it was picked from,
 * and a line under each end.
 * <p>
 * <strong>An end that is gone starts empty</strong>, because the thing is no longer one of the
 * choices; every other end stays selected. The line under an end says what happened to it, in
 * {@link OutdatedEndpointSentence#underTheEnd} words. An end that points at nothing (a ride planned
 * before endpoint sources) starts empty too and asks to be picked again, so a later change to it is
 * noticed. Once either end has a line, the other says "Unchanged."; with nothing wrong there is no
 * line at all, so the form reads as a plain edit form.
 */
public record ChangeGroundTransferForm(ChangeGroundTransferRequest request,
                                       EndLine originLine,
                                       EndLine destinationLine) {

    static ChangeGroundTransferForm of(GroundTransferDetailsView ride, List<OutdatedTransferEndpoint> outdated) {
        Optional<OutdatedTransferEndpoint> origin = on(TransferSide.ORIGIN, outdated);
        Optional<OutdatedTransferEndpoint> destination = on(TransferSide.DESTINATION, outdated);
        EndLine originLine = lineFor(origin, ride.originToken(), ride.origin());
        EndLine destinationLine = lineFor(destination, ride.destinationToken(), ride.destination());
        ChangeGroundTransferRequest request = new ChangeGroundTransferRequest(
                startsEmpty(origin) ? "" : ride.originToken(),
                startsEmpty(destination) ? "" : ride.destinationToken(),
                ride.mode(),
                ride.departsAt().toLocalDate(),
                ride.departsAt().toLocalTime(),
                ride.arrivesAt().toLocalTime());
        return new ChangeGroundTransferForm(request,
                unchangedBeside(originLine, destinationLine),
                unchangedBeside(destinationLine, originLine));
    }

    private static Optional<OutdatedTransferEndpoint> on(TransferSide side, List<OutdatedTransferEndpoint> outdated) {
        return outdated.stream().filter(end -> end.side() == side).findFirst();
    }

    private static boolean startsEmpty(Optional<OutdatedTransferEndpoint> outdated) {
        return outdated.map(end -> end.reason() instanceof OutdatedTransferEndpoint.EndpointGone).orElse(false);
    }

    private static EndLine lineFor(Optional<OutdatedTransferEndpoint> outdated, String token, String label) {
        if (outdated.isPresent()) {
            return EndLine.problem(OutdatedEndpointSentence.underTheEnd(outdated.get()));
        }
        if (token.isBlank()) {
            return EndLine.problem("Was " + label + ". Pick it again so a later change to it is noticed.");
        }
        return EndLine.NONE;
    }

    private static EndLine unchangedBeside(EndLine own, EndLine other) {
        return !own.shown() && other.shown() ? EndLine.hint("Unchanged.") : own;
    }
}
