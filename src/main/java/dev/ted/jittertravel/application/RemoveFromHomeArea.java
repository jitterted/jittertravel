package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.RemovePlaceFromHomeArea;

import java.time.Instant;
import java.util.UUID;

/**
 * Records that a place is no longer in Ted's home area (docs/HomeAreaPlan.md D4), through
 * {@link CommandExecutor}. No fold, for the same reason as {@link AddToHomeArea}: nothing in the
 * stream can make removing a place wrong.
 * <p>
 * {@code commandId} and {@code removedAt} are captured at the boundary.
 */
public class RemoveFromHomeArea {

    private final CommandExecutor commandExecutor;

    public RemoveFromHomeArea(CommandExecutor commandExecutor) {
        this.commandExecutor = commandExecutor;
    }

    public void remove(UUID commandId, String place, Instant removedAt) {
        RemovePlaceFromHomeArea command = new RemovePlaceFromHomeArea(place, removedAt);
        commandExecutor.appendEvents(commandId, command, command.events());
    }
}
