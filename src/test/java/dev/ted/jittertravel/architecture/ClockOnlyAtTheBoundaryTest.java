package dev.ted.jittertravel.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import dev.ted.jittertravel.infrastructure.EventSourcingConfig;
import dev.ted.jittertravel.infrastructure.EventStore;
import dev.ted.jittertravel.infrastructure.FamilyNotificationActuator;
import dev.ted.jittertravel.infrastructure.PostgresPersister;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architecture guard: the {@link Clock} is read at the boundary, and everything inward is handed
 * {@code now} (CLAUDE.md, "Time comes from the injected Clock": "capture it at the boundary and pass
 * it inward"). {@code NoAmbientClockReadsTest} keeps production off the system clock; this keeps
 * the injected one where it belongs.
 * <p>
 * <strong>Why a second rule.</strong> A class that takes a {@code Clock} and asks it the time is
 * obeying the first rule and still cannot be tested by stating a time: its test has to build a
 * clock it can wind forward between calls. The morning reminder's actuator shipped that way on
 * 2026-12-03, and its tests needed a hand-written mutable {@code Clock} and a loop of 24 ticks to
 * say "asked once" (Ted, 2026-12-03). Handed {@code now}, the same test is two calls with their
 * times written at the call.
 * <p>
 * Two rules, one each side:
 * <ul>
 *   <li><strong>Production:</strong> only a boundary may depend on {@code Clock} — a controller or
 *       controller advice, a class with a {@code @Scheduled} method, the configuration that makes
 *       the clock, and the two classes that stamp a stored row's own time ({@link EventStore},
 *       {@link PostgresPersister}).</li>
 *   <li><strong>Tests:</strong> no hand-written {@code Clock} subclass. Use {@code Clock.fixed}, or
 *       call the code with the {@code now} it should see.</li>
 * </ul>
 * Each has one named exemption, recorded with its reason below; neither list is a place to add to
 * quietly.
 */
class ClockOnlyAtTheBoundaryTest {

    /**
     * A reactor, run on the event store's worker thread, which reads the clock in {@code react}.
     * Fixing it means the store passing the time to every reactor; recorded in
     * {@code docs/Cleanup_Tasks.md} ("FamilyNotificationActuator reads the clock itself").
     */
    private static final Set<Class<?>> PRODUCTION_EXEMPT = Set.of(FamilyNotificationActuator.class);

    /**
     * {@code PostgresPersisterTest.AdvancingClock}: a clock that moves on every read, so commands
     * written in one test get distinct timestamps. Sanctioned by CLAUDE.md ("use an advancing clock
     * only when the behaviour under test genuinely depends on time passing"): the persister stamps
     * rows itself, so there is no {@code now} to hand it.
     */
    private static final Set<String> TEST_EXEMPT = Set.of(
            "dev.ted.jittertravel.infrastructure.PostgresPersisterTest$AdvancingClock");

    private static final ArchRule CLOCK_ONLY_AT_THE_BOUNDARY = noClasses()
            .that(areNotABoundary())
            .should().dependOnClassesThat().areAssignableTo(Clock.class)
            .because("the boundary reads the clock and passes now inward, so a test states the time "
                     + "instead of winding a clock");

    private static final ArchRule NO_HAND_WRITTEN_CLOCKS = noClasses()
            .that(areNotExemptTestClocks())
            .should().beAssignableTo(Clock.class)
            .because("a test either uses Clock.fixed or hands the code the now it should see");

    @Test
    void onlyABoundaryDependsOnTheClock() {
        CLOCK_ONLY_AT_THE_BOUNDARY.check(ProjectClasses.PRODUCTION);
    }

    @Test
    void testsWriteNoClockOfTheirOwn() {
        NO_HAND_WRITTEN_CLOCKS.check(ProjectClasses.TESTS.that(areNotThisGuardsOwnOffenders()));
    }

    /* Each rule is checked against a class that breaks it: a guard only ever run over clean code
     * passes just as well when it sees nothing. */

    @Test
    void aServiceThatTakesAClockBreaksTheProductionRule() {
        assertThat(CLOCK_ONLY_AT_THE_BOUNDARY.evaluate(new ClassFileImporter().importClasses(AsksTheClock.class))
                                             .hasViolation())
                .isTrue();
    }

    @Test
    void aScheduledBoundaryMayTakeAClockAndAServiceHandedNowNeedsNone() {
        assertThat(CLOCK_ONLY_AT_THE_BOUNDARY.evaluate(new ClassFileImporter().importClasses(
                        ReadsTheClockOnSchedule.class, IsHandedNow.class))
                                             .hasViolation())
                .isFalse();
    }

    @Test
    void aMutableTestClockBreaksTheTestRule() {
        assertThat(NO_HAND_WRITTEN_CLOCKS.evaluate(new ClassFileImporter().importClasses(WindableClock.class))
                                         .hasViolation())
                .isTrue();
    }

    static class AsksTheClock {
        private final Clock clock;

        AsksTheClock(Clock clock) {
            this.clock = clock;
        }

        Instant due() {
            return Instant.now(clock);
        }
    }

    static class IsHandedNow {
        boolean due(Instant now) {
            return now.isAfter(Instant.EPOCH);
        }
    }

    static class ReadsTheClockOnSchedule {
        private final Clock clock;
        private final IsHandedNow inward = new IsHandedNow();

        ReadsTheClockOnSchedule(Clock clock) {
            this.clock = clock;
        }

        @Scheduled(fixedDelay = 1000)
        void tick() {
            inward.due(Instant.now(clock));
        }
    }

    static class WindableClock extends Clock {
        private Instant now = Instant.EPOCH;

        void advance() {
            now = now.plusSeconds(60);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static DescribedPredicate<JavaClass> areNotABoundary() {
        return DescribedPredicate.describe("are not a boundary", javaClass -> !isBoundary(javaClass));
    }

    /** A boundary itself, or a class nested in one, which is part of it. */
    private static boolean isBoundary(JavaClass javaClass) {
        return isBoundaryItself(javaClass) || isBoundaryItself(outermost(javaClass));
    }

    private static boolean isBoundaryItself(JavaClass javaClass) {
        return javaClass.isAnnotatedWith(Controller.class)
               || javaClass.isAnnotatedWith(RestController.class)
               || javaClass.isAnnotatedWith(ControllerAdvice.class)
               || javaClass.getMethods().stream().anyMatch(method -> method.isAnnotatedWith(Scheduled.class))
               || javaClass.isEquivalentTo(EventSourcingConfig.class)
               || javaClass.isEquivalentTo(EventStore.class)
               || javaClass.isEquivalentTo(PostgresPersister.class)
               || PRODUCTION_EXEMPT.stream().anyMatch(javaClass::isEquivalentTo);
    }

    /** A lambda or nested class belongs to the class it is written in. */
    private static JavaClass outermost(JavaClass javaClass) {
        JavaClass current = javaClass;
        while (current.getEnclosingClass().isPresent()) {
            current = current.getEnclosingClass().get();
        }
        return current;
    }

    private static DescribedPredicate<JavaClass> areNotExemptTestClocks() {
        return DescribedPredicate.describe("are not an exempt test clock",
                javaClass -> !TEST_EXEMPT.contains(javaClass.getName()));
    }

    /** This class's own offenders exist to be caught, so the scan of the test tree leaves them out. */
    private static DescribedPredicate<JavaClass> areNotThisGuardsOwnOffenders() {
        return DescribedPredicate.describe("are not this guard's own offenders",
                javaClass -> !javaClass.getName().startsWith(ClockOnlyAtTheBoundaryTest.class.getName() + "$"));
    }
}
