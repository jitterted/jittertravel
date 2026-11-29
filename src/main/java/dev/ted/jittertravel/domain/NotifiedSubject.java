package dev.ted.jittertravel.domain;

/**
 * What a family notification is about: one flight, one itinerary, or one conference, each by its
 * typed id.
 * <p>
 * <strong>A sealed type, one variant per kind</strong> (R14, Ted, 2026-11-28). Until then it was a
 * {@code (Kind, UUID id)} pair, chosen because Jackson would need type annotations to rebuild a
 * sealed hierarchy and {@code domain} may not depend on Jackson ({@code DomainIsPureTest}). That
 * reason no longer holds: an infrastructure serializer ({@code TypedReferenceJson}) writes each variant
 * as the same {@code {"kind", "id"}} pair as before, so stored {@link FamilyNotified} events read
 * back unchanged and the domain carries no annotations.
 * <p>
 * {@link Kind} stays as the variant's id-free name, which is also its stored discriminator.
 */
public sealed interface NotifiedSubject {

    enum Kind {
        /** One flight, entered on its own. */
        FLIGHT,
        /** A whole itinerary: the legs one confirmation booked together, told as one trip. */
        FLIGHT_ITINERARY,
        /** One conference, whatever has happened to it: the subject outlives its commitment. */
        CONFERENCE
    }

    record Flight(FlightId flightId) implements NotifiedSubject {
        public Flight {
            requireId(flightId);
        }
    }

    record FlightItinerary(FlightItineraryId flightItineraryId) implements NotifiedSubject {
        public FlightItinerary {
            requireId(flightItineraryId);
        }
    }

    record Conference(ConferenceId conferenceId) implements NotifiedSubject {
        public Conference {
            requireId(conferenceId);
        }
    }

    private static void requireId(Object id) {
        if (id == null) {
            throw new IllegalArgumentException("A notification's subject has an id");
        }
    }

    static NotifiedSubject flight(FlightId flightId) {
        return new Flight(flightId);
    }

    static NotifiedSubject conference(ConferenceId conferenceId) {
        return new Conference(conferenceId);
    }

    static NotifiedSubject itinerary(FlightItineraryId itineraryId) {
        return new FlightItinerary(itineraryId);
    }

    default Kind kind() {
        return switch (this) {
            case Flight _ -> Kind.FLIGHT;
            case FlightItinerary _ -> Kind.FLIGHT_ITINERARY;
            case Conference _ -> Kind.CONFERENCE;
        };
    }
}
