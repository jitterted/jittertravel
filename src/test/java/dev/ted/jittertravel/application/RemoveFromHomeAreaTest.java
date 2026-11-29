package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.PlaceRemovedFromHomeArea;
import dev.ted.jittertravel.domain.RemovePlaceFromHomeArea;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RemoveFromHomeAreaTest {

    private static final Instant REMOVED_AT = Instant.parse("2026-11-28T19:00:00Z");

    private final RecordingCommandExecutor commandExecutor = new RecordingCommandExecutor();
    private final RemoveFromHomeArea removeFromHomeArea = new RemoveFromHomeArea(commandExecutor);

    @Test
    void appendsTheRemovalWithTheTimeItHappened() {
        UUID commandId = UUID.randomUUID();

        removeFromHomeArea.remove(commandId, "Redwood Shores", REMOVED_AT);

        assertThat(commandExecutor.appended)
                .containsExactly(new PlaceRemovedFromHomeArea("Redwood Shores", REMOVED_AT));
        assertThat(commandExecutor.commandId)
                .isEqualTo(commandId);
        assertThat(commandExecutor.commandRecord)
                .isEqualTo(new RemovePlaceFromHomeArea("Redwood Shores", REMOVED_AT));
    }

    @Test
    void aBlankPlaceWritesNothing() {
        assertThatThrownBy(() -> removeFromHomeArea.remove(UUID.randomUUID(), "", REMOVED_AT))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(commandExecutor.appended)
                .isEmpty();
    }

    /** A spy: the tests assert on what it records. */
    private static final class RecordingCommandExecutor extends CommandExecutor {
        private final List<Event> appended = new ArrayList<>();
        private UUID commandId;
        private Object commandRecord;

        RecordingCommandExecutor() {
            super(null, null);
        }

        @Override
        public void appendEvents(UUID commandId, Object commandRecord, Stream<? extends Event> events) {
            this.commandId = commandId;
            this.commandRecord = commandRecord;
            appended.addAll(events.toList());
        }
    }
}
