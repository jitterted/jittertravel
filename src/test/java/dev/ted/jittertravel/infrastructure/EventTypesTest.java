package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.domain.ConferenceAttendanceDeclined;
import dev.ted.jittertravel.domain.ConferencePlanned;
import dev.ted.jittertravel.domain.Event;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.PrivateEventPlanned;
import dev.ted.jittertravel.domain.TrainBooked;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;

import static org.assertj.core.api.Assertions.assertThat;

class EventTypesTest {

    /**
     * Every {@link Event} must be registered, otherwise it would persist (or fail to resolve) by a
     * physical class name and silently break replay the moment the class is renamed or moved. This
     * turns "remembered to add the registry line for a new event" from discipline into a failing
     * build. Scans the {@code domain} package only — that is where production events live; test-only
     * Event records elsewhere are deliberately out of scope.
     */
    @Test
    void everyDomainEventIsRegistered() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AssignableTypeFilter(Event.class));

        for (var candidate : scanner.findCandidateComponents("dev.ted.jittertravel.domain")) {
            Class<?> clazz = Class.forName(candidate.getBeanClassName());
            if (clazz.isInterface()) {
                continue;
            }
            assertThat(EventTypes.isRegistered(clazz.asSubclass(Event.class)))
                    .as("Event %s must be registered in EventTypes", clazz.getName())
                    .isTrue();
        }
    }

    @Test
    void writesLogicalNameAndResolvesItBack() {
        String logical = EventTypes.logicalNameFor(TrainBooked.class);
        assertThat(logical)
                .isEqualTo("TrainBooked");
        assertThat(EventTypes.classFor(logical))
                .isEqualTo(TrainBooked.class);
    }

    @Test
    void legacyFullyQualifiedClassNameStillResolves() {
        assertThat(EventTypes.classFor("dev.ted.jittertravel.domain.TrainBooked"))
                .isEqualTo(TrainBooked.class);
    }

    @Test
    void hotelBookedIsAtSchemaVersionThreeAfterLocationCodes() {
        // HotelBooked migrated bare-scalar -> ZonedTimestamp (v2), then country names -> ISO codes (v3).
        assertThat(EventTypes.currentSchemaVersion(HotelBooked.class))
                .isEqualTo(3);
        assertThat(EventTypes.currentSchemaVersion("HotelBooked"))
                .as("by logical wire id")
                .isEqualTo(3);
        assertThat(EventTypes.currentSchemaVersion("dev.ted.jittertravel.domain.HotelBooked"))
                .as("legacy FQCN wire id resolves to the same version")
                .isEqualTo(3);
    }

    @Test
    void conferencePlannedIsAtSchemaVersionFourAfterLocationCodes() {
        // v1→v2 migrated its datetimes to ZonedTimestamp; v2→v3 added the format field (injected by
        // the upcaster into pre-v3 payloads); v3→v4 turned its venue's country into an ISO code.
        assertThat(EventTypes.currentSchemaVersion(ConferencePlanned.class))
                .isEqualTo(4);
        assertThat(EventTypes.currentSchemaVersion("ConferencePlanned"))
                .as("by logical wire id")
                .isEqualTo(4);
    }

    @Test
    void theTypesBornZonedAreAtSchemaVersionTwoAfterLocationCodes() {
        assertThat(EventTypes.currentSchemaVersion(GroundTransferPlanned.class))
                .isEqualTo(2);
        assertThat(EventTypes.currentSchemaVersion(PrivateEventPlanned.class))
                .isEqualTo(2);
    }

    @Test
    void retiredWireIdsOfARenamedTypeStillResolve() {
        // ConferenceTentativelyPlanned was renamed to ConferencePlanned on 2026-08-19 and event_log
        // was NOT rewritten, so every wire id the type was ever stored under has to keep resolving:
        // the retired logical name, and the FQCN from before logical names existed. Losing either
        // makes those rows unreadable — replay, restore and the eager migration all fail loud on them.
        assertThat(EventTypes.classFor("ConferenceTentativelyPlanned"))
                .as("retired logical name")
                .isEqualTo(ConferencePlanned.class);
        assertThat(EventTypes.classFor("dev.ted.jittertravel.domain.ConferenceTentativelyPlanned"))
                .as("retired FQCN")
                .isEqualTo(ConferencePlanned.class);
        assertThat(EventTypes.currentSchemaVersion("ConferenceTentativelyPlanned"))
                .as("a retired wire id resolves to the same current schema version")
                .isEqualTo(4);
        assertThat(EventTypes.logicalNameFor(ConferencePlanned.class))
                .as("new appends carry the new name; only stored rows keep the old one")
                .isEqualTo("ConferencePlanned");
    }

    @Test
    void logicalNamesAreEveryRegisteredTypeInAlphabeticalOrder() {
        assertThat(EventTypes.logicalNames())
                .as("registered as FlightBooked first, so registration order is not alphabetical")
                .isSorted()
                .startsWith("BookingEmailDismissed")
                .contains("FlightBooked", "FamilyNotified", "TrainCancelled")
                .doesNotContain("ConferenceTentativelyPlanned")
                .doesNotHaveDuplicates();
    }

    @Test
    void wireIdsForATypeAreEverySpellingItWasEverStoredUnder() {
        assertThat(EventTypes.wireIdsFor("ConferencePlanned"))
                .as("the logical name, its FQCN, and both retired spellings")
                .containsExactlyInAnyOrder(
                        "ConferencePlanned",
                        "dev.ted.jittertravel.domain.ConferencePlanned",
                        "ConferenceTentativelyPlanned",
                        "dev.ted.jittertravel.domain.ConferenceTentativelyPlanned");
        assertThat(EventTypes.wireIdsFor("TrainBooked"))
                .as("a type never renamed has only its name and its FQCN")
                .containsExactlyInAnyOrder("TrainBooked", "dev.ted.jittertravel.domain.TrainBooked");
        assertThat(EventTypes.wireIdsFor("NoSuchEvent"))
                .isEmpty();
    }

    @Test
    void typeBornAfterTheZonedTimestampChangeIsAtSchemaVersionOne() {
        // ConferenceAttendanceDeclined has only ever had one shape, so it stays at version 1.
        assertThat(EventTypes.currentSchemaVersion(ConferenceAttendanceDeclined.class))
                .isEqualTo(1);
        assertThat(EventTypes.currentSchemaVersion("ConferenceAttendanceDeclined"))
                .isEqualTo(1);
    }
}