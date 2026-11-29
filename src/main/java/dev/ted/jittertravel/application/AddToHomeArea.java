package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.AddPlaceToHomeArea;

import java.time.Instant;
import java.util.UUID;

/**
 * Records that a place is in Ted's home area (docs/HomeAreaPlan.md D1/D2), through
 * {@link CommandExecutor} like every write. No fold: nothing in the stream can make adding a place
 * wrong, so this is an internal action rather than a decided command.
 * <p>
 * {@code commandId} and {@code addedAt} are captured at the boundary; this service reads no clock
 * and mints no ids of its own.
 */
public class AddToHomeArea {

    private final CommandExecutor commandExecutor;

    public AddToHomeArea(CommandExecutor commandExecutor) {
        this.commandExecutor = commandExecutor;
    }

    public void add(UUID commandId, String place, Instant addedAt) {
        AddPlaceToHomeArea command = new AddPlaceToHomeArea(place, addedAt);
        commandExecutor.appendEvents(commandId, command, command.events());
    }
}
