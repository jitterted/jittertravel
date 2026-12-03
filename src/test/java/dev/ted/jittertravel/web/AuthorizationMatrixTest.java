package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.OneOffTasks;
import dev.ted.jittertravel.application.ScheduleGapProjector;
import dev.ted.jittertravel.infrastructure.EventStore;
import dev.ted.jittertravel.infrastructure.PostgresPersister;
import dev.ted.jittertravel.infrastructure.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.web.authentication.rememberme.PersistentTokenRepository;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

/**
 * Canonical, change-friendly statement of the authorization policy as a (role × route → outcome)
 * matrix, verified against the real secured chain ({@link SecurityConfig}).
 * <p>
 * To change the policy, edit the rows in {@link #policy()} and update {@code SecurityConfig}
 * accordingly; a mismatch will fail here pointing at the exact route/role.
 * <p>
 * This is a security-decision-only test: for {@code OK} rows the response may be 200 or 404
 * depending on which controllers are loaded — only the absence of a security redirect matters.
 * Controller-specific behavior is covered by each controller's own test.
 */
@Tag("spring")
@WebMvcTest(GeneralController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {"TED_PASSWORD=testpass", "FAMILY_PASSWORD=testpass",
                                  "REMEMBER_ME_KEY=test-remember-me-key"})
class AuthorizationMatrixTest {

    private enum Outcome { OK, LOGIN, DENIED_HOME }

    @Autowired
    MockMvcTester mockMvc;

    // SecurityConfig's remember-me needs a token store, and a @WebMvcTest slice has no DataSource
    // for the JDBC one. The matrix below is unaffected: remember-me adds a filter, not a rule.
    @MockitoBean
    PersistentTokenRepository persistentTokenRepository;

    @MockitoBean
    PostgresPersister persister;

    @MockitoBean
    BuildProperties buildProperties;

    @MockitoBean
    ScheduleGapProjector scheduleGapProjector;

    @MockitoBean
    HotelEmailsProjector hotelEmailsProjector;

    @MockitoBean
    OneOffTasks oneOffTasks;

    @MockitoBean
    EventStore eventStore;

    @MockitoBean
    Clock clock;

    @BeforeEach
    void setUp() {
        lenient().when(buildProperties.getTime()).thenReturn(Instant.EPOCH);
        lenient().when(clock.instant()).thenReturn(Instant.EPOCH);
        lenient().when(persister.countPendingCommands()).thenReturn(0);
        lenient().when(scheduleGapProjector.problems(any())).thenReturn(List.of());
        lenient().when(oneOffTasks.outstanding()).thenReturn(List.of());
    }

