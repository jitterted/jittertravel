package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferId;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.GroundTransferSnapshot;
import dev.ted.jittertravel.infrastructure.EventStreamConsumer;
import dev.ted.jittertravel.infrastructure.StoredEvent;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Projects {@link GroundTransferPlanned} into the owner's full {@link CalendarEntry}: the route as
 * Ted knows it ({@code DEN → Marriott Lone Tree}), and the times — with the mode as the title
 * instead, when one was recorded (see {@link #subtitle}). Naming the same journey a second time as
 * cities was noise on the entry (Ted, 2026-08-20).
 * <p>
 * The publishable form of the route ({@code DEN → Lone Tree, CO, US}) used to ride along here as a
 * field no renderer read, because the redactor could not derive a city from a hotel name.
 * {@link PublicCalendarProjector} builds it from the event itself, so this projector no longer
 * carries anything on the public calendar's behalf.
 */
public class GroundTransferCalendarProjector implements EventStreamConsumer {

    /**
     * Leads the title, as the plane leads a flight's and the train a train's. Only the title: the
     * publishable route is a subtitle line, and flights and trains put no icon on theirs either.
     */
    private static final String TAXI = "🚕 ";

    private final Map<GroundTransferId, CalendarEntry> entries = new ConcurrentHashMap<>();
    private final TransferEndpointLabel label = new TransferEndpointLabel();

    @Override
    public void handle(Stream<StoredEvent> eventStream) {
        eventStream.forEach(storedEvent -> {
            switch (storedEvent.payload()) {
                case GroundTransferPlanned e -> entries.put(e.groundTransferId(), toEntry(e));
                case GroundTransferChanged e -> entries.put(e.groundTransferId(), toEntry(e));
                // A hard removal: a cancelled transfer leaves the calendar entirely, for every
                // viewer. There is no "cancelled" rendering to keep.
                case GroundTransferCancelled e -> entries.remove(e.groundTransferId());
                default -> { /* not a ground-transfer event */ }
            }
        });
    }

    private CalendarEntry toEntry(GroundTransferSnapshot e) {
        // Bucketed on the transfer-zone local day; both ends share one zone, so a transfer is
        // normally a single day column.
        String route = route(label.ownerLabel(e.originAirportCode(), e.originName(), e.origin()),
                             label.ownerLabel(e.destinationAirportCode(), e.destinationName(), e.destination()));
        return new CalendarEntry(
                e.departsAt().localDateTime(),
                e.arrivesAt().localDateTime(),
                TAXI + (e.mode().isBlank() ? route : e.mode()),
                subtitle(e, route),
                // Change and cancel, as every bookable kind has. The renderer gates both on isOwner,
                // and neither is ever built for the public calendar.
                new EntryDetails.GroundTransfer(
                        "/ground-transfers/" + e.groundTransferId().id() + "/change",
                        "/ground-transfers/" + e.groundTransferId().id() + "/cancel")
        );
    }

    /**
     * The times, and below them the route — when the mode has taken the title. How the hop is made
     * (the bus, the subway line, "taxi") is what Ted needs to act on, so a recorded mode leads and
     * the route it serves drops under the times (Ted, 2026-10-10). A transfer with no mode keeps
     * the route as its title and reads exactly as it did before the field existed.
     * <p>
     * All of it is the owner's alone: {@link PublicCalendarProjector} builds its own transfer
     * entry straight from the event and reads neither the times nor the mode.
     */
    private List<SubtitleLine> subtitle(GroundTransferSnapshot e, String route) {
        SubtitleLine when = new SubtitleLine.Range(e.departsAt(), e.arrivesAt());
        return e.mode().isBlank()
                ? List.of(when)
                : List.of(when, new SubtitleLine.Text(route));
    }

    /** A spaced arrow, so the browser can wrap a long route rather than widening the day column. */
    private String route(String from, String to) {
        return from + " → " + to;
    }

    public List<CalendarEntry> entries() {
        return entries.values().stream()
                .sorted(Comparator.comparing(CalendarEntry::start))
                .toList();
    }
}
