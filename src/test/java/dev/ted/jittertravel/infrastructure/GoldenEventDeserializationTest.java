package dev.ted.jittertravel.infrastructure;

import dev.ted.jittertravel.domain.AttendanceBasis;
import dev.ted.jittertravel.domain.BookingEmailDismissed;
import dev.ted.jittertravel.domain.BookingEmailId;
import dev.ted.jittertravel.domain.BookingEmailLinked;
import dev.ted.jittertravel.domain.BookingEmailReceived;
import dev.ted.jittertravel.domain.CfpOpened;
import dev.ted.jittertravel.domain.EmailMessageId;
import dev.ted.jittertravel.domain.HotelCancellationRead;
import dev.ted.jittertravel.domain.HotelConfirmationRead;
import dev.ted.jittertravel.domain.HotelEmailSender;
import dev.ted.jittertravel.domain.StayTotal;
import dev.ted.jittertravel.domain.ConferenceDatesChanged;
import dev.ted.jittertravel.domain.ConferenceAttendanceConfirmed;
import dev.ted.jittertravel.domain.ConferenceAttendanceDeclined;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.ConferenceFormat;
import dev.ted.jittertravel.domain.ConferencePlanned;
import dev.ted.jittertravel.domain.FlightBooked;
import dev.ted.jittertravel.domain.FamilyNotified;
import dev.ted.jittertravel.domain.UnhandledBookingEmailReminderSent;
import dev.ted.jittertravel.domain.FlightCancellationCause;
import dev.ted.jittertravel.domain.NotifiedFact;
import dev.ted.jittertravel.domain.NotifiedSubject;
import dev.ted.jittertravel.domain.FlightCancelled;
import dev.ted.jittertravel.domain.FlightId;
import dev.ted.jittertravel.domain.FlightItineraryBooked;
import dev.ted.jittertravel.domain.FlightItineraryCancelled;
import dev.ted.jittertravel.domain.FlightItineraryChanged;
import dev.ted.jittertravel.domain.FlightItineraryRebooked;
import dev.ted.jittertravel.domain.EndpointSource;
import dev.ted.jittertravel.domain.FlightChanged;
import dev.ted.jittertravel.domain.GatheringPlanned;
import dev.ted.jittertravel.domain.GroundTransferCancelled;
import dev.ted.jittertravel.domain.GroundTransferChanged;
import dev.ted.jittertravel.domain.GroundTransferPlanned;
import dev.ted.jittertravel.domain.HotelBooked;
import dev.ted.jittertravel.domain.HotelBookingId;
import dev.ted.jittertravel.domain.HotelChanged;
import dev.ted.jittertravel.domain.InvitedToSpeak;
import dev.ted.jittertravel.domain.OneOffTaskCompleted;
import dev.ted.jittertravel.domain.PlaceAddedToHomeArea;
import dev.ted.jittertravel.domain.PlaceRemovedFromHomeArea;
import dev.ted.jittertravel.domain.PrivateEventCancelled;
import dev.ted.jittertravel.domain.PrivateEventMatchingLocationChanged;
import dev.ted.jittertravel.domain.PrivateEventPlanned;
import dev.ted.jittertravel.domain.TalkAccepted;
import dev.ted.jittertravel.domain.TalkRejected;
import dev.ted.jittertravel.domain.TalkSubmitted;
import dev.ted.jittertravel.domain.TalkWithdrawn;
import dev.ted.jittertravel.domain.TrainBooked;
import dev.ted.jittertravel.domain.TrainCancelled;
import dev.ted.jittertravel.domain.TransferEndpointMoveAccepted;
import dev.ted.jittertravel.domain.TransferSide;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces R6 (no event-structure change without a migration plan) at CI time.
 * <p>
 * For each persisted event type we keep a canonical JSON sample inline as a
 * text block. The mapper is configured with
 * {@link DeserializationFeature#FAIL_ON_UNKNOWN_PROPERTIES} = true (stricter
 * than production):
 * <ul>
 *   <li>Adding an optional/nullable field stays green (the old JSON has no
 *       such field; the new component is populated with {@code null}).</li>
 *   <li>Removing a field fails — the old JSON still carries it and unknown
 *       properties are now errors.</li>
 *   <li>Renaming a field fails for the same reason.</li>
 *   <li>Changing a field's type generally fails at parse time.</li>
 * </ul>
 * If you intentionally change an event's structure, the migration plan
 * (R6) tells you what to do; once that plan is in place, update the
 * sample JSON to match the new shape.
 */
class GoldenEventDeserializationTest {

    // Built from the production factory and then made stricter, never configured from scratch: a
    // golden sample must bind through the very mapper that reads event_log, or this test certifies
    // a configuration production does not use. The one deliberate difference is the strict setting
    // below, which is what turns a removed or renamed field into a failure.
    private static final JsonMapper MAPPER = EventJsonMapperFactory.create()
            .rebuild()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .build();

    private static final EventPayloadUpcaster UPCASTER = EventPayloadUpcaster.standard();

    @Test
    void flightBookedSampleDeserializes() {
        String json = """
                {
                  "flightId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "airline": "United",
                  "flightNumber": "UA59",
                  "departureAirport": {"code": "SFO"},
                  "departureDateTime": {"utc": "2026-06-06T13:55:00Z", "zone": "UTC"},
                  "arrivalAirport": {"code": "FRA"},
                  "arrivalDateTime": {"utc": "2026-06-07T09:45:00Z", "zone": "UTC"}
                }
                """;

        FlightBooked event = deserialize(json, FlightBooked.class);

        assertThat(event.flightId().id())
                .isEqualTo(UUID.fromString("11111111-1111-1111-1111-111111111111"));
        assertThat(event.airline())
                .isEqualTo("United");
        assertThat(event.departureAirport().code())
                .isEqualTo("SFO");
    }

    @Test
    void flightChangedSampleDeserializes() {
        String json = """
                {
                  "flightId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "airline": "Lufthansa",
                  "flightNumber": "LH441",
                  "departureAirport": {"code": "SFO"},
                  "departureDateTime": {"utc": "2026-06-08T16:00:00Z", "zone": "UTC"},
                  "arrivalAirport": {"code": "MUC"},
                  "arrivalDateTime": {"utc": "2026-06-09T11:30:00Z", "zone": "UTC"},
                  "reason": "Schedule shifted by airline"
                }
                """;

        FlightChanged event = deserialize(json, FlightChanged.class);

        assertThat(event.flightNumber())
                .isEqualTo("LH441");
        assertThat(event.arrivalAirport().code())
                .isEqualTo("MUC");
        assertThat(event.reason())
                .isEqualTo("Schedule shifted by airline");
    }

    @Test
    void conferencePlannedLegacyPayloadDeserializes() {
        // The oldest conference shape any kept backup holds (2026-08-19): zoned dates, no format, a
        // country name, and no locationForMatching (it defaults to city via the compact constructor).
        // Keyed by the retired logical name (renamed to ConferencePlanned 2026-08-19): a stored row
        // carries the name it was written under, so the golden sample keeps it. Until 2026-10-08 this
        // sample held bare wall-clock dates; those went with the datetime rungs.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "name": "JitterConf",
                  "startDate": {"utc": "2026-09-15T16:00:00Z", "zone": "America/Los_Angeles"},
                  "endDate": {"utc": "2026-09-18T00:00:00Z", "zone": "America/Los_Angeles"},
                  "venueName": "Moscone Center",
                  "venueAddress": {
                    "street": "747 Howard St",
                    "city": "San Francisco",
                    "region": "CA",
                    "country": "USA",
                    "postalCode": "94103"
                  }
                }
                """;

        ConferencePlanned event =
                deserializeLegacy(json, "ConferenceTentativelyPlanned", 2, ConferencePlanned.class);

        assertThat(event.startDate())
                .isEqualTo(ZonedTimestamp.fromLocal(
                        LocalDateTime.of(2026, 9, 15, 9, 0), ZoneId.of("America/Los_Angeles")));
        assertThat(event.name())
                .isEqualTo("JitterConf");
        assertThat(event.venueAddress().country())
                .as("the location-codes rung ran after the format rung")
                .isEqualTo("US");
        assertThat(event.venueAddress().region())
                .isEqualTo("CA");
        assertThat(event.venueAddress().locationForMatching())
                .as("locationForMatching absent in legacy JSON defaults to city")
                .isEqualTo("San Francisco");
        assertThat(event.format())
                .as("a pre-v3 payload with no format upcasts to the safe CALL_FOR_PAPERS default")
                .isEqualTo(ConferenceFormat.CALL_FOR_PAPERS);
    }

    @Test
    void conferenceTentativelyPlannedNewShapePayloadDeserializes() {
        // format is deliberately OPEN_SPACE (not the CALL_FOR_PAPERS default) so the assertion proves
        // the value is read from the payload, not conjured by the default.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "name": "JitterConf",
                  "startDate": {"utc": "2026-09-15T16:00:00Z", "zone": "America/Los_Angeles"},
                  "endDate": {"utc": "2026-09-18T00:00:00Z", "zone": "America/Los_Angeles"},
                  "venueName": "Moscone Center",
                  "venueAddress": {
                    "street": "747 Howard St",
                    "city": "San Francisco",
                    "region": "CA",
                    "country": "USA",
                    "postalCode": "94103",
                    "locationForMatching": "San Francisco"
                  },
                  "format": "OPEN_SPACE"
                }
                """;

        ConferencePlanned event = deserialize(json, ConferencePlanned.class);