    static Stream<Arguments> policy() {
        return Stream.of(
                // route,                          OWNER,            FAMILY,               ANONYMOUS
                arguments("/",                     Outcome.OK,       Outcome.OK,           Outcome.OK),
                arguments("/login",                Outcome.OK,       Outcome.OK,           Outcome.OK),
                // Linked from every page, the login page and the anonymous calendar included. It is
                // empty when hosted and only says "local dev" otherwise, so it holds nothing private.
                arguments("/environment.css",      Outcome.OK,       Outcome.OK,           Outcome.OK),
                arguments("/calendar",             Outcome.OK,       Outcome.OK,           Outcome.OK),
                arguments("/itinerary",            Outcome.OK,       Outcome.OK,           Outcome.LOGIN),
                // Calendar feed: permitAll at the security layer for everyone (the URL token, not
                // the session, authenticates — CalendarFeedController 404s without a valid one). No
                // controller is loaded in this slice, so an OK row lands on 404, which is fine here:
                // only the absence of a security redirect is asserted.
                arguments("/calendar/feed/anytoken.ics", Outcome.OK,  Outcome.OK,           Outcome.OK),
                arguments("/calendar/feed/anytoken/probe.ics", Outcome.OK, Outcome.OK,      Outcome.OK),
                // Brevo's inbound-email webhook: permitAll for the same reason as the feed (the URL
                // token authenticates; InboundEmailController 404s without a valid one).
                arguments("/inbound/brevo/anytoken", Outcome.OK,     Outcome.OK,           Outcome.OK),
                // What arrived there is real booking email — hotel names, addresses, confirmation
                // numbers — so every page that shows or acts on it is OWNER-only.
                arguments("/hotel-emails",            Outcome.OK,    Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/hotel-emails/abc/link",   Outcome.OK,    Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/hotel-emails/abc/dismiss", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The delivery as Brevo sent it, downloadable: the whole email.
                arguments("/hotel-emails/abc.json",   Outcome.OK,    Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The prompt carries the email's whole text.
                arguments("/hotel-emails/abc/prompt", Outcome.OK,    Outcome.DENIED_HOME,  Outcome.LOGIN),
                // POST-only, and it writes what a handler read into the log.
                arguments("/hotel-emails/abc/read-again", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // D8: POST-only, it matches a cancellation with a cancelled stay.
                arguments("/hotel-emails/abc/match-cancelled", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // D8: names the stays sharing a cancellation's nights.
                arguments("/hotel-emails/abc/choose", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The admin card that surfaces the token stays OWNER-only under /admin/**.
                arguments("/admin/calendar-feed",  Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // A POST-only route, and it sends real mail: the matcher is by path, so this row
                // is what stops it going public the day someone narrows /admin/**.
                arguments("/admin/family-notify/probe", Outcome.OK,  Outcome.DENIED_HOME,  Outcome.LOGIN),
                // Prints which keys are loaded (their last four characters) and where mail goes.
                arguments("/admin/settings",       Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // Shows the family emails and can send three of them, so it is OWNER-only like the rest of /admin.
                arguments("/admin/email-preview",  Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/admin/email-preview/send", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/admin/email-preview/send-conferences", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/book-flight",          Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/book-flight/lookup/select", Outcome.OK,  Outcome.DENIED_HOME,  Outcome.LOGIN),
                // Covered by "/book-flight/**", and pinned here: the preview prints a confirmation
                // code, a private booking reference.
                arguments("/book-flight/itinerary", Outcome.OK,      Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/plan-private-event",   Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/plan-ground-transfer", Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // A "Home area" fix's page. The place says roughly where Ted lives, and the page
                // lists problems from the OWNER-only report (docs/HomeAreaPlan.md D5).
                arguments("/home-area/add?place=Redwood+Shores", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The list itself: every added place, which says roughly where Ted lives (D5).
                arguments("/home-area",            Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/booked-flights",       Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/booked-flights/abc",   Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // Two segments past the id, so neither "/booked-flights/*" nor
                // "/booked-flights/*/lookup" covers it — it needs its own matcher.
                arguments("/booked-flights/abc/lookup/select", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The flight's per-item cancel: without its own matcher it falls through to
                // permitAll, and the page prints the flight number and both times.
                arguments("/booked-flights/abc/cancel", Outcome.OK,  Outcome.DENIED_HOME,  Outcome.LOGIN),
                // A whole itinerary's cancel page prints its booking reference, so it too needs its
                // own matcher: nothing else covers a path nobody had a list entry for.
                arguments("/booked-itineraries/abc/cancel", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The change page prints the legs booked now and, after a preview, the pasted email.
                arguments("/booked-itineraries/abc/change", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/booked-trains/abc",    Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The train's per-item cancel, needing its own matcher for the same reason:
                // "/booked-trains/*" matches one segment, so without this entry the cancel
                // page would fall through to permitAll — and it prints both stations and both
                // times, which is travel detail CLAUDE.md keeps away from anonymous viewers.
                arguments("/booked-trains/abc/cancel", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/booked-hotels/abc",    Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // A per-item action needs its own matcher: "/booked-hotels/*" matches one segment
                // only, so without this entry the cancel endpoint would fall through to permitAll.
                arguments("/booked-hotels/abc/cancel", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/booked-hotels/abc/details", Outcome.OK,  Outcome.DENIED_HOME,  Outcome.LOGIN),
                // Same shape for the transfer's only per-item action: there is no
                // "/ground-transfers/*" page to fall back on, so this matcher is the whole gate.
                arguments("/ground-transfers/abc/cancel", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The change page prints the ride's hotel names, times and mode, and its banner
                // the problem report: OWNER-only like the report itself.
                arguments("/ground-transfers/abc/change", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // Still fine names the ride, its leg and both times, and its banner prints the
                // problem report: OWNER-only like the change page.
                arguments("/ground-transfers/abc/still-fine", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // And again for the private event: a single * matches one segment, so the cancel
                // action needs its own matcher beside the bare list path below. The evening's
                // title is on that page.
                arguments("/planned-private-events/abc/cancel", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // Same shape once more for the matching-location page, which prints the same
                // identification the cancel page does and writes the value /schedule-problems
                // reasons from.
                arguments("/planned-private-events/abc/matching-location", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/conferences", Outcome.OK,      Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The conference detail page. It prints the CFP, where the talk stands and why Ted
                // is going — the last of which is on CLAUDE.md's private list and appears nowhere
                // else in the app. "/conferences/*" already covers it, which is exactly why this
                // row matters: nothing else would notice if that pattern changed.
                arguments("/conferences/abc", Outcome.OK,   Outcome.DENIED_HOME,  Outcome.LOGIN),
                // A per-item action needs its own matcher: "/conferences/*" matches one
                // segment only, so without this entry the decline endpoint would fall through to permitAll.
                arguments("/conferences/abc/decline", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/conferences/abc/confirm", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // CFP dates are on CLAUDE.md's private list — a CFP deadline says Ted is
                // considering a conference and has not committed — so this is OWNER-only too.
                arguments("/conferences/abc/cfp", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The submission pipeline is the most private thing the conference model holds:
                // talk titles, outcomes and their dates are all on CLAUDE.md's private list, and
                // this page names the outcome in its query string.
                arguments("/conferences/abc/talk", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                // The dates themselves are public, but the page is a write surface, and a stranger
                // who could reach it could move a conference on Ted's calendar.
                arguments("/conferences/abc/dates", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/planned-gatherings",   Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/planned-gatherings/abc", Outcome.OK,     Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The only surface that prints a private event's venue name and street address.
                arguments("/planned-private-events", Outcome.OK,     Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/schedule-problems",    Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                // The calendar view of the same report is the same route with ?view=calendar, so
                // the path matcher above already covers it. Asserted anyway: if the two views are
                // ever split onto separate paths, this row fails instead of the calendar going
                // public under .anyRequest().permitAll().
                arguments("/schedule-problems?view=calendar", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/admin",                Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/admin/backup",         Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/admin/restore",        Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/admin/migrate-legacy-events", Outcome.OK, Outcome.DENIED_HOME, Outcome.LOGIN),
                arguments("/admin/tasks",          Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN),
                arguments("/actuator/health",      Outcome.OK,       Outcome.OK,           Outcome.OK),
                arguments("/actuator/metrics",     Outcome.OK,       Outcome.DENIED_HOME,  Outcome.LOGIN)
        );
    }

    @ParameterizedTest(name = "{0}: OWNER={1}, FAMILY={2}, ANON={3}")
    @MethodSource("policy")
    void enforcesPolicy(String route, Outcome owner, Outcome family, Outcome anonymous) {
        assertOutcome(route, "OWNER", owner);
        assertOutcome(route, "FAMILY", family);
        assertAnonymousOutcome(route, anonymous);
    }

    private void assertOutcome(String route, String role, Outcome expected) {
        MvcTestResult result = mockMvc.get().uri(route)
                .with(SecurityMockMvcRequestPostProcessors.user("user").roles(role))
                .exchange();
        verify(route, role, result, expected);
    }

    private void assertAnonymousOutcome(String route, Outcome expected) {
        MvcTestResult result = mockMvc.get().uri(route)
                .with(SecurityMockMvcRequestPostProcessors.anonymous())
                .exchange();
        verify(route, "ANONYMOUS", result, expected);
    }

    private static void verify(String route, String who, MvcTestResult result, Outcome expected) {
        switch (expected) {
            case OK -> {
                // Security permitted the request; status may be 200, 404, etc.
                int status = result.getResponse().getStatus();
                if (status == 302) {
                    String location = result.getResponse().getHeader("Location");
                    assertThat(location)
                            .as("%s on %s was redirected to '%s' by security but should be permitted", who, route, location)
                            .isNotEqualTo("/login")
                            .isNotEqualTo("/");
                }
            }
            case LOGIN -> assertThat(result)
                    .as("%s on %s should redirect to login (anonymous)", who, route)
                    .hasStatus3xxRedirection()
                    .hasHeader("Location", "/login");
            case DENIED_HOME -> assertThat(result)
                    .as("%s on %s should redirect home (access denied)", who, route)
                    .hasStatus3xxRedirection()
                    .hasHeader("Location", "/");
        }
    }
}
