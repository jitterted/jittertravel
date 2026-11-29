package dev.ted.jittertravel.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import dev.ted.jittertravel.domain.Event;
import org.junit.jupiter.api.Test;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architecture guard for R14 ({@code EventSourcingRulesHeuristics.md}, Ted, 2026-11-28): an id stored
 * in an event is its typed {@code *Id} record, never a bare {@code String} or {@code UUID}, and a
 * reference that can point at more than one kind of thing is a sealed type with one variant per kind,
 * each variant holding that kind's typed id.
 * <p>
 * Why: a {@code (Kind kind, String id)} pair lets a flight's id be stored under {@code HOTEL}, and
 * every reader then parses the string back and guesses. {@code EndpointSource} shipped that way in
 * slice 1 of {@code docs/GroundTransferEndpointReferencesPlan.md} and {@code NotifiedSubject} before
 * it; both were converted the day this rule was written. The stored JSON is unaffected by the rule:
 * an infrastructure serializer writes a sealed reference as the same {@code {"kind", "id"}} pair, so
 * the domain needs no Jackson annotations.
 * <p>
 * It walks every record component reachable from an {@link Event}: nested records, the variants of a
 * sealed interface, and the element types of a collection. A component named {@code id} or ending in
 * {@code Id} whose type is {@code String} or {@code UUID} fails, except inside a typed id record itself
 * (a {@code FlightId} holds its {@code UUID}, which is the point of it) and in {@link #NOT_OUR_IDS}.
 * <p>
 * <strong>Narrower than the rule:</strong> it finds ids by name. An id under another name ("ref",
 * "bookingKey") passes it, so apply the English rule in review and treat this as the floor.
 */
class EventIdsAreTypedTest {

    private static final Pattern ID_NAME = Pattern.compile("^id$|.*Id$");

    /**
     * Components named like an id that are not one of our ids, each with its reason. Adding one is a
     * decision: if the value names something in this app, it is an id and wants a type.
     */
    private static final Set<String> NOT_OUR_IDS = Set.of(
            // The carrier's train number ("ICE 597"), printed on the ticket; not an id we mint.
            "TrainBooked.serviceId",
            "TrainChanged.serviceId",
            // A hand-written registry key that must outlive the code declaring it, and that a human
            // reads in the event log (see the record's Javadoc).
            "OneOffTaskCompleted.taskId"
    );

    @Test
    void everyIdAnEventStoresIsTyped() {
        List<String> untyped = new ArrayList<>();
        Set<Class<?>> seen = new HashSet<>();
        for (JavaClass event : ProjectClasses.PRODUCTION) {
            if (event.isAssignableTo(Event.class) && event.reflect().isRecord()) {
                untypedIdsIn(event.reflect(), untyped, seen);
            }
        }

        assertThat(untyped)
                .as("Ids stored as a bare String or UUID (R14): give each its typed *Id record, and "
                    + "make a reference to one of several kinds a sealed type, one variant per kind")
                .isEmpty();
    }

    @Test
    void theGuardSeesAnUntypedIdWhereverItIsNested() {
        List<String> untyped = new ArrayList<>();

        untypedIdsIn(BreaksTheRule.class, untyped, new HashSet<>());

        assertThat(untyped)
                .as("A guard only ever run over clean code passes just as well when it sees nothing")
                .containsExactlyInAnyOrder(
                        "BreaksTheRule.id",
                        "BreaksTheRule.hotelId",
                        "UntypedPair.id",
                        "UntypedVariant.flightId",
                        "InAList.tripId");
    }

    @Test
    void aTypedIdAndATypedSealedReferencePass() {
        List<String> untyped = new ArrayList<>();

        untypedIdsIn(KeepsTheRule.class, untyped, new HashSet<>());

        assertThat(untyped)
                .as("Typed ids, and a sealed reference whose variants hold them, are the rule kept")
                .isEmpty();
    }

    private static void untypedIdsIn(Class<?> type, List<String> untyped, Set<Class<?>> seen) {
        if (!seen.add(type)) {
            return;
        }
        if (type.isSealed()) {
            Arrays.stream(type.getPermittedSubclasses()).forEach(variant -> untypedIdsIn(variant, untyped, seen));
            return;
        }
        if (!type.isRecord() || isATypedId(type)) {
            return;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            String name = type.getSimpleName() + "." + component.getName();
            boolean bare = component.getType() == String.class || component.getType() == UUID.class;
            if (bare && ID_NAME.matcher(component.getName()).matches() && !NOT_OUR_IDS.contains(name)) {
                untyped.add(name);
            }
            reachableTypes(component.getGenericType()).forEach(reached -> untypedIdsIn(reached, untyped, seen));
        }
    }

    /** {@code FlightId(UUID id)} holds its UUID by design; it is what the rule asks for. */
    private static boolean isATypedId(Class<?> type) {
        return type.getSimpleName().endsWith("Id");
    }

    private static List<Class<?>> reachableTypes(Type type) {
        List<Class<?>> reached = new ArrayList<>();
        if (type instanceof Class<?> plain && plain.getName().startsWith("dev.ted.jittertravel")) {
            reached.add(plain);
        } else if (type instanceof ParameterizedType parameterized) {
            Arrays.stream(parameterized.getActualTypeArguments())
                  .forEach(argument -> reached.addAll(reachableTypes(argument)));
        }
        return reached;
    }

    // Fixtures: one of each shape the rule forbids, and the shapes it asks for.

    record FixtureId(UUID id) {
    }

    record UntypedPair(String kind, String id) {
    }

    sealed interface UntypedReference permits UntypedVariant {
    }

    record UntypedVariant(UUID flightId) implements UntypedReference {
    }

    record InAList(String tripId) {
    }

    record BreaksTheRule(UUID id, String hotelId, UntypedPair pair, UntypedReference reference,
                         List<InAList> legs, String name) {
    }

    sealed interface TypedReference permits TypedVariant, NoReference {
    }

    record TypedVariant(FixtureId fixtureId) implements TypedReference {
    }

    record NoReference() implements TypedReference {
    }

    record KeepsTheRule(FixtureId fixtureId, TypedReference reference, List<FixtureId> others) {
    }
}