        assertThat(event.startDate())
                .isEqualTo(ZonedTimestamp.fromLocal(
                        LocalDateTime.of(2026, 9, 15, 9, 0), ZoneId.of("America/Los_Angeles")));
        assertThat(event.endDate())
                .isEqualTo(ZonedTimestamp.fromLocal(
                        LocalDateTime.of(2026, 9, 17, 17, 0), ZoneId.of("America/Los_Angeles")));
        assertThat(event.venueName())
                .isEqualTo("Moscone Center");
        assertThat(event.format())
                .as("a v3 payload's format is read verbatim from the payload")
                .isEqualTo(ConferenceFormat.OPEN_SPACE);
        assertThat(event.infoUrl())
                .as("this sample predates infoUrl, and an absent one must read back as the empty "
                    + "sentinel — which is what let the field ship with no schema bump")
                .isEmpty();
    }

    /**
     * The conference's own web page, added 2026-08-22. Deliberately a <em>second</em> sample rather
     * than a field added to the one above: that one is now the pre-{@code infoUrl} shape and has to
     * keep binding, since it is what every row written before that date looks like.
     * <p>
     * Note the version is still 3. An optional String with an empty-sentinel default needs no rung —
     * the contrast with {@code format} above, which is behavioural and non-null and therefore had to
     * be stored rather than invented at read time.
     */
    @Test
    void conferencePlannedWithInfoUrlDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "name": "J-Fall",
                  "startDate": {"utc": "2026-11-05T08:00:00Z", "zone": "Europe/Amsterdam"},
                  "endDate": {"utc": "2026-11-05T17:00:00Z", "zone": "Europe/Amsterdam"},
                  "venueName": "Reehorst",
                  "venueAddress": {
                    "street": "Bennekomseweg 24",
                    "city": "Ede",
                    "region": "",
                    "country": "Netherlands",
                    "postalCode": "6717 LM",
                    "locationForMatching": "Ede"
                  },
                  "format": "CALL_FOR_PAPERS",
                  "infoUrl": "https://jfall.nl/"
                }
                """;

        ConferencePlanned event = deserialize(json, ConferencePlanned.class);

        assertThat(event.infoUrl())
                .as("the conference's own public page is read verbatim")
                .isEqualTo("https://jfall.nl/");
        assertThat(event.name())
                .isEqualTo("J-Fall");
    }

    @Test
    void conferenceAttendanceDeclinedSampleDeserializes() {
        // Ted's own decision not to attend — distinct from ConferenceCancelled (organizers). declinedOn
        // is a plain audit instant (a moment, not a venue wall-clock), serialized as an ISO instant.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "reason": "Schedule clash",
                  "declinedOn": "2026-08-16T18:30:00Z"
                }
                """;

        ConferenceAttendanceDeclined event = deserialize(json, ConferenceAttendanceDeclined.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.reason())
                .isEqualTo("Schedule clash");
        assertThat(event.declinedOn())
                .isEqualTo(Instant.parse("2026-08-16T18:30:00Z"));
    }

    @Test
    void conferenceAttendanceConfirmedCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "basis": "SPEAKING_ACCEPTED",
                  "confirmedOn": "2026-08-19T16:45:00Z"
                }
                """;

        ConferenceAttendanceConfirmed event = deserialize(json, ConferenceAttendanceConfirmed.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.basis())
                .isEqualTo(AttendanceBasis.SPEAKING_ACCEPTED);
        assertThat(event.confirmedOn())
                .isEqualTo(Instant.parse("2026-08-19T16:45:00Z"));
    }

    @Test
    void conferenceDatesChangedCurrentPayloadDeserializes() {
        // Born with ZonedTimestamps, so version 1 and nothing to upcast. DevNexus 2027, moved from
        // April 5–7 back to March 29–31 (Ted, 2026-09-22), in the zone it was planned in.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "startDate": {"utc": "2027-03-29T13:00:00Z", "zone": "America/New_York"},
                  "endDate": {"utc": "2027-03-31T21:00:00Z", "zone": "America/New_York"}
                }
                """;

        ConferenceDatesChanged event = deserialize(json, ConferenceDatesChanged.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.startDate().localDateTime())
                .isEqualTo(LocalDateTime.of(2027, 3, 29, 9, 0));
        assertThat(event.endDate().localDateTime())
                .isEqualTo(LocalDateTime.of(2027, 3, 31, 17, 0));
        assertThat(event.endDate().zone())
                .isEqualTo(ZoneId.of("America/New_York"));
    }

    @Test
    void cfpOpenedCurrentPayloadDeserializes() {
        // Born with a ZonedTimestamp, so this is version 1 and there is no pre-zone form to upcast.
        // The zone is the conference's own venue zone, carried so the deadline reads back as the
        // wall-clock the CFP page stated.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "closesOn": {"utc": "2026-09-12T21:59:00Z", "zone": "Europe/Amsterdam"}
                }
                """;

        CfpOpened event = deserialize(json, CfpOpened.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.closesOn().utc())
                .isEqualTo(Instant.parse("2026-09-12T21:59:00Z"));
        assertThat(event.closesOn().zone())
                .isEqualTo(ZoneId.of("Europe/Amsterdam"));
        assertThat(event.submissionUrl())
                .as("every CFP recorded before 2026-08-22 is this shape — a deadline and nothing "
                    + "else — and an absent URL must read back as the empty sentinel")
                .isEmpty();
    }

    /**
     * Where the talk is submitted, added 2026-08-22 beside the deadline rather than on the
     * conference: one CFP is one fact, and re-recording replaces both together.
     * <p>
     * <strong>OWNER-only</strong>, unlike {@code ConferencePlanned.infoUrl} above — a Sessionize
     * link says Ted is considering submitting somewhere. Nothing enforces that here; this sample
     * pins the wire shape, and {@code PublicCalendarProjectorTest} plus
     * {@code CalendarRedactionSecurityTest} pin that it never reaches an anonymous page.
     */
    @Test
    void cfpOpenedWithSubmissionUrlDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "closesOn": {"utc": "2026-09-12T21:59:00Z", "zone": "Europe/Amsterdam"},
                  "submissionUrl": "https://sessionize.com/jfall-2027/"
                }
                """;

        CfpOpened event = deserialize(json, CfpOpened.class);

        assertThat(event.submissionUrl())
                .isEqualTo("https://sessionize.com/jfall-2027/");
        assertThat(event.closesOn().utc())
                .as("the deadline is unaffected by the field beside it")
                .isEqualTo(Instant.parse("2026-09-12T21:59:00Z"));
    }

    /**
     * The five speaking-axis events share one shape — the conference id and when Ted recorded the
     * fact — so they are exercised together. Each is asserted on its own so a divergence in one
     * cannot hide behind the others.
     */
    @Test
    void talkSubmittedCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "submittedOn": "2026-08-22T10:15:00Z"
                }
                """;

        TalkSubmitted event = deserialize(json, TalkSubmitted.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.submittedOn())
                .isEqualTo(Instant.parse("2026-08-22T10:15:00Z"));
    }

    @Test
    void talkAcceptedCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "decidedOn": "2026-08-22T10:15:00Z"
                }
                """;

        TalkAccepted event = deserialize(json, TalkAccepted.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.decidedOn())
                .isEqualTo(Instant.parse("2026-08-22T10:15:00Z"));
    }

    @Test
    void talkRejectedCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "decidedOn": "2026-08-22T10:15:00Z"
                }
                """;

        TalkRejected event = deserialize(json, TalkRejected.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.decidedOn())
                .isEqualTo(Instant.parse("2026-08-22T10:15:00Z"));
    }

    /**
     * No reason field, deliberately — the original draft carried free text and nothing was ever
     * going to read it. This sample is what would fail if one were added back without a plan.
     */
    @Test
    void talkWithdrawnCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "withdrawnOn": "2026-08-22T10:15:00Z"
                }
                """;

        TalkWithdrawn event = deserialize(json, TalkWithdrawn.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.withdrawnOn())
                .isEqualTo(Instant.parse("2026-08-22T10:15:00Z"));
    }

    @Test
    void invitedToSpeakCurrentPayloadDeserializes() {
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "invitedOn": "2026-08-22T10:15:00Z"
                }
                """;

        InvitedToSpeak event = deserialize(json, InvitedToSpeak.class);

        assertThat(event.conferenceId().id())
                .isEqualTo(UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.invitedOn())
                .isEqualTo(Instant.parse("2026-08-22T10:15:00Z"));
    }

    @Test
    void oneOffTaskCompletedCurrentPayloadDeserializes() {
        // The taskId is a hand-written registry id, not a UUID: it has to survive the code that
        // declared it being deleted, which is the normal end of a post-deploy task's life.
        String json = """
                {
                  "taskId": "normalize-event-log-type",
                  "completedOn": "2026-08-20T14:00:00Z"
                }
                """;

        OneOffTaskCompleted event = deserialize(json, OneOffTaskCompleted.class);

        assertThat(event.taskId())
                .isEqualTo("normalize-event-log-type");
        assertThat(event.completedOn())
                .isEqualTo(Instant.parse("2026-08-20T14:00:00Z"));
    }

    @Test
    void placeAddedToHomeAreaSampleDeserializes() {
        // A bare place name, not an Address: the fix records the city the problem already names
        // (docs/HomeAreaPlan.md D1/D2). addedAt is in the payload because the envelope may never be read.
        String json = """
                {
                  "place": "Redwood Shores",
                  "addedAt": "2026-11-27T18:30:00Z"
                }
                """;

        PlaceAddedToHomeArea event = deserialize(json, PlaceAddedToHomeArea.class);

        assertThat(event.place())
                .isEqualTo("Redwood Shores");
        assertThat(event.addedAt())
                .isEqualTo(Instant.parse("2026-11-27T18:30:00Z"));
    }

    @Test
    void placeAddedToHomeAreaTrimsAStoredPlaceOnTheWayIn() {
        // Compared, not merely displayed: "Redwood Shores " would be a different place that renders
        // as the same one — event 92 again.
        String json = """
                {
                  "place": " Redwood Shores ",
                  "addedAt": "2026-11-27T18:30:00Z"
                }
                """;

        PlaceAddedToHomeArea event = deserialize(json, PlaceAddedToHomeArea.class);

        assertThat(event.place())
                .isEqualTo("Redwood Shores");
    }

    @Test
    void placeRemovedFromHomeAreaSampleDeserializes() {
        String json = """
                {
                  "place": "Redwood Shores",
                  "removedAt": "2026-11-28T09:15:00Z"
                }
                """;

        PlaceRemovedFromHomeArea event = deserialize(json, PlaceRemovedFromHomeArea.class);

        assertThat(event.place())
                .isEqualTo("Redwood Shores");
        assertThat(event.removedAt())
                .isEqualTo(Instant.parse("2026-11-28T09:15:00Z"));
    }

    @Test
    void placeRemovedFromHomeAreaReadsAnAbsentPlaceAsEmptyRatherThanNull() {
        String json = """
                {
                  "removedAt": "2026-11-28T09:15:00Z"
                }
                """;

        PlaceRemovedFromHomeArea event = deserialize(json, PlaceRemovedFromHomeArea.class);

        assertThat(event.place())
                .isEqualTo("");
    }

    @Test
    void conferenceAttendanceDeclinedWithoutReasonReadsBackAsEmpty() {
        // A payload written with no reason must read back as "" (no-null-Strings rule), not null.
        String json = """
                {
                  "conferenceId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "declinedOn": "2026-08-16T18:30:00Z"
                }
                """;

        ConferenceAttendanceDeclined event = deserialize(json, ConferenceAttendanceDeclined.class);

        assertThat(event.reason())
                .as("absent reason must be empty string, not null")
                .isEmpty();
    }

    @Test
    void hotelBookedCurrentPayloadDeserializes() {
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Milton Mill House",
                  "address": {
                    "street": "Milton Hill",
                    "city": "Steventon",
                    "region": "Oxfordshire",
                    "postalCode": "OX13 6AF",
                    "country": "GB",
                    "locationForMatching": "Steventon"
                  },
                  "checkIn": {"utc": "2026-06-17T14:00:00Z", "zone": "Europe/London"},
                  "checkOut": {"utc": "2026-06-21T10:00:00Z", "zone": "Europe/London"},
                  "bookingIntent": "FINAL"
                }
                """;

        HotelBooked event = deserialize(json, HotelBooked.class);

        assertThat(event.hotelName())
                .isEqualTo("Milton Mill House");
        assertThat(event.address().city())
                .isEqualTo("Steventon");
        assertThat(event.address().locationForMatching())
                .isEqualTo("Steventon");
        assertThat(event.mapsUrl())
                .as("mapsUrl absent in JSON must be empty — render-time generation applies")
                .isEmpty();
        assertThat(event.cancelBy())
                .as("a payload written before cancel-by existed must read back as no deadline")
                .isNull();
    }

    @Test
    void hotelBookedWithMapsUrlInPayloadPreservesIt() {
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Savoy",
                  "address": {
                    "street": "Strand",
                    "city": "London",
                    "region": "",
                    "postalCode": "WC2R 0EZ",
                    "country": "GB",
                    "locationForMatching": "London"
                  },
                  "checkIn": {"utc": "2026-07-10T14:00:00Z", "zone": "Europe/London"},
                  "checkOut": {"utc": "2026-07-12T10:00:00Z", "zone": "Europe/London"},
                  "bookingIntent": "FINAL",
                  "mapsUrl": "https://maps.google.com/?q=place_id:ChIJB9OTMDIbdkgRp0JWR_EVkZM"
                }
                """;

        HotelBooked event = deserialize(json, HotelBooked.class);

        assertThat(event.mapsUrl())
                .as("mapsUrl present in JSON must be preserved, not overwritten by fallback")
                .isEqualTo("https://maps.google.com/?q=place_id:ChIJB9OTMDIbdkgRp0JWR_EVkZM");
    }

    @Test
    void hotelChangedCurrentPayloadDeserializes() {
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Milton Mill House",
                  "address": {
                    "street": "Milton Hill",
                    "city": "Steventon",
                    "region": "Oxfordshire",
                    "postalCode": "OX13 6AF",
                    "country": "GB",
                    "locationForMatching": "Steventon"
                  },
                  "checkIn": {"utc": "2026-06-18T15:00:00Z", "zone": "Europe/London"},
                  "checkOut": {"utc": "2026-06-22T09:00:00Z", "zone": "Europe/London"},
                  "bookingIntent": "FINAL",
                  "mapsUrl": "https://maps.google.com/?q=place_id:ChIJexample"
                }
                """;

        HotelChanged event = deserialize(json, HotelChanged.class);

        assertThat(event.hotelName())
                .isEqualTo("Milton Mill House");
        assertThat(event.address().city())
                .isEqualTo("Steventon");
        assertThat(event.checkIn().utc())
                .isEqualTo(Instant.parse("2026-06-18T15:00:00Z"));
        assertThat(event.checkIn().zone())
                .isEqualTo(ZoneId.of("Europe/London"));
        assertThat(event.mapsUrl())
                .isEqualTo("https://maps.google.com/?q=place_id:ChIJexample");
    }

    @Test
    void hotelBookedWithCancelByInPayloadPreservesTheDeadlineAndItsZone() {
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Savoy",
                  "address": {
                    "street": "Strand",
                    "city": "London",
                    "region": "",
                    "postalCode": "WC2R 0EZ",
                    "country": "GB",
                    "locationForMatching": "London"
                  },
                  "checkIn": {"utc": "2026-07-10T14:00:00Z", "zone": "Europe/London"},
                  "checkOut": {"utc": "2026-07-12T10:00:00Z", "zone": "Europe/London"},
                  "bookingIntent": "FINAL",
                  "mapsUrl": "",
                  "cancelBy": {"utc": "2026-07-08T17:00:00Z", "zone": "Europe/London"}
                }
                """;

        HotelBooked event = deserialize(json, HotelBooked.class);

        assertThat(event.cancelBy())
                .as("the deadline is a moment in the hotel's zone, like check-in")
                .isEqualTo(ZonedTimestamp.fromLocal(
                        LocalDateTime.of(2026, 7, 8, 18, 0), ZoneId.of("Europe/London")));
    }

    @Test
    void hotelChangedPayloadWithoutMapsUrlDefaultsToEmpty() {
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Grand Hotel",
                  "address": {
                    "street": "123 Main St",
                    "city": "Springfield",
                    "region": "IL",
                    "postalCode": "62701",
                    "country": "US",
                    "locationForMatching": "Springfield"
                  },
                  "checkIn": {"utc": "2026-09-15T20:00:00Z", "zone": "America/Chicago"},
                  "checkOut": {"utc": "2026-09-18T16:00:00Z", "zone": "America/Chicago"},
                  "bookingIntent": "TENTATIVE"
                }
                """;

        HotelChanged event = deserialize(json, HotelChanged.class);

        assertThat(event.mapsUrl())
                .as("mapsUrl absent in JSON must be empty — render-time generation applies")
                .isEmpty();
        assertThat(event.cancelBy())
                .as("a snapshot written before cancel-by existed must read back as no deadline")
                .isNull();
    }

    @Test
    void hotelBookedLegacyPayloadWithNoLocationForMatchingDeserializes() {
        // locationForMatching absent → defaults to city. This sample carried "state" for the region
        // until 2026-08-23, when that alias was retired — see EventJsonMapperFactoryTest.
        String json = """
                {
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "hotelName": "Grand Hotel",
                  "address": {
                    "street": "123 Main St",
                    "city": "Springfield",
                    "region": "IL",
                    "postalCode": "62701",
                    "country": "US"
                  },
                  "checkIn": {"utc": "2026-09-15T20:00:00Z", "zone": "America/Chicago"},
                  "checkOut": {"utc": "2026-09-18T16:00:00Z", "zone": "America/Chicago"},
                  "bookingIntent": "TENTATIVE"
                }
                """;

        HotelBooked event = deserialize(json, HotelBooked.class);

        assertThat(event.address().region())
                .isEqualTo("IL");
        assertThat(event.address().locationForMatching())
                .as("locationForMatching absent in legacy JSON defaults to city")
                .isEqualTo("Springfield");
        assertThat(event.mapsUrl())
                .as("mapsUrl absent in legacy JSON must be empty — render-time generation applies")
                .isEmpty();
    }

    @Test
    void trainBookedLegacyPayloadWithoutServiceIdDeserializesToEmptyString() {
        String json = """
                {
                  "tripId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "departureStation": {
                    "name": "London Euston",
                    "city": "London",
                    "country": "UK",
                    "mapsUrl": null
                  },
                  "departureDateTime": {"utc": "2026-06-09T08:00:00Z", "zone": "Europe/London"},
                  "arrivalStation": {
                    "name": "Manchester Piccadilly",
                    "city": "Manchester",
                    "country": "UK",
                    "mapsUrl": null
                  },
                  "arrivalDateTime": {"utc": "2026-06-09T10:15:00Z", "zone": "Europe/London"}
                }
                """;

        TrainBooked event = deserialize(json, TrainBooked.class);

        assertThat(event.serviceId())
                .as("Legacy payload missing serviceId must deserialize to empty string, not null")
                .isEmpty();
        assertThat(event.departureStation().mapsUrl())
                .as("null mapsUrl in JSON payload must deserialize to empty string, not null")
                .isEmpty();
    }

    @Test
    void trainBookedCurrentPayloadWithServiceIdDeserializes() {
        String json = """
                {
                  "tripId": {"id": "22222222-2222-2222-2222-222222222222"},
                  "departureStation": {
                    "name": "London Euston",
                    "city": "London",
                    "country": "UK",
                    "mapsUrl": null
                  },
                  "departureDateTime": {"utc": "2026-06-09T08:00:00Z", "zone": "Europe/London"},
                  "arrivalStation": {
                    "name": "Manchester Piccadilly",
                    "city": "Manchester",
                    "country": "UK",
                    "mapsUrl": null
                  },
                  "arrivalDateTime": {"utc": "2026-06-09T10:15:00Z", "zone": "Europe/London"},
                  "serviceId": "DB - ICE 610"
                }
                """;

        TrainBooked event = deserialize(json, TrainBooked.class);

        assertThat(event.serviceId())
                .isEqualTo("DB - ICE 610");
    }

    @Test
    void gatheringPlannedSampleDeserializes() {
        String json = """
                {
                  "gatheringId": {"id": "44444444-4444-4444-4444-444444444444"},
                  "title": "London Java Community — November Meetup",
                  "venueName": "Skills Matter",
                  "location": {
                    "street": "1 Example Street",
                    "city": "London",
                    "region": "",
                    "postalCode": "EC1A 1BB",
                    "country": "GB",
                    "locationForMatching": "London"
                  },
                  "startsAt": {"utc": "2026-09-15T17:30:00Z", "zone": "Europe/London"},
                  "endsAt": {"utc": "2026-09-15T20:00:00Z", "zone": "Europe/London"},
                  "speaking": true,
                  "infoUrl": "https://www.meetup.com/londonjavacommunity/events/123456/"
                }
                """;

        GatheringPlanned event = deserialize(json, GatheringPlanned.class);

        assertThat(event.gatheringId().id())
                .isEqualTo(UUID.fromString("44444444-4444-4444-4444-444444444444"));
        assertThat(event.title())
                .isEqualTo("London Java Community — November Meetup");
        assertThat(event.venueName())
                .isEqualTo("Skills Matter");
        assertThat(event.location().city())
                .isEqualTo("London");
        assertThat(event.startsAt().localDateTime().toString())
                .isEqualTo("2026-09-15T18:30");
        assertThat(event.endsAt().localDateTime().toString())
                .isEqualTo("2026-09-15T21:00");
        assertThat(event.speaking())
                .as("speaking flag must be preserved from JSON")
                .isTrue();
        assertThat(event.infoUrl())
                .isEqualTo("https://www.meetup.com/londonjavacommunity/events/123456/");
    }

    @Test
    void privateEventPlannedSampleDeserializes() {
        // A private social event has no speaking flag and no infoUrl — those are public-event
        // concepts. venueName normalizes to "" when absent (no-null-Strings rule).
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "title": "Dinner with the Smiths",
                  "venueName": "Alo",
                  "location": {
                    "street": "163 Spadina Ave",
                    "city": "Toronto",
                    "region": "ON",
                    "postalCode": "M5V 2L6",
                    "country": "Canada",
                    "locationForMatching": "Toronto"
                  },
                  "startsAt": {"utc": "2026-09-15T23:00:00Z", "zone": "America/Toronto"},
                  "endsAt": {"utc": "2026-09-16T02:00:00Z", "zone": "America/Toronto"}
                }
                """;

        PrivateEventPlanned event = deserialize(json, PrivateEventPlanned.class);

        assertThat(event.privateEventId().id())
                .isEqualTo(UUID.fromString("88888888-8888-8888-8888-888888888888"));
        assertThat(event.title())
                .isEqualTo("Dinner with the Smiths");
        assertThat(event.venueName())
                .isEqualTo("Alo");
        assertThat(event.location().city())
                .isEqualTo("Toronto");
        assertThat(event.startsAt().localDateTime().toString())
                .isEqualTo("2026-09-15T19:00");
        assertThat(event.endsAt().localDateTime().toString())
                .isEqualTo("2026-09-15T22:00");
    }

    /**
     * The real production payload of event 92 (2026-08-30), typed on an iPhone: the space bar that
     * committed an autocorrect suggestion left a trailing space in three address fields. The stored
     * row still holds them — backup and restore copy the JSON verbatim — so the repair has to
     * happen every time the payload is <em>read</em>, which is what this pins. Without it the
     * schedule reports a journey from Hamburg to Hamburg and a missing hotel for nights the Hamburg
     * booking covers.
     */
    @Test
    void addressFieldsAreTrimmedWhenAStoredPayloadIsRead() {
        String json = """
                {
                  "privateEventId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "title": "Hangout w/Susan",
                  "venueName": "",
                  "location": {
                    "street": "",
                    "city": "Hamburg ",
                    "region": "",
                    "postalCode": "",
                    "country": "Germany ",
                    "locationForMatching": "Hamburg "
                  },
                  "startsAt": {"utc": "2026-09-02T17:00:00Z", "zone": "Europe/Berlin"},
                  "endsAt": {"utc": "2026-09-02T20:00:00Z", "zone": "Europe/Berlin"}
                }
                """;

        PrivateEventPlanned event = deserialize(json, PrivateEventPlanned.class);

        assertThat(event.location().city())
                .isEqualTo("Hamburg");
        assertThat(event.location().country())
                .isEqualTo("Germany");
        assertThat(event.location().locationForMatching())
                .isEqualTo("Hamburg");
    }

    @Test
    void privateEventCancelledSampleDeserializes() {
        // The id and an optional note. Unlike a cancelled transfer, which records none, a private
        // event's cancellation is worth a sentence — "rescheduled to Friday" is a fact about the
        // evening. Nothing keys off it.
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "reason": "Rescheduled to Friday"
                }
                """;

        PrivateEventCancelled event = deserialize(json, PrivateEventCancelled.class);

        assertThat(event.privateEventId().id())
                .isEqualTo(UUID.fromString("88888888-8888-8888-8888-888888888888"));
        assertThat(event.reason())
                .isEqualTo("Rescheduled to Friday");
    }

    @Test
    void privateEventCancelledWithNoReasonDeserializesToTheEmptyString() {
        // The reason is optional, so a payload written without one must not produce a null String
        // (no-null-Strings rule) — the compact constructor is what makes that true on the way in.
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"}
                }
                """;

        PrivateEventCancelled event = deserialize(json, PrivateEventCancelled.class);

        assertThat(event.reason())
                .isEmpty();
    }

    @Test
    void privateEventMatchingLocationChangedSampleDeserializes() {
        // Two fields and no Address, deliberately: this event changes the one field of the address
        // that only ScheduleGapProjector reads. See docs/PrivateEventMatchingLocationPlan.md D1.
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "locationForMatching": "Lone Tree"
                }
                """;

        PrivateEventMatchingLocationChanged event =
                deserialize(json, PrivateEventMatchingLocationChanged.class);

        assertThat(event.privateEventId().id())
                .isEqualTo(UUID.fromString("88888888-8888-8888-8888-888888888888"));
        assertThat(event.locationForMatching())
                .isEqualTo("Lone Tree");
    }

    @Test
    void privateEventMatchingLocationChangedTrimsAStoredValueOnTheWayIn() {
        // A read-time normalization, exactly as Address does it and for the same reason: the city
        // is compared, not merely displayed, so "Lone Tree " is a different place to Place.matches
        // while rendering identically. Repairs history on every replay without rewriting a row.
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "locationForMatching": "  Lone Tree  "
                }
                """;

        PrivateEventMatchingLocationChanged event =
                deserialize(json, PrivateEventMatchingLocationChanged.class);

        assertThat(event.locationForMatching())
                .isEqualTo("Lone Tree");
    }

    @Test
    void privateEventMatchingLocationChangedReadsAnAbsentLocationAsEmptyRatherThanNull() {
        // The command refuses a blank on the way in, so no payload in the log carries one — but
        // Jackson binds stored payloads through the same compact constructor, and the
        // no-null-Strings rule holds for history too. A field that is absent (a hand-edited backup,
        // or a shape this type may one day be upcast from) must read as "" and not NPE the first
        // projector to call equalsIgnoreCase on it.
        String json = """
                {
                  "privateEventId": {"id": "88888888-8888-8888-8888-888888888888"}
                }
                """;

        PrivateEventMatchingLocationChanged event =
                deserialize(json, PrivateEventMatchingLocationChanged.class);

        assertThat(event.locationForMatching())
                .isEmpty();
    }

    @Test
    void groundTransferPlannedSampleDeserializes() {
        // Flat by design: two Strings and an Address per end, rather than a sealed TransferPoint
        // that would need Jackson type information in every stored payload. Exactly one of
        // airportCode / name is set at each end, and that is what decides how the end is published.
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "originAirportCode": "DEN",
                  "originName": "",
                  "origin": {
                    "street": "",
                    "city": "Denver",
                    "region": "",
                    "postalCode": "",
                    "country": "",
                    "locationForMatching": "Denver"
                  },
                  "destinationAirportCode": "",
                  "destinationName": "Marriott Lone Tree",
                  "destination": {
                    "street": "10345 Park Meadows Dr",
                    "city": "Lone Tree",
                    "region": "CO",
                    "postalCode": "80124",
                    "country": "US",
                    "locationForMatching": "Lone Tree"
                  },
                  "departsAt": {"utc": "2026-09-14T18:00:00Z", "zone": "America/Denver"},
                  "arrivesAt": {"utc": "2026-09-14T18:45:00Z", "zone": "America/Denver"}
                }
                """;

        GroundTransferPlanned event = deserialize(json, GroundTransferPlanned.class);

        assertThat(event.groundTransferId().id())
                .isEqualTo(UUID.fromString("77777777-7777-7777-7777-777777777777"));
        assertThat(event.originAirportCode())
                .isEqualTo("DEN");
        assertThat(event.originName())
                .isEmpty();
        assertThat(event.origin().locationForMatching())
                .isEqualTo("Denver");
        assertThat(event.destinationAirportCode())
                .isEmpty();
        assertThat(event.destinationName())
                .isEqualTo("Marriott Lone Tree");
        assertThat(event.destination().locationForMatching())
                .as("the match location is what connects the transfer to the stay it serves")
                .isEqualTo("Lone Tree");
        assertThat(event.departsAt().localDateTime().toString())
                .isEqualTo("2026-09-14T12:00");
        assertThat(event.arrivesAt().localDateTime().toString())
                .isEqualTo("2026-09-14T12:45");
        assertThat(event.mode())
                .as("this sample predates the mode field, and a payload without one is not broken "
                    + "by it — that is what makes the addition an additive change")
                .isEmpty();
        assertThat(event.originSource())
                .as("this sample predates the endpoint sources too: a transfer planned before them "
                    + "points at nothing, and is never reported as stale")
                .isEqualTo(EndpointSource.NONE);
        assertThat(event.destinationSource())
                .isEqualTo(EndpointSource.NONE);
        assertThat(event.originTimeAsPlanned())
                .as("nor does it know the times it was planned around, so it is never checked for a move")
                .isNull();
        assertThat(event.destinationTimeAsPlanned())
                .isNull();
    }

    /**
     * The same event once it remembers what each end was picked from. The samples above are left
     * as they were: together they say that a transfer stored before the sources existed reads back
     * as pointing at nothing, and one stored after reads back pointing at its hotel and flight.
     */
    @Test
    void groundTransferPlannedWithEndpointSourcesSampleDeserializes() {
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "originAirportCode": "DEN",
                  "originName": "",
                  "origin": {
                    "street": "",
                    "city": "Denver",
                    "region": "",
                    "postalCode": "",
                    "country": "",
                    "locationForMatching": "Denver"
                  },
                  "destinationAirportCode": "",
                  "destinationName": "Marriott Lone Tree",
                  "destination": {
                    "street": "10345 Park Meadows Dr",
                    "city": "Lone Tree",
                    "region": "CO",
                    "postalCode": "80124",
                    "country": "US",
                    "locationForMatching": "Lone Tree"
                  },
                  "departsAt": {"utc": "2026-09-14T18:00:00Z", "zone": "America/Denver"},
                  "arrivesAt": {"utc": "2026-09-14T18:45:00Z", "zone": "America/Denver"},
                  "mode": "A16 hotel shuttle",
                  "originSource": {"kind": "FLIGHT_ARRIVAL", "id": "88888888-8888-8888-8888-888888888888"},
                  "destinationSource": {"kind": "HOTEL", "id": "99999999-9999-9999-9999-999999999999"},
                  "originTimeAsPlanned": {"utc": "2026-09-14T17:30:00Z", "zone": "America/Denver"},
                  "destinationTimeAsPlanned": null
                }
                """;

        GroundTransferPlanned event = deserialize(json, GroundTransferPlanned.class);

        assertThat(event.originSource())
                .isEqualTo(new EndpointSource.FlightArrival(
                        FlightId.of(UUID.fromString("88888888-8888-8888-8888-888888888888"))));
        assertThat(event.destinationSource())
                .isEqualTo(new EndpointSource.Hotel(
                        HotelBookingId.of(UUID.fromString("99999999-9999-9999-9999-999999999999"))));
        assertThat(event.originTimeAsPlanned())
                .as("the flight's landing the ride was planned around (D2b)")
                .isEqualTo(ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, 11, 30),
                                                    ZoneId.of("America/Denver")));
        assertThat(event.destinationTimeAsPlanned())
                .as("a hotel is held to its days, never to a time")
                .isNull();
    }

    /**
     * A change is a full snapshot of the ride under the same id, sources and times as planned
     * included, born with every field {@code GroundTransferPlanned} has today (plan D6).
     */
    @Test
    void groundTransferChangedSampleDeserializes() {
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "originAirportCode": "DEN",
                  "originName": "",
                  "origin": {
                    "street": "",
                    "city": "Denver",
                    "region": "CO",
                    "postalCode": "",
                    "country": "US",
                    "locationForMatching": "Denver"
                  },
                  "destinationAirportCode": "",
                  "destinationName": "Marriott Lone Tree",
                  "destination": {
                    "street": "10345 Park Meadows Dr",
                    "city": "Lone Tree",
                    "region": "CO",
                    "postalCode": "80124",
                    "country": "US",
                    "locationForMatching": "Lone Tree"
                  },
                  "departsAt": {"utc": "2026-09-14T18:00:00Z", "zone": "America/Denver"},
                  "arrivesAt": {"utc": "2026-09-14T18:45:00Z", "zone": "America/Denver"},
                  "mode": "A16 hotel shuttle",
                  "originSource": {"kind": "FLIGHT_ARRIVAL", "id": "88888888-8888-8888-8888-888888888888"},
                  "destinationSource": {"kind": "HOTEL", "id": "99999999-9999-9999-9999-999999999999"},
                  "originTimeAsPlanned": {"utc": "2026-09-14T17:30:00Z", "zone": "America/Denver"},
                  "destinationTimeAsPlanned": null
                }
                """;

        GroundTransferChanged event = deserialize(json, GroundTransferChanged.class);

        assertThat(event.groundTransferId().id())
                .isEqualTo(UUID.fromString("77777777-7777-7777-7777-777777777777"));
        assertThat(event.originAirportCode())
                .isEqualTo("DEN");
        assertThat(event.destinationName())
                .isEqualTo("Marriott Lone Tree");
        assertThat(event.destination().locationForMatching())
                .isEqualTo("Lone Tree");
        assertThat(event.departsAt().localDateTime().toString())
                .isEqualTo("2026-09-14T12:00");
        assertThat(event.arrivesAt().localDateTime().toString())
                .isEqualTo("2026-09-14T12:45");
        assertThat(event.mode())
                .isEqualTo("A16 hotel shuttle");
        assertThat(event.originSource())
                .isEqualTo(new EndpointSource.FlightArrival(
                        FlightId.of(UUID.fromString("88888888-8888-8888-8888-888888888888"))));
        assertThat(event.destinationSource())
                .isEqualTo(new EndpointSource.Hotel(
                        HotelBookingId.of(UUID.fromString("99999999-9999-9999-9999-999999999999"))));
        assertThat(event.originTimeAsPlanned())
                .isEqualTo(ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 9, 14, 11, 30),
                                                    ZoneId.of("America/Denver")));
        assertThat(event.destinationTimeAsPlanned())
                .isNull();
    }

    /** Still fine (D2d): one end of a ride, and the moment it is now planned around. */
    @Test
    void transferEndpointMoveAcceptedSampleDeserializes() {
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "side": "ORIGIN",
                  "timeAsPlanned": {"utc": "2026-11-20T14:00:00Z", "zone": "Europe/Berlin"}
                }
                """;

        TransferEndpointMoveAccepted event = deserialize(json, TransferEndpointMoveAccepted.class);

        assertThat(event.groundTransferId().id())
                .isEqualTo(UUID.fromString("77777777-7777-7777-7777-777777777777"));
        assertThat(event.side())
                .isEqualTo(TransferSide.ORIGIN);
        assertThat(event.timeAsPlanned())
                .as("the flight's new landing, 3:00 PM in Berlin")
                .isEqualTo(ZonedTimestamp.fromLocal(LocalDateTime.of(2026, 11, 20, 15, 0),
                                                    ZoneId.of("Europe/Berlin")));
    }

    /**
     * The same event once a mode has been recorded. The sample above is deliberately left as it
     * was: together the two say that a transfer stored before the field existed and one stored
     * after it both read back correctly.
     */
    @Test
    void groundTransferPlannedWithAModeSampleDeserializes() {
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "originAirportCode": "DEN",
                  "originName": "",
                  "origin": {
                    "street": "",
                    "city": "Denver",
                    "region": "",
                    "postalCode": "",
                    "country": "",
                    "locationForMatching": "Denver"
                  },
                  "destinationAirportCode": "",
                  "destinationName": "Marriott Lone Tree",
                  "destination": {
                    "street": "10345 Park Meadows Dr",
                    "city": "Lone Tree",
                    "region": "CO",
                    "postalCode": "80124",
                    "country": "US",
                    "locationForMatching": "Lone Tree"
                  },
                  "departsAt": {"utc": "2026-09-14T18:00:00Z", "zone": "America/Denver"},
                  "arrivesAt": {"utc": "2026-09-14T18:45:00Z", "zone": "America/Denver"},
                  "mode": "A16 hotel shuttle"
                }
                """;

        GroundTransferPlanned event = deserialize(json, GroundTransferPlanned.class);

        assertThat(event.mode())
                .isEqualTo("A16 hotel shuttle");
    }

    @Test
    void groundTransferCancelledSampleDeserializes() {
        // The id alone: unlike a cancelled hotel there is no reason to record, because a transfer
        // has no booking to explain away — the entry being wrong is the usual reason it is going.
        String json = """
                {
                  "groundTransferId": {"id": "77777777-7777-7777-7777-777777777777"}
                }
                """;

        GroundTransferCancelled event = deserialize(json, GroundTransferCancelled.class);

        assertThat(event.groundTransferId().id())
                .isEqualTo(UUID.fromString("77777777-7777-7777-7777-777777777777"));
    }

    // The pre-zone samples that stood here (bare wall-clock datetimes for hotels, trains, flights,
    // gatherings) went with the datetime rungs on 2026-10-08: no restorable backup holds that shape
    // any more, and EventPayloadUpcasterTest pins that such a row now fails loud.

    @Test
    void trainCancelledSampleDeserializes() {
        // The trip id and an optional note. Additive: a new event type at schema_version 1, so no
        // existing TrainBooked payload changed shape and every earlier backup still restores.
        String json = """
                {
                  "tripId": {"id": "77777777-7777-7777-7777-777777777777"},
                  "reason": "Rebooked for the 17th"
                }
                """;

        TrainCancelled event = deserialize(json, TrainCancelled.class);

        assertThat(event.tripId().id())
                .isEqualTo(UUID.fromString("77777777-7777-7777-7777-777777777777"));
        assertThat(event.reason())
                .isEqualTo("Rebooked for the 17th");
    }

    @Test
    void trainCancelledWithNoReasonDeserializesToTheEmptyString() {
        // The reason is optional, so a payload written without one must not produce a null String
        // (no-null-Strings rule) — the compact constructor is what makes that true on the way in.
        String json = """
                {
                  "tripId": {"id": "77777777-7777-7777-7777-777777777777"}
                }
                """;

        TrainCancelled event = deserialize(json, TrainCancelled.class);

        assertThat(event.reason())
                .isEqualTo("");
    }

    @Test
    void flightCancelledSampleDeserializes() {
        // Additive, like TrainCancelled: a new event type at schema_version 1.
        String json = """
                {
                  "flightId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "reason": "Rebooked on UA58",
                  "cancelledOn": "2026-09-29T17:00:00Z"
                }
                """;

        FlightCancelled event = deserialize(json, FlightCancelled.class);

        assertThat(event.flightId().id())
                .isEqualTo(UUID.fromString("88888888-8888-8888-8888-888888888888"));
        assertThat(event.reason())
                .isEqualTo("Rebooked on UA58");
        assertThat(event.cancelledOn())
                .isEqualTo(Instant.parse("2026-09-29T17:00:00Z"));
    }

    @Test
    void familyNotifiedSampleDeserializes() {
        // Additive, schema_version 1. No recipient and no prose: the address is configuration, and
        // the words family read are rebuilt, never stored.
        String json = """
                {
                  "subject": {"kind": "FLIGHT", "id": "88888888-8888-8888-8888-888888888888"},
                  "fact": "FLIGHT_BOOKED",
                  "notifiedAt": "2026-10-05T17:00:00Z"
                }
                """;

        FamilyNotified event = deserialize(json, FamilyNotified.class);

        assertThat(event.subject())
                .isEqualTo(NotifiedSubject.flight(
                        FlightId.of(UUID.fromString("88888888-8888-8888-8888-888888888888"))));
        assertThat(event.fact())
                .isEqualTo(NotifiedFact.FLIGHT_BOOKED);
        assertThat(event.notifiedAt())
                .isEqualTo(Instant.parse("2026-10-05T17:00:00Z"));
    }

    @Test
    void familyNotifiedForAnItineraryDeserializes() {
        String json = """
                {
                  "subject": {"kind": "FLIGHT_ITINERARY", "id": "99999999-9999-9999-9999-999999999999"},
                  "fact": "ITINERARY_BOOKED",
                  "notifiedAt": "2026-10-05T17:00:00Z"
                }
                """;

        FamilyNotified event = deserialize(json, FamilyNotified.class);

        assertThat(event.subject().kind())
                .isEqualTo(NotifiedSubject.Kind.FLIGHT_ITINERARY);
        assertThat(event.fact())
                .isEqualTo(NotifiedFact.ITINERARY_BOOKED);
    }

    @Test
    void familyNotifiedThatAnItineraryChangedDeserializes() {
        // Additive enum value, 2026-11-14 (FlightItineraryRebookingPlan D5): no schema version or upcaster.
        String json = """
                {
                  "subject": {"kind": "FLIGHT_ITINERARY", "id": "99999999-9999-9999-9999-999999999999"},
                  "fact": "ITINERARY_CHANGED",
                  "notifiedAt": "2026-11-14T17:00:00Z"
                }
                """;

        FamilyNotified event = deserialize(json, FamilyNotified.class);

        assertThat(event.fact())
                .isEqualTo(NotifiedFact.ITINERARY_CHANGED);
    }

    @Test
    void familyNotifiedThatAFlightWasCancelledDeserializes() {
        // Additive enum value, 2026-11-16 (one flight cancelled on its own): no schema version or upcaster.
        String json = """
                {
                  "subject": {"kind": "FLIGHT", "id": "99999999-9999-9999-9999-999999999999"},
                  "fact": "FLIGHT_CANCELLED",
                  "notifiedAt": "2026-11-16T17:00:00Z"
                }
                """;

        FamilyNotified event = deserialize(json, FamilyNotified.class);

        assertThat(event.fact())
                .isEqualTo(NotifiedFact.FLIGHT_CANCELLED);
    }

    @Test
    void familyNotifiedThatAnItineraryWasCancelledDeserializes() {
        // Additive: a new value of the existing NotifiedFact enum, so no schema version or upcaster.
        String json = """
                {
                  "subject": {"kind": "FLIGHT_ITINERARY", "id": "99999999-9999-9999-9999-999999999999"},
                  "fact": "ITINERARY_CANCELLED",
                  "notifiedAt": "2026-10-06T17:00:00Z"
                }
                """;

        FamilyNotified event = deserialize(json, FamilyNotified.class);

        assertThat(event.fact())
                .isEqualTo(NotifiedFact.ITINERARY_CANCELLED);
        assertThat(event.subject().kind())
                .isEqualTo(NotifiedSubject.Kind.FLIGHT_ITINERARY);
    }

    @Test
    void familyNotifiedAboutAConferenceDeserializes() {
        // Additive: a new Kind and two new NotifiedFact values on the existing shape, so no schema
        // version bump and no upcaster, and a backup taken before them restores unchanged.
        String going = """
                {
                  "subject": {"kind": "CONFERENCE", "id": "77777777-7777-7777-7777-777777777777"},
                  "fact": "CONFERENCE_GOING",
                  "notifiedAt": "2026-10-05T17:00:00Z"
                }
                """;
        String notGoing = going.replace("CONFERENCE_GOING", "CONFERENCE_NOT_GOING");

        FamilyNotified goingEvent = deserialize(going, FamilyNotified.class);
        FamilyNotified notGoingEvent = deserialize(notGoing, FamilyNotified.class);

        assertThat(goingEvent.subject())
                .isEqualTo(NotifiedSubject.conference(
                        ConferenceId.of(UUID.fromString("77777777-7777-7777-7777-777777777777"))));
        assertThat(goingEvent.fact())
                .isEqualTo(NotifiedFact.CONFERENCE_GOING);
        assertThat(notGoingEvent.fact())
                .isEqualTo(NotifiedFact.CONFERENCE_NOT_GOING);
    }

    @Test
    void flightCancelledWithNoCauseReadsAsManual() {
        // Every FlightCancelled stored before `cause` existed: none of them is reinstatable.
        String json = """
                {
                  "flightId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "reason": "Airline schedule change",
                  "cancelledOn": "2026-09-29T17:00:00Z"
                }
                """;

        FlightCancelled event = deserialize(json, FlightCancelled.class);

        assertThat(event.cause())
                .isEqualTo(FlightCancellationCause.MANUAL);
    }

    @Test
    void flightCancelledSampleWithACauseDeserializes() {
        String json = """
                {
                  "flightId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "reason": "Airline schedule change",
                  "cancelledOn": "2026-10-04T17:00:00Z",
                  "cause": "AIRLINE_SCHEDULE_CHANGE"
                }
                """;

        FlightCancelled event = deserialize(json, FlightCancelled.class);

        assertThat(event.cause())
                .isEqualTo(FlightCancellationCause.AIRLINE_SCHEDULE_CHANGE);
    }

    @Test
    void flightCancelledDroppedByARebookingDeserializesWithItsCause() {
        // Additive enum value, 2026-11-14 (FlightItineraryRebookingPlan D2).
        String json = """
                {
                  "flightId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "reason": "Rebooked",
                  "cancelledOn": "2026-11-14T17:00:00Z",
                  "cause": "REBOOKED"
                }
                """;

        FlightCancelled event = deserialize(json, FlightCancelled.class);

        assertThat(event.cause())
                .isEqualTo(FlightCancellationCause.REBOOKED);
        assertThat(event.reason())
                .isEqualTo("Rebooked");
    }

    @Test
    void flightCancelledWithNoReasonDeserializesToTheEmptyString() {
        String json = """
                {
                  "flightId": {"id": "88888888-8888-8888-8888-888888888888"},
                  "cancelledOn": "2026-09-29T17:00:00Z"
                }
                """;

        FlightCancelled event = deserialize(json, FlightCancelled.class);

        assertThat(event.reason())
                .isEqualTo("");
    }

    @Test
    void flightItineraryBookedSampleDeserializes() {
        // Additive, schema_version 1. The flight ids are the FlightBooked events of the same append.
        String json = """
                {
                  "itineraryId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "airline": "United Airlines",
                  "confirmationCode": "MD7LKB",
                  "flightIds": [
                    {"id": "11111111-1111-1111-1111-111111111111"},
                    {"id": "22222222-2222-2222-2222-222222222222"}
                  ]
                }
                """;

        FlightItineraryBooked event = deserialize(json, FlightItineraryBooked.class);

        assertThat(event.itineraryId().id())
                .isEqualTo(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        assertThat(event.airline())
                .isEqualTo("United Airlines");
        assertThat(event.confirmationCode())
                .isEqualTo("MD7LKB");
        assertThat(event.flightIds())
                .extracting(FlightId::id)
                .containsExactly(UUID.fromString("11111111-1111-1111-1111-111111111111"),
                        UUID.fromString("22222222-2222-2222-2222-222222222222"));
    }

    @Test
    void flightItineraryCancelledSampleDeserializes() {
        // Additive, schema_version 1. The per-leg FlightCancelled events ride in the same append.
        String json = """
                {
                  "itineraryId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "reason": "Trip called off",
                  "cancelledOn": "2026-10-02T12:00:00Z"
                }
                """;

        FlightItineraryCancelled event = deserialize(json, FlightItineraryCancelled.class);

        assertThat(event.itineraryId().id())
                .isEqualTo(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        assertThat(event.reason())
                .isEqualTo("Trip called off");
        assertThat(event.cancelledOn())
                .isEqualTo(Instant.parse("2026-10-02T12:00:00Z"));
    }

    @Test
    void flightItineraryCancelledWithNoReasonDeserializesToTheEmptyString() {
        String json = """
                {
                  "itineraryId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "cancelledOn": "2026-10-02T12:00:00Z"
                }
                """;

        FlightItineraryCancelled event = deserialize(json, FlightItineraryCancelled.class);

        assertThat(event.reason())
                .isEqualTo("");
    }

    @Test
    void flightItineraryChangedDeserializesWithItsMembership() {
        String json = """
                {
                  "itineraryId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "flightIds": [
                    {"id": "11111111-1111-1111-1111-111111111111"},
                    {"id": "22222222-2222-2222-2222-222222222222"}
                  ],
                  "reason": "Airline schedule change",
                  "changedOn": "2026-10-03T12:00:00Z"
                }
                """;

        FlightItineraryChanged event = deserialize(json, FlightItineraryChanged.class);

        assertThat(event.itineraryId().id())
                .isEqualTo(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        assertThat(event.flightIds())
                .extracting(FlightId::id)
                .containsExactly(UUID.fromString("11111111-1111-1111-1111-111111111111"),
                        UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.reason())
                .isEqualTo("Airline schedule change");
        assertThat(event.changedOn())
                .isEqualTo(Instant.parse("2026-10-03T12:00:00Z"));
    }

    @Test
    void flightItineraryRebookedDeserializesWithItsMembership() {
        // New event, schema_version 1, 2026-11-14 (FlightItineraryRebookingPlan D1).
        String json = """
                {
                  "itineraryId": {"id": "99999999-9999-9999-9999-999999999999"},
                  "flightIds": [
                    {"id": "11111111-1111-1111-1111-111111111111"},
                    {"id": "22222222-2222-2222-2222-222222222222"}
                  ],
                  "reason": "Rebooked",
                  "rebookedOn": "2026-11-14T12:00:00Z"
                }
                """;

        FlightItineraryRebooked event = deserialize(json, FlightItineraryRebooked.class);

        assertThat(event.itineraryId().id())
                .isEqualTo(UUID.fromString("99999999-9999-9999-9999-999999999999"));
        assertThat(event.flightIds())
                .extracting(FlightId::id)
                .containsExactly(UUID.fromString("11111111-1111-1111-1111-111111111111"),
                        UUID.fromString("22222222-2222-2222-2222-222222222222"));
        assertThat(event.reason())
                .isEqualTo("Rebooked");
        assertThat(event.rebookedOn())
                .isEqualTo(Instant.parse("2026-11-14T12:00:00Z"));
    }

    // The shapes retired by LocationCodesUpcaster, copied from production (backup 2026-10-08): a
    // country stored as a name, and a US or Canadian region spelled out. Frozen — add, never edit.

    @Test
    void legacyHotelBookedCountryAndStateNamesAreUpcastToCodes() {
        String json = """
                {
                  "address": {"city": "Denver", "region": "Colorado", "street": "3601 North Brighton Boulevard",
                              "country": "United States", "postalCode": "80216", "locationForMatching": "Denver"},
                  "checkIn": {"utc": "2026-09-21T21:00:00Z", "zone": "America/Denver"},
                  "mapsUrl": "",
                  "cancelBy": {"utc": "2026-09-20T21:00:00Z", "zone": "America/Denver"},
                  "checkOut": {"utc": "2026-09-26T17:00:00Z", "zone": "America/Denver"},
                  "hotelName": "Cambria Hotel Denver Downtown RiNo",
                  "bookingIntent": "TENTATIVE",
                  "hotelBookingId": {"id": "11fa67e9-f0af-4977-a8cc-f4402be16991"}
                }
                """;

        HotelBooked event = deserializeLegacy(json, "HotelBooked", 2, HotelBooked.class);

        assertThat(event.address().country())
                .isEqualTo("US");
        assertThat(event.address().region())
                .isEqualTo("CO");
    }

    @Test
    void legacyTrainBookedStationCountryNamesAreUpcastToCodes() {
        String json = """
                {
                  "tripId": {"id": "21c41742-3435-4d90-85c2-73abc146d389"},
                  "serviceId": "GWR - St Pancras - Didcot Parkway",
                  "arrivalStation": {"city": "Oxfordshire", "name": "Didcot Parkway (DID)", "country": "UK", "mapsUrl": ""},
                  "arrivalDateTime": {"utc": "2026-06-17T12:37:00Z", "zone": "Europe/London"},
                  "departureStation": {"city": "London", "name": "London St Pancras Int'l (STP) East ",
                                       "country": "UK", "mapsUrl": ""},
                  "departureDateTime": {"utc": "2026-06-17T11:30:00Z", "zone": "Europe/London"}
                }
                """;

        TrainBooked event = deserializeLegacy(json, "TrainBooked", 2, TrainBooked.class);

        assertThat(event.departureStation().country())
                .isEqualTo("GB");
        assertThat(event.arrivalStation().country())
                .isEqualTo("GB");
        assertThat(event.arrivalStation().city())
                .as("the rung changes format only; Didcot is the eager migration's correction")
                .isEqualTo("Oxfordshire");
    }

    @Test
    void legacyConferencePlannedVenueCountryNameIsUpcastToItsCode() {
        String json = """
                {
                  "name": "Devnexus 2027",
                  "format": "CALL_FOR_PAPERS",
                  "endDate": {"utc": "2027-04-07T21:00:00Z", "zone": "America/New_York"},
                  "infoUrl": "https://devnexus.com/",
                  "startDate": {"utc": "2027-04-05T13:00:00Z", "zone": "America/New_York"},
                  "venueName": "GEORGIA WORLD CONGRESS CENTER",
                  "conferenceId": {"id": "e0684bf2-fc0a-4bce-8732-f3248900154a"},
                  "venueAddress": {"city": "Atlanta", "region": "", "street": "", "country": "United States",
                                   "postalCode": "", "locationForMatching": "Atlanta"}
                }
                """;

        ConferencePlanned event = deserializeLegacy(json, "ConferencePlanned", 3, ConferencePlanned.class);

        assertThat(event.venueAddress().country())
                .isEqualTo("US");
        assertThat(event.venueAddress().region())
                .as("a missing state stays missing; GA is the eager migration's correction")
                .isEmpty();
    }

    @Test
    void legacyGatheringPlannedCountryAndProvinceNamesAreUpcastToCodes() {
        String json = """
                {
                  "title": "Rush Fiftysomething",
                  "endsAt": {"utc": "2026-08-10T03:30:00Z", "zone": "America/Toronto"},
                  "infoUrl": "",
                  "location": {"city": "Toronto", "region": "Ontario", "street": "40 Bay St.", "country": "Canada",
                               "postalCode": "M5J 2L2", "locationForMatching": "Toronto"},
                  "speaking": false,
                  "startsAt": {"utc": "2026-08-09T23:30:00Z", "zone": "America/Toronto"},
                  "venueName": "Scotiabank Arena",
                  "gatheringId": {"id": "16fdd9e2-bddb-426c-bb63-0928b1a5cbfc"}
                }
                """;

        GatheringPlanned event = deserializeLegacy(json, "GatheringPlanned", 2, GatheringPlanned.class);

        assertThat(event.location().country())
                .isEqualTo("CA");
        assertThat(event.location().region())
                .isEqualTo("ON");
    }

    @Test
    void legacyGroundTransferPlannedConvertsTheTypedEndAndLeavesTheBlankAirportEnd() {
        String json = """
                {
                  "mode": "Uber/Lyft",
                  "origin": {"city": "Denver", "region": "", "street": "", "country": "", "postalCode": "",
                             "locationForMatching": "Denver"},
                  "arrivesAt": {"utc": "2026-10-11T20:30:00Z", "zone": "America/Denver"},
                  "departsAt": {"utc": "2026-10-11T19:30:00Z", "zone": "America/Denver"},
                  "originName": "",
                  "destination": {"city": "Lone Tree", "region": "Colorado", "street": "10345 Park Meadows Drive",
                                  "country": "United States", "postalCode": "80124", "locationForMatching": "Lone Tree"},
                  "destinationName": "Denver Marriott South at Park Meadows",
                  "groundTransferId": {"id": "ff128618-f281-480d-b608-782c4b5e056d"},
                  "originAirportCode": "DEN",
                  "destinationAirportCode": ""
                }
                """;

        GroundTransferPlanned event = deserializeLegacy(json, "GroundTransferPlanned", 1, GroundTransferPlanned.class);

        assertThat(event.destination().country())
                .isEqualTo("US");
        assertThat(event.destination().region())
                .isEqualTo("CO");
        assertThat(event.origin().country())
                .as("the airport end is completed by the eager migration, not on read")
                .isEmpty();
    }

    @Test
    void legacyPrivateEventPlannedCountryAndStateNamesAreUpcastToCodes() {
        String json = """
                {
                  "title": "Speakers's Dinner dev2next",
                  "endsAt": {"utc": "2026-10-14T03:00:00Z", "zone": "America/Denver"},
                  "location": {"city": "Centennial", "region": "Colorado", "street": "10601 East Easter Avenue",
                               "country": "United States", "postalCode": "80112", "locationForMatching": "Centennial"},
                  "startsAt": {"utc": "2026-10-14T01:00:00Z", "zone": "America/Denver"},
                  "venueName": "TopGolf",
                  "privateEventId": {"id": "78ef6b7a-5ce6-448f-8be8-a7e683301d9f"}
                }
                """;

        PrivateEventPlanned event = deserializeLegacy(json, "PrivateEventPlanned", 1, PrivateEventPlanned.class);

        assertThat(event.location().country())
                .isEqualTo("US");
        assertThat(event.location().region())
                .isEqualTo("CO");
    }

    @Test
    void bookingEmailReceivedDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "messageId": {"value": "<original@hotel.example>"},
                  "senderName": "Holiday Inn Hotels & Resorts",
                  "senderAddress": "HolidayInn@tx.ihg.com",
                  "subject": "Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed.",
                  "receivedAt": "2026-12-01T19:55:35Z"
                }
                """;

        BookingEmailReceived event = deserialize(json, BookingEmailReceived.class);

        assertThat(event)
                .isEqualTo(new BookingEmailReceived(
                        BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")),
                        new EmailMessageId("<original@hotel.example>"),
                        "Holiday Inn Hotels & Resorts", "HolidayInn@tx.ihg.com",
                        "Your reservation at Holiday Inn Lindenfeld - Bayside is confirmed.",
                        Instant.parse("2026-12-01T19:55:35Z")));
    }

    /** Wall-clock dates and times as the email wrote them; the zone is never named, so none is stored. */
    @Test
    void hotelConfirmationReadDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "sender": "MARRIOTT",
                  "hotelName": "Fairfield by Marriott Inn & Suites Westbrook",
                  "address": "400 West Example Boulevard Westbrook, California 92001 USA",
                  "checkIn": "2026-12-09",
                  "checkOut": "2026-12-11",
                  "checkInTime": "15:00:00",
                  "checkOutTime": "12:00:00",
                  "confirmationNumber": "0X1234ABCD",
                  "freeCancellationUntil": "2026-12-07T17:59:00"
                }
                """;

        HotelConfirmationRead event = deserialize(json, HotelConfirmationRead.class);

        assertThat(event)
                .isEqualTo(new HotelConfirmationRead(
                        BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")),
                        HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook",
                        "400 West Example Boulevard Westbrook, California 92001 USA",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11),
                        LocalTime.of(15, 0), LocalTime.of(12, 0),
                        "0X1234ABCD", LocalDateTime.of(2026, 12, 7, 17, 59)));
    }

    /** {@code total} arrived 2026-12-01, additive at version 1; the samples above predate it and still read. */
    @Test
    void hotelConfirmationReadWithATotalDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "sender": "IHG",
                  "hotelName": "Holiday Inn Lindenfeld - Bayside",
                  "address": "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                  "checkIn": "2026-12-09",
                  "checkOut": "2026-12-11",
                  "checkInTime": "15:00:00",
                  "checkOutTime": "11:00:00",
                  "confirmationNumber": "61234567",
                  "freeCancellationUntil": "2026-12-03T18:00:00",
                  "total": {"amount": 334.92, "currency": "USD"}
                }
                """;

        HotelConfirmationRead event = deserialize(json, HotelConfirmationRead.class);

        assertThat(event.total())
                .isEqualTo(new StayTotal(new BigDecimal("334.92"), "USD"));
    }

    @Test
    void hotelConfirmationReadWithoutTimesDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "sender": "IHG",
                  "hotelName": "Holiday Inn Lindenfeld - Bayside",
                  "address": "1200 Harbor View Road, Lindenfeld, CA 92000 United States",
                  "checkIn": "2026-12-09",
                  "checkOut": "2026-12-11",
                  "checkInTime": null,
                  "checkOutTime": null,
                  "confirmationNumber": "61234567",
                  "freeCancellationUntil": null
                }
                """;

        HotelConfirmationRead event = deserialize(json, HotelConfirmationRead.class);

        assertThat(event.checkInTime())
                .isNull();
        assertThat(event.freeCancellationUntil())
                .isNull();
    }

    /** Born 2026-12-02 with Marriott's cancellation handler; the two numbers are not the same thing. */
    @Test
    void hotelCancellationReadDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "sender": "MARRIOTT",
                  "hotelName": "Fairfield by Marriott Inn & Suites Westbrook",
                  "confirmationNumber": "0X1234ABCD",
                  "cancellationNumber": "0C5678WXYZ",
                  "checkIn": "2026-12-09",
                  "checkOut": "2026-12-11"
                }
                """;

        HotelCancellationRead event = deserialize(json, HotelCancellationRead.class);

        assertThat(event)
                .isEqualTo(new HotelCancellationRead(
                        BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")),
                        HotelEmailSender.MARRIOTT,
                        "Fairfield by Marriott Inn & Suites Westbrook",
                        "0X1234ABCD",
                        "0C5678WXYZ",
                        LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 11)));
    }

    @Test
    void bookingEmailLinkedDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "hotelBookingId": {"id": "33333333-3333-3333-3333-333333333333"},
                  "linkedAt": "2026-12-01T20:00:00Z"
                }
                """;

        BookingEmailLinked event = deserialize(json, BookingEmailLinked.class);

        assertThat(event)
                .isEqualTo(new BookingEmailLinked(
                        BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")),
                        HotelBookingId.of(UUID.fromString("33333333-3333-3333-3333-333333333333")),
                        Instant.parse("2026-12-01T20:00:00Z")));
    }

    @Test
    void bookingEmailDismissedDeserializes() {
        String json = """
                {
                  "bookingEmailId": {"id": "11111111-1111-1111-1111-111111111111"},
                  "dismissedAt": "2026-12-01T20:00:00Z"
                }
                """;

        BookingEmailDismissed event = deserialize(json, BookingEmailDismissed.class);

        assertThat(event)
                .isEqualTo(new BookingEmailDismissed(
                        BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111")),
                        Instant.parse("2026-12-01T20:00:00Z")));
    }

    @Test
    void unhandledBookingEmailReminderSentDeserializes() {
        String json = """
                {
                  "day": "2026-12-03",
                  "bookingEmailIds": [
                    {"id": "44444444-4444-4444-4444-444444444444"},
                    {"id": "11111111-1111-1111-1111-111111111111"}
                  ],
                  "sentAt": "2026-12-03T16:30:00Z"
                }
                """;

        UnhandledBookingEmailReminderSent event = deserialize(json, UnhandledBookingEmailReminderSent.class);

        assertThat(event)
                .isEqualTo(new UnhandledBookingEmailReminderSent(
                        LocalDate.of(2026, 12, 3),
                        List.of(BookingEmailId.of(UUID.fromString("44444444-4444-4444-4444-444444444444")),
                                BookingEmailId.of(UUID.fromString("11111111-1111-1111-1111-111111111111"))),
                        Instant.parse("2026-12-03T16:30:00Z")));
    }

    private static <T> T deserialize(String json, Class<T> type) {
        return MAPPER.readValue(json, type);
    }

    /**
     * Binds a payload written in a pre-migration shape the way production reads it: through
     * {@link EventPayloadUpcaster} first, climbing from the schema version the row was stored at.
     * Deliberately still uses the strict {@link #MAPPER}, so a legacy key the upcaster forgot to
     * consume fails the test rather than being ignored.
     */
    private static <T> T deserializeLegacy(String json, String logicalType, int storedVersion, Class<T> type) {
        JsonNode upcast = UPCASTER.upcast(logicalType, MAPPER.readTree(json), storedVersion);
        return MAPPER.treeToValue(upcast, type);
    }
}
