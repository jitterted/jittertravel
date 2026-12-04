package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.DecisionContext;
import dev.ted.jittertravel.domain.DomainCommand;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.infrastructure.EventStore;
import dev.ted.jittertravel.infrastructure.PostgresPersister;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommandExecutorTest {

    private static final UUID COMMAND_ID = UUID.randomUUID();

    @Mock PostgresPersister persister;
    @Mock EventStore eventStore;

    private record TestContext() implements DecisionContext {}

    private record TestEvent() implements Event {}

    @Test
    void persistsCommandAsPendingBeforeExecutingThenAppendsEvents() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        DomainCommand<TestContext> command = _ -> Stream.of(new TestEvent());

        executor.execute(COMMAND_ID, "request", new TestContext(), command);

        InOrder inOrder = inOrder(persister, eventStore);
        // The DomainCommand is the logged payload, never the web-layer request: the command
        // carries the resolved subject, so the row cannot name nothing.
        inOrder.verify(persister).saveCommand(COMMAND_ID, command);
        inOrder.verify(eventStore).append(any(), eq(COMMAND_ID));
        verify(persister, never()).markCommandFailed(any(), any(), any());
    }

    @Test
    void marksCommandFailedDomainAndDoesNotAppendWhenExecuteThrows() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        DomainCommand<TestContext> rejecting = _ -> {
            throw new IllegalArgumentException("departure not in future");
        };

        assertThatThrownBy(() -> executor.execute(COMMAND_ID, "request", new TestContext(), rejecting))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("departure not in future");

        // Written ahead, and it is the command that is written — a FAILED row still names its
        // subject.
        verify(persister).saveCommand(COMMAND_ID, rejecting);
        verify(persister).markCommandFailed(COMMAND_ID, "FAILED_DOMAIN", "departure not in future");
        verify(eventStore, never()).append(any(), any());
    }

    @Test
    void marksCommandFailedPersistWhenAppendThrows() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        DomainCommand<TestContext> command = _ -> Stream.of(new TestEvent());
        willThrow(new RuntimeException("db down"))
                .given(eventStore).append(any(), eq(COMMAND_ID));

        assertThatThrownBy(() -> executor.execute(COMMAND_ID, "request", new TestContext(), command))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("db down");

        verify(persister).markCommandFailed(COMMAND_ID, "FAILED_PERSIST", "db down");
    }

    @Test
    void appendEventsPathSavesPendingThenAppends() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);

        executor.appendEvents(COMMAND_ID, "record", Stream.of(new TestEvent()));

        InOrder inOrder = inOrder(persister, eventStore);
        inOrder.verify(persister).saveCommand(COMMAND_ID, "record");
        inOrder.verify(eventStore).append(any(), eq(COMMAND_ID));
    }

    /**
     * Read-only mode can engage while the database is still writable (startup replay can fail for a
     * data reason), so nothing downstream stops the write — the executor has to. Guarding here
     * rather than in each controller is what makes the rule hold for imports too.
     */
    @Test
    void executeWritesNothingInReadOnlyMode() {
        given(eventStore.isReadOnly()).willReturn(true);
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        DomainCommand<TestContext> command = _ -> Stream.of(new TestEvent());

        assertThatThrownBy(() -> executor.execute(COMMAND_ID, "request", new TestContext(), command))
                .isInstanceOf(ReadOnlyModeException.class);

        verify(persister, never()).saveCommand(any(), any());
        verify(eventStore, never()).append(any(), any());
    }

    @Test
    void externalActionRunsOnlyAfterTheCommandIsPersistedPending() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        ExternalAction action = () -> {
            // Ordering is the whole reason the method exists: if the row is not already written
            // when the I/O runs, this verification fails inside the action.
            verify(persister).saveCommand(COMMAND_ID, "record");
            verify(eventStore, never()).append(any(), any());
            return Stream.of(new TestEvent());
        };

        executor.executeExternalAction(COMMAND_ID, "record", action);

        InOrder inOrder = inOrder(persister, eventStore);
        inOrder.verify(persister).saveCommand(COMMAND_ID, "record");
        inOrder.verify(eventStore).append(any(), eq(COMMAND_ID));
        verify(persister, never()).markCommandFailed(any(), any(), any());
    }

    @Test
    void aThrowingExternalActionLeavesAFailedSendRowAndAppendsNothing() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        ExternalAction failing = () -> {
            throw new IllegalStateException("Brevo returned 502");
        };

        assertThatThrownBy(() -> executor.executeExternalAction(COMMAND_ID, "record", failing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Brevo returned 502");

        verify(persister).saveCommand(COMMAND_ID, "record");
        verify(persister).markCommandFailed(COMMAND_ID, "FAILED_SEND", "Brevo returned 502");
        verify(eventStore, never()).append(any(), any());
    }

    @Test
    void anExternalActionWhoseOutcomeIsUnknownLeavesAnUnconfirmedRowNotAFailedOne() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        ExternalAction noAnswer = () -> {
            throw new ExternalActionOutcomeUnknown("Read timed out", null);
        };

        assertThatThrownBy(() -> executor.executeExternalAction(COMMAND_ID, "record", noAnswer))
                .isInstanceOf(ExternalActionOutcomeUnknown.class);

        verify(persister).markCommandFailed(COMMAND_ID, "SEND_UNCONFIRMED", "Read timed out");
        verify(eventStore, never()).append(any(), any());
    }

    @Test
    void anAppendFailureAfterASuccessfulExternalActionIsMarkedFailedPersist() {
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        willThrow(new RuntimeException("db down"))
                .given(eventStore).append(any(), eq(COMMAND_ID));

        assertThatThrownBy(() -> executor.executeExternalAction(COMMAND_ID, "record",
                () -> Stream.of(new TestEvent())))
                .hasMessage("db down");

        verify(persister).markCommandFailed(COMMAND_ID, "FAILED_PERSIST", "db down");
    }

    @Test
    void externalActionWritesNothingAndRunsNothingInReadOnlyMode() {
        given(eventStore.isReadOnly()).willReturn(true);
        CommandExecutor executor = new CommandExecutor(persister, eventStore);
        boolean[] ran = {false};

        assertThatThrownBy(() -> executor.executeExternalAction(COMMAND_ID, "record", () -> {
            ran[0] = true;
            return Stream.of(new TestEvent());
        })).isInstanceOf(ReadOnlyModeException.class);

        verify(persister, never()).saveCommand(any(), any());
        verify(eventStore, never()).append(any(), any());
        assertThat(ran[0])
                .as("the action must not run — it would send the mail")
                .isFalse();
    }

    @Test
    void appendEventsWritesNothingInReadOnlyMode() {
        given(eventStore.isReadOnly()).willReturn(true);
        CommandExecutor executor = new CommandExecutor(persister, eventStore);

        assertThatThrownBy(() -> executor.appendEvents(COMMAND_ID, "record", Stream.of(new TestEvent())))
                .isInstanceOf(ReadOnlyModeException.class);

        verify(persister, never()).saveCommand(any(), any());
        verify(eventStore, never()).append(any(), any());
    }
}
