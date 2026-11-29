package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.AddPlaceToHomeArea;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.PlaceAddedToHomeArea;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddToHomeAreaTest {

    private static final Instant ADDED_AT = Instant.parse("2026-11-28T18:00:00Z");

    private final RecordingCommandExecutor commandExecutor = new RecordingCommandExecutor();
    private final AddToHomeArea addToHomeArea = new AddToHomeArea(commandExecutor);

    @Test
    void appendsThePlaceWithTheTimeItWasAdded() {
        UUID commandId = UUID.randomUUID();

        addToHomeArea.add(commandId, "Redwood Shores", ADDED_AT);

        assertThat(commandExecutor.appended)
                .containsExactly(new PlaceAddedToHomeArea("Redwood Shores", ADDED_AT));
        assertThat(commandExecutor.commandId)
                .isEqualTo(commandId);
        assertThat(commandExecutor.commandRecord)
                .isEqualTo(new AddPlaceToHomeArea("Redwood Shores", ADDED_AT));
    }

    @Test
    void aBlankPlaceWritesNothing() {
        assertThatThrownBy(() -> addToHomeArea.add(UUID.randomUUID(), "", ADDED_AT))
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
