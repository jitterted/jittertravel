package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.AttendanceCommitment;
import dev.ted.jittertravel.application.ConferenceView;
import dev.ted.jittertravel.application.DashboardGroup;
import dev.ted.jittertravel.application.DashboardRow;
import dev.ted.jittertravel.application.DashboardSection;
import dev.ted.jittertravel.application.DroppedView;
import dev.ted.jittertravel.application.TimeView;
import dev.ted.jittertravel.domain.Address;
import dev.ted.jittertravel.domain.ConferenceFormat;
import dev.ted.jittertravel.domain.ConferenceId;
import dev.ted.jittertravel.domain.SpeakingStatus;
import dev.ted.jittertravel.domain.ZonedTimestamp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConferencesRendererTest {

    // The test JVM is pinned to UTC (pom.xml), so an explicit venue zone is what proves the
    // rendered text is the venue's wall-clock rather than the server's.
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");

    @Test
    void emptyAllListRendersEmptyStateMessage() {
        String html = ConferencesRenderer.render(List.<DashboardSection>of(), TimeView.ALL);

        assertThat(html)
                .contains("No conferences yet.")
                .doesNotContain("<td");
    }

    @Test
    void emptyFutureListRendersNoUpcomingMessage() {
        String html = ConferencesRenderer.render(List.<DashboardSection>of(), TimeView.FUTURE);

        assertThat(html).contains("No upcoming conferences.");
    }

    @Test
    void activeFilterMarkedOnToggleLink() {
        String html = ConferencesRenderer.render(List.<DashboardSection>of(), TimeView.ALL);

        assertThat(html)
                .contains("<a href=\"/conferences?filter=all\" class=\"active\">All</a>")
                .contains("<a href=\"/conferences?filter=future\">Upcoming</a>");
    }

    @Test
    void conferenceNameCityAndCountryAreRendered() {
        String html = ConferencesRenderer.render(oneSection(
                view("DDD Europe 2026", "2026-06-07T11:00", "2026-06-10T17:00", "Frankfurt", "Germany")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("DDD Europe 2026")
                .contains("<td class=\"conf-city\">Frankfurt, Germany<div class=\"conf-venue\">Venue</div></td>");
    }

    /**
     * The two dates are one range in one column, day-only (Ted, 2026-08-22). Each is its own
     * .nowrap unit in a wrapping row, so a squeezed column breaks between them and never inside
     * one; the hyphen rides with the first, which is what keeps it off a line of its own.
     */
    @Test
    void theDateRangeIsOneColumnOfTwoNowrapDays() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"nowrap\">Sun 6/7 -</span>"
                          + "<span class=\"nowrap\">Wed 6/10</span></a>");
    }

    /**
     * The range links to the ordinary calendar scrolled to the week before the conference, so the
     * travel into it is on screen too. The day is the entry zone's: a conference starting at 1 AM
     * on the 7th in Amsterdam is still the 6th in UTC, and the link must not say so — the 6th
     * being a Saturday, that would even be the wrong week.
     */
    @Test
    void theDateRangeLinksToTheCalendarScrolledToTheWeekBefore() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T01:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(datesCellOf(html))
                .contains("<a class=\"conf-dates\" href=\"/calendar?day=2026-06-07#w-2026-05-31\" ");
    }

    /** Mid-week: the fragment names the week's Sunday, the id the calendar actually emits. */
    @Test
    void aMidWeekConferenceLinksToTheSundayOfTheWeekBefore() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-10T09:00", "2026-06-12T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(datesCellOf(html))
                .contains("<a class=\"conf-dates\" href=\"/calendar?day=2026-06-10#w-2026-05-31\" ");
    }

    /**
     * <strong>No clock time on a conference row.</strong> Merging Start/End into one column is what
     * pays for the fixed Actions column, and the times went with them: the page is scanned for
     * which days a conference occupies. The claim is about the whole cell, including the UTC
     * instant a {@code <time>} element would put in an attribute where nothing renders it — so it
     * asserts the element is absent, not merely the visible text.
     */
    @Test
    void theDateRangeCarriesNoTimeOfDayAtAll() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(datesCellOf(html))
                .doesNotContain("11:00 AM")
                .doesNotContain("5:00 PM")
                .doesNotContain("<time");
    }

    /**
     * City and country in one cell, joined in the renderer — the domain type holds the two values
     * and has no say in the comma (CLAUDE.md, "Presentation formatting stays out of the domain").
     */
    @Test
    void cityAndCountryShareOneCell() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "Ede", "Netherlands")
        ), TimeView.FUTURE);

        assertThat(html).contains(
                "<td class=\"conf-city\">Ede, Netherlands<div class=\"conf-venue\">Venue</div></td>");
    }

    /**
     * <strong>The venue, which this page carried and never showed</strong> (Ted, 2026-09-04:
     * "i don't currently see a way to see details for a planned conference").
     * {@code ConferenceView} has held {@code venueName} all along; nothing rendered it, so
     * {@code /itinerary} was the only surface that named where a conference actually is.
     */
    @Test
    void theVenueRendersUnderTheCity() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "Soltau", "Germany")
        ), TimeView.FUTURE);

        assertThat(html).contains(
                "<td class=\"conf-city\">Soltau, Germany<div class=\"conf-venue\">Venue</div></td>");
    }

    /**
     * Several stored conferences have no venue name — {@code isBlank}, not {@code isEmpty}, and an
     * absent line rather than an empty one, so a row without a venue is one line shorter instead of
     * carrying a blank second line.
     */
    @Test
    void aConferenceWithNoVenueRecordedShowsNoVenueLine() {
        String html = ConferencesRenderer.render(oneSection(
                viewWithVenue("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "Soltau", "Germany", "  ")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<td class=\"conf-city\">Soltau, Germany</td>")
                .doesNotContain("<div class=\"conf-venue\">");
    }

    /** An absent country is {@code ""}, and the city then stands alone rather than trailing a comma. */
    @Test
    void aConferenceWithNoCountryShowsTheCityAlone() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "Ede", "")
        ), TimeView.FUTURE);

        assertThat(html).contains(
                "<td class=\"conf-city\">Ede<div class=\"conf-venue\">Venue</div></td>");
    }

    /**
     * The column model the fixed layout needs. Going? and Actions are fixed because neither wraps;
     * Name, Dates and City are elastic and absorb a narrow viewport instead. Asserted as whole
     * elements, because the widths only bind while {@code table-layout: fixed} is sizing from this
     * row.
     */
    @Test
    void theHeaderRowCarriesTheFixedColumnModel() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<th class=\"conf-col-name\">Name</th>")
                .contains("<th class=\"conf-col-going\">Going?</th>")
                .contains("<th>Dates</th>")
                .contains("<th class=\"conf-col-city\">City</th>")
                .contains("<th class=\"conf-col-actions\">Actions</th>")
                .contains("table-layout: fixed")
                .contains(".conference-table th.conf-col-actions { width: 240px; }")
                // The columns the merge replaced.
                .doesNotContain("<th>Start Date</th>")
                .doesNotContain("<th>End Date</th>")
                .doesNotContain("<th>Country</th>");
    }

    private static String datesCellOf(String html) {
        int start = html.indexOf("<a class=\"conf-dates\"");
        return html.substring(start, html.indexOf("</td>", start));
    }

    @Test
    void tableIsNotWrappedInAHorizontalScroller() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        // No page may ever scroll sideways: the fix removed both the overflow-x scroller and the
        // container width cap in favour of content that stacks.
        assertThat(html)
                .doesNotContain("overflow-x")
                .doesNotContain("table-responsive")
                .doesNotContain("max-width: 100ch")
                // The columns need the whole viewport: measured 2026-08-19, the old
                // `margin: 2rem; padding: 0 1rem` gutter made this page scroll sideways at ~860px,
                // and giving those 96px back to the table makes it fit at ~820px. The claim is
                // about the *horizontal* gutter — the vertical margin is spacing and moves freely
                // (see theFilterRowOwnsTheGapUnderTheHeading...).
                .contains(".conference-container { margin: 0 0 2rem; padding: 0; }")
                .doesNotContain("padding: 0 1rem");
    }

    @Test
    void eachConferenceRowHasADeclineLinkToItsDeclinePage() {
        ConferenceView conf = view("Devoxx Morocco", "2026-10-07T09:00", "2026-10-09T17:00",
                "Marrakesh", "Morocco");

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("/conferences/" + conf.conferenceId().id() + "/decline")
                .contains(">Decline</a>");
    }

    /**
     * Nothing submitted and a CFP to submit to: the three moves are recording a submission, buying
     * a ticket, and saying no. Labels are past tense throughout, because the app records what has
     * already happened.
     */
    @Test
    void aWatchedConferenceWithACfpOffersSubmittedTicketBoughtAndDecline() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("<span class=\"conf-commitment conf-commitment--watching\">Maybe</span>")
                .contains("href=\"" + base + "/talk?outcome=SUBMITTED\"")
                .contains(">Submitted</a>")
                .contains("href=\"" + base + "/confirm?basis=TICKET_PURCHASED\"")
                .contains(">Ticket Bought</a>")
                .contains("href=\"" + base + "/decline\"");
    }

    /** No CFP to submit to, so that move is not offered at all. */
    @Test
    void anOpenSpaceConferenceIsNotOfferedASubmission() {
        String html = ConferencesRenderer.render(oneSection(
                view("SoCraTes DE", "2026-08-20T09:00", "2026-08-23T17:00", "Soltau", "Germany",
                     AttendanceCommitment.WATCHING, false, SpeakingStatus.NOT_SPEAKING, null,
                     ConferenceFormat.OPEN_SPACE)
        ), TimeView.FUTURE);

        assertThat(html)
                .doesNotContain("outcome=SUBMITTED")
                .contains(">Ticket Bought</a>");
    }

    /**
     * A deadline recorded before this conference was re-marked open-space. It is still on the
     * record and {@code CfpDeadlineSource} does not filter by format, so it is still setting
     * alarms — hiding the line would hide something live. No link, because {@code OpenCfpCommand}
     * refuses a CFP on an open space, which is the same reason a dropped conference's deadline is
     * shown unlinked.
     */
    @Test
    void anOpenSpaceThatStillHasADeadlineOnRecordShowsItWithNoWayIn() {
        ConferenceView conf = view("SoCraTes DE", "2026-08-20T09:00", "2026-08-23T17:00",
                "Soltau", "Germany", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.NOT_SPEAKING,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-06-30T23:59"), ZONE),
                ConferenceFormat.OPEN_SPACE);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-cfp-deadline\"><span>CFP </span>")
                .as("the domain refuses a CFP on an open space, so there is nowhere to send him")
                .doesNotContain("href=\"/conferences/" + conf.conferenceId().id() + "/cfp\"");
    }

    /** Submitted and waiting: the moves are what the organizers say, and pulling it. */
    @Test
    void aSubmittedTalkOffersTheOutcomesAndAWithdrawal() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.SUBMITTED, null, ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("href=\"" + base + "/talk?outcome=ACCEPTED\"")
                .contains("href=\"" + base + "/talk?outcome=REJECTED\"")
                .contains("href=\"" + base + "/talk?outcome=WITHDRAWN\"")
                // Deciding not to go while a talk is out is withdrawing it; Decline becomes
                // available in the state that follows. This is what keeps every row at three.
                .doesNotContain(base + "/decline");
    }

    /**
     * An invitation is an offer. Saying yes is a confirmation that names the invitation as the
     * reason — which is what separates speaking there from merely turning up.
     */
    @Test
    void anInvitationOffersAcceptingItOrDeclining() {
        ConferenceView conf = view("PLoP", "2026-10-12T09:00", "2026-10-15T17:00",
                "Allerton", "USA", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.INVITED, null, ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("href=\"" + base + "/confirm?basis=SPEAKING_INVITED\"")
                .contains(">Invitation Accepted</a>")
                .contains("href=\"" + base + "/decline\"")
                .doesNotContain("outcome=ACCEPTED");
    }

    /** Turned down, still watching: go as an attendee, or say no. */
    @Test
    void aRejectedTalkOffersGoingAnywayOrDeclining() {
        ConferenceView conf = view("ExploreDDD", "2026-09-14T09:00", "2026-09-16T17:00",
                "Denver", "USA", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.REJECTED, null, ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("href=\"" + base + "/confirm?basis=TICKET_PURCHASED\"")
                .contains("href=\"" + base + "/decline\"")
                .doesNotContain("outcome=SUBMITTED");
    }

    /**
     * Committed on a bought ticket, with nothing submitted. Buying a ticket is off the table
     * because he has one — but <strong>submitting is not</strong>: an early-bird ticket says
     * nothing about the talk, and the CFP panel on the detail page offers the submission page in
     * exactly this state. Until 2026-09-06 this row offered Decline alone, which left no way to
     * record a talk submitted after a ticket was bought.
     */
    @Test
    void aCommittedConferenceCanStillHaveATalkSubmitted() {
        ConferenceView conf = view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00",
                "Denver", "USA", AttendanceCommitment.GOING);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("<span class=\"conf-commitment conf-commitment--going\">Going</span>")
                .contains("href=\"" + base + "/talk?outcome=SUBMITTED\"")
                .contains("href=\"" + base + "/decline\"")
                .as("he already has a ticket, so buying one is not a move")
                .doesNotContain("/confirm?");
    }

    /**
     * The one talk-side move left once a talk is in the program. Pulling it says nothing about
     * attending, which is why Decline is still there beside it.
     */
    @Test
    void anAcceptedTalkCanStillBeWithdrawnWhileGoing() {
        ConferenceView conf = view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00",
                "Denver", "USA", AttendanceCommitment.GOING, true,
                SpeakingStatus.ACCEPTED, null, ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        String base = "/conferences/" + conf.conferenceId().id();

        assertThat(html)
                .contains("href=\"" + base + "/talk?outcome=WITHDRAWN\"")
                .contains("href=\"" + base + "/decline\"");
    }

    @Test
    void decliningStaysAvailableOnACommittedConference() {
        // Changing your mind about a conference you committed to is exactly what Decline is for,
        // so unlike Confirm it is not gated on the commitment level.
        ConferenceView conf = view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00",
                "Denver", "USA", AttendanceCommitment.GOING);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/conferences/" + conf.conferenceId().id() + "/decline\"");
    }

    // The chip's own CSS names the class, so a bare "conf-speaker" appears in every response
    // whether or not a marker renders. Both directions assert the whole element.
    private static final String SPEAKER_MARKER =
            "<span class=\"conf-speaker\" title=\"Ted is speaking at this one\">Speaker</span>";

    @Test
    void aConferenceTedSpeaksAtIsMarkedBesideItsCommitmentChip() {
        ConferenceView conf = view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00",
                "Denver", "USA", AttendanceCommitment.GOING, true);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .as("the marker joins the commitment chip in the Going? column, not replacing it")
                .contains("<span class=\"conf-commitment conf-commitment--going\">Going</span>")
                .contains(SPEAKER_MARKER);
    }

    /**
     * Speaking and commitment are separate axes: an invitation Ted has not answered yet is a
     * speculative conference he is nonetheless speaking at, and the row has to say both.
     */
    @Test
    void aSpeculativeConferenceCanAlsoBeMarkedSpeaker() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, true);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"conf-commitment conf-commitment--watching\">Maybe</span>")
                .contains(SPEAKER_MARKER);
    }

    @Test
    void aConferenceTedMerelyAttendsCarriesNoSpeakerMarker() {
        ConferenceView conf = view("SoCraTes DE", "2026-08-20T09:00", "2026-08-23T17:00",
                "Soltau", "Germany", AttendanceCommitment.GOING, false);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"conf-commitment conf-commitment--going\">Going</span>")
                .doesNotContain(SPEAKER_MARKER);
    }

    /**
     * Recording the deadline is reached from under the name, not from the actions cell: it is a
     * property of the conference rather than a move in the submission state machine, and keeping
     * it out is what lets every state fit in three actions.
     */
    @Test
    void aConferenceWithNoDeadlineSaysSoUnderItsNameAndLinksThere() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false, null);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/conferences/" + conf.conferenceId().id() + "/cfp\"")
                .contains(">CFP date unknown</a>")
                .contains("title=\"Record when this conference&#x27;s CFP closes\"")
                // In the name cell, never the actions cell.
                .doesNotContain("<div class=\"conf-actions\"><a class=\"conf-cfp\"");
    }

    @Test
    void aRecordedDeadlineIsItselfTheLinkToChangeIt() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE));

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/conferences/" + conf.conferenceId().id() + "/cfp\"")
                .contains("title=\"Change the recorded CFP deadline\"")
                .contains("<span class=\"nowrap\">Sat 9/12</span>");
    }

    /**
     * The deadline under the name reads in the same date vocabulary as the Dates column beside it
     * (Ted, 2026-08-22). They disagreed — {@code Wed 9/2} in the column, {@code Sat, Sep 12}
     * directly under the name — which is one row saying the same kind of thing two ways.
     * <p>
     * <strong>Unpadded, and that is the assertion.</strong> A single-digit month is the only case
     * that can tell {@code M/d} from {@code MM/dd}, so the fixture picks September deliberately;
     * a two-digit month would pass under either. The time stays — a CFP deadline is a moment, and
     * 11:59 PM is the whole point of it — so only the date half is in question here.
     */
    @Test
    void theCfpDeadlineUsesTheSameUnpaddedDateFormatAsTheDatesColumn() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-01T23:59"), ZONE));

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"nowrap\">Tue 9/1</span>")
                .contains("<span class=\"nowrap\">11:59 PM</span>")
                // Whole spans, not bare words: the zero-padded form, and the comma-and-abbreviated-
                // month one it replaced. "Sep" or "09" alone would each match something else.
                .doesNotContain("<span class=\"nowrap\">Tue 09/01</span>")
                .doesNotContain("<span class=\"nowrap\">Tue, Sep 1</span>")
                .doesNotContain("data-fmt=\"EEE, MMM d h:mm a\"");
    }

    /**
     * The same claim on the Dates column, since the two now share one constant: a single-digit
     * month is unpadded there too. Paired with the CFP case above so neither can be changed alone.
     */
    @Test
    void theDatesColumnIsUnpaddedToo() {
        String html = ConferencesRenderer.render(oneSection(
                view("Oops", "2026-09-02T09:00", "2026-09-03T17:00", "Hamburg", "Germany")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<span class=\"nowrap\">Wed 9/2 -</span>")
                .contains("<span class=\"nowrap\">Thu 9/3</span>")
                .doesNotContain("<span class=\"nowrap\">Wed 09/02 -</span>");
    }

    /** An open-space conference has no call for papers, so there is nothing to record. */
    @Test
    void anOpenSpaceConferenceShowsNoCfpLineAtAll() {
        String html = ConferencesRenderer.render(oneSection(
                view("SoCraTes DE", "2026-08-20T09:00", "2026-08-23T17:00", "Soltau", "Germany",
                     AttendanceCommitment.WATCHING, false, SpeakingStatus.NOT_SPEAKING, null,
                     ConferenceFormat.OPEN_SPACE)
        ), TimeView.FUTURE);

        assertThat(html)
                .doesNotContain("/cfp\"")
                .doesNotContain("CFP date unknown");
    }

    /**
     * The case that prompted the change (Ted, 2026-08-22): a deadline is the wrong thing to show a
     * conference that turned the talk down. It is not merely noise — it is the date the row is
     * grouped under {@code Decide} for having passed, so it re-states the question instead of
     * answering it.
     * <p>
     * The {@code doesNotContain} is the real assertion, and it names the whole recorded date rather
     * than a bare word: the claim is that the deadline is <em>gone</em>, not that a new line was
     * added beside it.
     */
    @Test
    void aRejectedTalkSaysSoUnderTheNameInsteadOfTheDeadline() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.REJECTED,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-cfp-deadline\">Talk rejected</div>")
                .doesNotContain("<span class=\"nowrap\">Sat 9/12</span>")
                .doesNotContain("title=\"Change the recorded CFP deadline\"")
                .doesNotContain("href=\"/conferences/" + conf.conferenceId().id() + "/cfp\"");
    }

    /**
     * The whole rule, one row per state the submission stream can be in. Written as one test
     * because the claim <em>is</em> the mapping: each state says its own thing, and no two say the
     * same thing.
     */
    @Test
    void everyStateTheStreamHasSpokenToSaysWhereTheTalkStands() {
        assertThat(subLineFor(SpeakingStatus.SUBMITTED))
                .isEqualTo("<div class=\"conf-cfp-deadline\">Talk submitted</div>");
        assertThat(subLineFor(SpeakingStatus.ACCEPTED))
                .isEqualTo("<div class=\"conf-cfp-deadline\">Talk accepted</div>");
        assertThat(subLineFor(SpeakingStatus.REJECTED))
                .isEqualTo("<div class=\"conf-cfp-deadline\">Talk rejected</div>");
        assertThat(subLineFor(SpeakingStatus.INVITED))
                .isEqualTo("<div class=\"conf-cfp-deadline\">Invited to speak</div>");
    }

    /**
     * The other half of the rule, and the reason it is not simply "always show the state": where
     * submitting is still on the table the deadline is the live fact, and it stays a link so a
     * moved deadline can be recorded. {@code WITHDRAWN} is in here rather than with the states
     * above because pulling a talk puts submitting back on the table — the dashboard offers
     * {@code Submitted} on exactly these two rows.
     */
    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SpeakingStatus.class, names = {"NOT_SPEAKING", "WITHDRAWN"})
    void whileSubmittingIsStillOpenTheDeadlineStaysAndStaysALink(SpeakingStatus stillOpen) {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false, stillOpen,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                ConferenceFormat.CALL_FOR_PAPERS);

        assertThat(ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE))
                .as("%s still has a CFP to submit to", stillOpen)
                .contains("title=\"Change the recorded CFP deadline\"")
                .contains("<span class=\"nowrap\">Sat 9/12</span>")
                .doesNotContain("Talk submitted")
                .doesNotContain("Talk rejected");
    }

    /**
     * <strong>Why the rule earns its keep.</strong> The {@code Decide} group holds two unrelated
     * situations — a talk was turned down, and a CFP closed with nothing submitted — and before
     * this both rows read {@code CFP <date>}, so the page could not say which was which. One
     * section, two rows, and the assertion is that they no longer render alike.
     */
    @Test
    void theTwoWaysIntoDecideNoLongerLookTheSame() {
        ZonedTimestamp deadline =
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE);
        ConferenceView turnedDown = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.REJECTED, deadline, ConferenceFormat.CALL_FOR_PAPERS);
        ConferenceView neverSubmitted = view("ExploreDDD", "2026-09-22T09:00", "2026-09-24T17:00",
                "Denver", "USA", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.NOT_SPEAKING, deadline, ConferenceFormat.CALL_FOR_PAPERS);

        String html = ConferencesRenderer.render(
                List.of(new DashboardSection(DashboardGroup.DECIDE,
                                             List.of(new DashboardRow(turnedDown, false, false),
                                                     new DashboardRow(neverSubmitted, false, false)))),
                TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-cfp-deadline\">Talk rejected</div>")
                // Exactly one deadline survives, and it is the row that never submitted.
                .containsOnlyOnce("<span class=\"nowrap\">Sat 9/12</span>");
    }

    /**
     * <strong>The name opens the conference's page in this app</strong> (Ted, 2026-09-04), not the
     * conference's own website — that link moved to the detail page, which carries it. Internal, so
     * no {@code target="_blank"}: it is navigation within a working surface.
     */
    @Test
    void theNameLinksToTheConferencesDetailPage() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.NOT_SPEAKING, null, "", ConferenceFormat.CALL_FOR_PAPERS,
                "https://jfall.nl/");

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<a class=\"conf-name-link\" title=\"Open this conference&#x27;s details\" "
                          + "href=\"/conferences/" + conf.conferenceId().id() + "\">J-Fall</a>")
                .as("the conference's own site is reached from the detail page, not from this row")
                .doesNotContain("https://jfall.nl/");
    }

    /**
     * The name is a link on <em>every</em> row, not only the ones with a website of their own. That
     * is the point of moving it: while it pointed at {@code infoUrl}, two rows side by side had
     * different vocabularies — one clickable name, one plain — for no reason a reader could see.
     */
    @Test
    void aConferenceWithNoPageOfItsOwnStillHasALinkedName() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands");

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<a class=\"conf-name-link\" title=\"Open this conference&#x27;s details\" "
                          + "href=\"/conferences/" + conf.conferenceId().id() + "\">J-Fall</a>");
    }

    /**
     * A dropped conference offers no actions at all, but its name still opens its page: that page
     * is where "why did this drop out?" is answerable
     * ({@code docs/ConferenceDetailAndChangePlan.md} Q3).
     */
    @Test
    void aDroppedConferenceKeepsItsLinkedName() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.NOT_GOING);

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"/conferences/" + conf.conferenceId().id() + "\">J-Fall</a>");
    }

    /**
     * Where the talk goes, hanging off the deadline it was recorded with. External, so it opens in
     * a new tab like every other outbound link in the app.
     */
    @Test
    void aRecordedSubmissionUrlHangsOffTheDeadlineLine() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.NOT_SPEAKING,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                "https://sessionize.com/jfall-2027/", ConferenceFormat.CALL_FOR_PAPERS, "");

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<a class=\"conf-cfp-submit\" title=\"Open the CFP&#x27;s submission page\" "
                          + "target=\"_blank\" rel=\"noopener\" "
                          + "href=\"https://sessionize.com/jfall-2027/\">Submit</a>")
                .as("it sits on the deadline line, not in the actions cell")
                .doesNotContain("<div class=\"conf-actions\"><a class=\"conf-cfp-submit\"");
    }

    /**
     * It goes when the deadline goes, and for the same reason: a link inviting Ted to submit to a
     * conference that already turned him down would be the dashboard arguing with itself.
     */
    @Test
    void theSubmitLinkGoesOnceTheTalkHasBeenTurnedDown() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.REJECTED,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                "https://sessionize.com/jfall-2027/", ConferenceFormat.CALL_FOR_PAPERS, "");

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .doesNotContain("https://sessionize.com/jfall-2027/")
                // The anchor, not the class name — the stylesheet carries the class either way.
                .doesNotContain("<a class=\"conf-cfp-submit\"");
    }

    /**
     * It goes when the deadline passes, too: the row is under "Decide" by then, which says there is
     * no talk this time. The date stays, and stays a link, because a deadline recorded wrong still
     * needs correcting — only the way out to the submission page goes.
     */
    @Test
    void theSubmitLinkGoesOnceTheCfpHasClosedButTheDeadlineStays() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                SpeakingStatus.NOT_SPEAKING,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                "https://sessionize.com/jfall-2027/", ConferenceFormat.CALL_FOR_PAPERS, "");

        String html = ConferencesRenderer.render(
                List.of(new DashboardSection(DashboardGroup.DECIDE,
                                             List.of(new DashboardRow(conf, false, false)))),
                TimeView.FUTURE);

        assertThat(html)
                .contains("title=\"Change the recorded CFP deadline\"")
                .contains("<span class=\"nowrap\">Sat 9/12</span>")
                .doesNotContain("https://sessionize.com/jfall-2027/")
                .doesNotContain("<a class=\"conf-cfp-submit\"");
    }

    /**
     * The line for one submission state, isolated. Rendered through the real renderer rather than
     * asserted against a helper, so the wrapping element is part of the claim.
     */
    private static String subLineFor(SpeakingStatus status) {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false, status,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE),
                ConferenceFormat.CALL_FOR_PAPERS);
        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);
        int start = html.indexOf("<div class=\"conf-cfp-deadline\">");
        return start < 0 ? "" : html.substring(start, html.indexOf("</div>", start) + "</div>".length());
    }

    @Test
    void eachGroupIsHeadedAndSaysWhatToDoAboutIt() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.CFP_CLOSES_SOON, openRows(
                        view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands"))),
                new DashboardSection(DashboardGroup.GOING, openRows(
                        view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00", "Denver", "USA")))
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<h2 class=\"dashboard-heading\">CFP closes soon</h2>")
                .contains("<p class=\"dashboard-guidance\">Submit, or decide not to.</p>")
                .contains("<h2 class=\"dashboard-heading\">Going</h2>")
                .contains("<p class=\"dashboard-guidance\">Committed — nothing to do.</p>");
    }

    /**
     * The whole point of the grouping: a reader scanning down the page meets the group with someone
     * else's clock running before the one that needs nothing.
     */
    @Test
    void groupsRenderInTheOrderTheyAreGiven() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.CFP_CLOSES_SOON, openRows(
                        view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands"))),
                new DashboardSection(DashboardGroup.GOING, openRows(
                        view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00", "Denver", "USA")))
        ), TimeView.FUTURE);

        assertThat(html.indexOf("CFP closes soon"))
                .isLessThan(html.indexOf("<h2 class=\"dashboard-heading\">Going</h2>"));
    }

    /**
     * Under the name, not in a column of its own: this table only just fits at ~820px, and a new
     * column would push it into the horizontal scroll that is ruled out everywhere.
     */
    @Test
    void aRecordedDeadlineRendersUnderTheConferenceNameNotInItsOwnColumn() {
        ConferenceView conf = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00",
                "Ede", "Netherlands", AttendanceCommitment.WATCHING, false,
                ZonedTimestamp.fromLocal(LocalDateTime.parse("2026-09-12T23:59"), ZONE));

        String html = ConferencesRenderer.render(oneSection(conf), TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-cfp-deadline\">")
                .contains("<span class=\"nowrap\">Sat 9/12</span>")
                // Still five columns: the header row is what would grow if this became one.
                .contains("<th class=\"conf-col-actions\">Actions</th>")
                .doesNotContain("<th>CFP</th>");
    }

    @Test
    void theBasisForGoingNeverReachesTheList() {
        // AttendanceBasis is OWNER-private submission status wearing a different hat: it is not
        // carried on ConferenceView at all, so no wording of it can appear here.
        String html = ConferencesRenderer.render(oneSection(
                view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00", "Denver", "USA",
                        AttendanceCommitment.GOING)
        ), TimeView.FUTURE);

        assertThat(html)
                .doesNotContain("SPEAKING_ACCEPTED")
                .doesNotContain("TICKET_PURCHASED")
                .doesNotContain("SPEAKING_INVITED");
    }

    /**
     * The filter row owns the gap under the heading. Both halves matter: the container must not add
     * a top margin of its own, and the shared toggle's must be cancelled — a flex item's margin
     * does not collapse, so the three stacked into 3rem of empty space under the title.
     */
    @Test
    void theFilterRowOwnsTheGapUnderTheHeadingSoTheMarginsCannotStack() {
        String html = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.ALL, DroppedView.HIDE, 0);

        assertThat(html)
                .contains(".conference-container { margin: 0 0 2rem; padding: 0; }")
                .contains(".list-toolbar .time-toggle { margin-top: 0; }")
                .doesNotContain(".conference-container { margin: 2rem 0;");
    }

    /**
     * <strong>The switch's words never change — only its box does.</strong> That is the whole point
     * of replacing the "Show dropped"/"Hide dropped" link: whichever word was showing named the
     * <em>action</em>, so nothing on the page said whether the dropped conferences were currently
     * in or out. Now the label reports the state and the tick carries the answer.
     */
    @Test
    void theDroppedSwitchReadsTheSameInBothStatesAndOnlyItsBoxChanges() {
        String hidden = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.ALL, DroppedView.HIDE, 2);
        String shown = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.ALL, DroppedView.SHOW, 2);

        assertThat(hidden)
                .as("hidden: unticked box, and the label still says Show dropped")
                .contains("aria-pressed=\"false\"")
                .contains("<span class=\"conf-dropped-box\"></span>Show dropped<b>2</b></a>")
                // The label that made the old link ambiguous. Pinned as markup, not the bare
                // words: the stylesheet's own comment explains why "Hide dropped" went, so a
                // loose doesNotContain would fail for the wrong reason.
                .doesNotContain(">Hide dropped<");
        assertThat(shown)
                .as("shown: the same label, with the box ticked")
                .contains("aria-pressed=\"true\"")
                .contains("<span class=\"conf-dropped-box\">&#10003;</span>Show dropped<b>2</b></a>")
                .doesNotContain(">Hide dropped<");
    }

    /**
     * The count has to survive the filter that hides the rows it counts — it says how many are
     * being held back, which is exactly the thing the page cannot show.
     */
    @Test
    void theDroppedSwitchCountsTheConferencesItIsHiding() {
        String html = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.ALL, DroppedView.HIDE, 3);

        assertThat(html).contains("Show dropped<b>3</b></a>");
    }

    @Test
    void theDroppedSwitchTurnsTheFilterOnAndKeepsTheActiveTimeFilter() {
        String html = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.ALL, DroppedView.HIDE, 2);

        assertThat(html)
                .contains("<a class=\"conf-dropped-toggle\" role=\"button\" aria-pressed=\"false\" "
                          + "title=\"Dropped conferences are hidden. Click to show them.\" "
                          + "href=\"/conferences?filter=all&amp;dropped=show\">");
    }

    @Test
    void theDroppedSwitchTurnsTheFilterOffAgainWhenItIsOn() {
        String html = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.FUTURE, DroppedView.SHOW, 2);

        assertThat(html)
                .contains("<a class=\"conf-dropped-toggle\" role=\"button\" aria-pressed=\"true\" "
                          + "title=\"Dropped conferences are shown. Click to hide them.\" "
                          + "href=\"/conferences?filter=future\">");
    }

    /**
     * The two filters are independent, so neither control may reset the other: switching
     * Upcoming/All while dropped conferences are shown has to keep showing them.
     */
    @Test
    void theTimeToggleCarriesTheDroppedFilterThrough() {
        String html = ConferencesRenderer.render(
                List.<DashboardSection>of(), TimeView.FUTURE, DroppedView.SHOW, 2);

        assertThat(html)
                .contains("href=\"/conferences?filter=all&amp;dropped=show\"")
                .contains("href=\"/conferences?filter=future&amp;dropped=show\"");
    }

    /**
     * A count per section, jumping to it — and every jump lands somewhere, because the bar is built
     * from the sections that rendered. A link to a heading that is not in the document would do
     * nothing at all, silently.
     */
    @Test
    void theJumpBarCountsEachSectionAndLinksToIt() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.CFP_CLOSES_SOON, openRows(
                        view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands"))),
                new DashboardSection(DashboardGroup.GOING, openRows(
                        view("dev2next", "2026-09-28T09:00", "2026-10-01T17:00", "Denver", "USA"),
                        view("ExploreDDD", "2026-09-23T09:00", "2026-09-25T17:00", "Denver", "USA")))
        ), TimeView.FUTURE, DroppedView.HIDE, 0);

        assertThat(html)
                .contains("<a class=\"conf-jump\" title=\"Jump to CFP closes soon\" "
                          + "href=\"#section-cfp-closes-soon\"><b>1</b>CFP closing</a>")
                .contains("<a class=\"conf-jump\" title=\"Jump to Going\" "
                          + "href=\"#section-going\"><b>2</b>going</a>")
                .contains("<div class=\"dashboard-section\" id=\"section-cfp-closes-soon\">")
                .contains("<div class=\"dashboard-section\" id=\"section-going\">");
    }

    /** A section with no rows is not on the page, so it gets no count and no jump. */
    @Test
    void aSectionThatDidNotRenderGetsNoJump() {
        String html = ConferencesRenderer.render(oneSection(
                view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands")
        ), TimeView.FUTURE, DroppedView.HIDE, 0);

        assertThat(html)
                .contains("href=\"#section-cfp-closes-soon\"")
                .doesNotContain("href=\"#section-waiting-to-hear\"")
                .doesNotContain("href=\"#section-invited\"")
                .doesNotContain("href=\"#section-going\"");
    }

    /**
     * Dropped is the switch's own number rather than a count button of its own — and the small
     * "jump" beside it appears only once there is a Dropped section to land on.
     */
    @Test
    void droppedGetsAJumpOnlyWhileItsSectionIsOnThePage() {
        String hidden = ConferencesRenderer.render(oneSection(
                view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands")
        ), TimeView.ALL, DroppedView.HIDE, 1);
        String shown = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.DROPPED, openRows(
                        view("Oops", "2026-09-02T09:00", "2026-09-03T17:00", "Hamburg", "Germany",
                                AttendanceCommitment.NOT_GOING)))
        ), TimeView.ALL, DroppedView.SHOW, 1);

        assertThat(hidden)
                .as("nothing to jump to while the section is filtered out")
                .doesNotContain("href=\"#section-dropped\"");
        assertThat(shown)
                .contains("<a class=\"conf-jump conf-jump--small\" title=\"Jump to Dropped\" "
                          + "href=\"#section-dropped\">jump</a>")
                // Dropped's number lives on the switch; it is not also a count button.
                .doesNotContain("<b>1</b>dropped</a>");
    }

    @Test
    void aDroppedConferenceWearsANotGoingChip() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.DROPPED, openRows(
                        view("PLoP", "2026-10-12T09:00", "2026-10-15T17:00", "Allerton", "USA",
                                AttendanceCommitment.NOT_GOING)))
        ), TimeView.ALL, DroppedView.SHOW, 1);

        assertThat(html)
                .contains("<span class=\"conf-commitment conf-commitment--dropped\">Not going</span>")
                .contains("<h2 class=\"dashboard-heading\">Dropped</h2>")
                .contains("<p class=\"dashboard-guidance\">Said no to these. "
                          + "Kept as a record for next year.</p>");
    }

    /**
     * Every command against a declined conference is refused by the domain, so the row carries no
     * action at all — not even a disabled one, which would advertise a capability that does not
     * exist. This is the state machine deciding what a row offers, which is the one case where an
     * affordance may legitimately be absent rather than greyed.
     */
    /**
     * Talk moves on the first line, attendance moves on the second (Ted, 2026-11-30), so waiting to
     * hear at a call for papers can offer Ticket Bought as a fourth move without a menu.
     */
    @Test
    void theTalkMovesAreOnTheFirstLineAndTheAttendanceMovesOnTheSecond() {
        ConferenceView waiting = view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "NL",
                AttendanceCommitment.WATCHING, false, SpeakingStatus.SUBMITTED, null,
                ConferenceFormat.CALL_FOR_PAPERS);
        String base = "/conferences/" + waiting.conferenceId().id();

        String html = ConferencesRenderer.render(List.of(new DashboardSection(DashboardGroup.DECIDE,
                List.of(new DashboardRow(waiting, false, false)))), TimeView.FUTURE);

        assertThat(html)
                .contains("href=\"" + base + "/talk?outcome=WITHDRAWN\">Withdrawn</a></div>"
                          + "<div class=\"conf-actions-line\"><a class=\"conf-action\" "
                          + "title=\"Going as an attendee, whatever they say.\" "
                          + "href=\"" + base + "/confirm?basis=TICKET_PURCHASED\">Ticket Bought</a></div></div>");
    }

    /** A row with no talk move keeps its first line, empty, so Decline stays on the second. */
    @Test
    void aRowWithNoTalkMoveKeepsItsFirstLineEmpty() {
        ConferenceView openSpace = view("SoCraTes", "2026-08-20T09:00", "2026-08-23T18:00", "Soltau", "DE",
                AttendanceCommitment.GOING, false, null, ConferenceFormat.OPEN_SPACE);
        String base = "/conferences/" + openSpace.conferenceId().id();

        String html = ConferencesRenderer.render(List.of(new DashboardSection(DashboardGroup.DECIDE,
                List.of(new DashboardRow(openSpace, false, false)))), TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-actions\"><div class=\"conf-actions-line\"></div>"
                          + "<div class=\"conf-actions-line\"><a class=\"conf-decline\"")
                .contains("href=\"" + base + "/decline\"");
    }

    /** Once the row says its CFP's closing day is over, Submitted is not offered on it (#4). */
    @Test
    void aRowWhoseCfpClosingDayHasPassedOffersNoSubmitted() {
        ConferenceView conf = view("DevNexus", "2027-04-05T09:00", "2027-04-07T17:00", "Atlanta", "US");
        String base = "/conferences/" + conf.conferenceId().id();

        String open = ConferencesRenderer.render(List.of(new DashboardSection(DashboardGroup.DECIDE,
                List.of(new DashboardRow(conf, false, false)))), TimeView.FUTURE);
        String closed = ConferencesRenderer.render(List.of(new DashboardSection(DashboardGroup.DECIDE,
                List.of(new DashboardRow(conf, false, true)))), TimeView.FUTURE);

        assertThat(open)
                .as("before the closing day has passed")
                .contains("href=\"" + base + "/talk?outcome=SUBMITTED\"");
        assertThat(closed)
                .as("after it")
                .doesNotContain("href=\"" + base + "/talk?outcome=SUBMITTED\"")
                .contains("href=\"" + base + "/confirm?basis=TICKET_PURCHASED\"");
    }

    @Test
    void aDroppedConferenceOffersNoActions() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.DROPPED, openRows(
                        view("PLoP", "2026-10-12T09:00", "2026-10-15T17:00", "Allerton", "USA",
                                AttendanceCommitment.NOT_GOING)))
        ), TimeView.ALL, DroppedView.SHOW, 1);

        // Asserted as whole hrefs, not the bare words: "Confirm, then Decline" appears in the
        // stylesheet's own comment, so doesNotContain("Decline") would fail for the wrong reason.
        assertThat(html)
                .contains("<div class=\"conf-actions\"><div class=\"conf-actions-line\"></div>"
                          + "<div class=\"conf-actions-line\"></div></div>")
                .doesNotContain("/decline\"")
                .doesNotContain("/confirm\"")
                .doesNotContain("/cfp\"");
    }

    /**
     * The create action sits at the right edge of the toolbar, not under the last table (Ted,
     * 2026-08-22): at the bottom it was reachable only by scrolling past every section, and it grew
     * further away the more conferences there were.
     * <p>
     * Both halves are the claim — that it closes the filter row, and that nothing is left behind it
     * at the foot of the page. The trailing {@code <br>} went with it: it existed only to space the
     * link off the last table. How the link looks is {@code ListToolbarTest}'s.
     */
    @Test
    void thePlanLinkSitsAtTheRightEdgeOfTheToolbar() {
        String html = ConferencesRenderer.render(oneSection(
                view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands")
        ), TimeView.ALL);

        assertThat(html)
                .contains("<a class=\"create-link\" href=\"/plan-conference\">"
                          + "Plan another conference</a></div>")
                .doesNotContain("<br>");
    }

    /**
     * The create link shares its row with the time toggle alone, as on every other list page, and
     * the jump bar gets a row of its own beneath (Ted, 2026-09-27). In one row, a bar with several
     * sections pushed the link onto a line of its own at iPad width.
     */
    @Test
    void theJumpBarSitsOnItsOwnRowUnderTheToolbar() {
        String html = ConferencesRenderer.render(oneSection(
                view("J-Fall", "2026-11-05T09:00", "2026-11-05T18:00", "Ede", "Netherlands")
        ), TimeView.ALL);

        assertThat(html)
                .contains("Upcoming</a><a href=\"/conferences?filter=all\" class=\"active\">All</a></div>"
                          + "<a class=\"create-link\" href=\"/plan-conference\">")
                .contains("Plan another conference</a></div><div class=\"conf-jump-bar\">")
                .contains("width: fit-content; margin-top: 0.75rem;");
    }

    /**
     * The dropped chip is the only one whose fill is nearly the row's own colour, so with no edge
     * it had no visible left boundary and read as misaligned beside the solid chips (Ted,
     * 2026-08-22).
     * <p>
     * <strong>The compensated padding is the actual fix.</strong> A 1px border on top of the shared
     * {@code 2px 6px} would have made this chip a pixel bigger all round — moving the misalignment
     * rather than removing it. Both halves are asserted together for that reason: the border alone
     * would pass a test and still look wrong.
     */
    @Test
    void theNotGoingChipCarriesABorderWithoutOutgrowingTheFilledChips() {
        String html = ConferencesRenderer.render(List.of(
                new DashboardSection(DashboardGroup.DROPPED, openRows(
                        view("Oops", "2026-09-02T09:00", "2026-09-03T17:00", "Hamburg", "Germany",
                                AttendanceCommitment.NOT_GOING)))
        ), TimeView.ALL, DroppedView.SHOW, 1);

        assertThat(html)
                .contains("""
                          .conf-commitment--dropped {
                              background: var(--header-bg); color: var(--muted-text);
                              border: 1px solid var(--border-color); padding: 1px 5px;
                          }""")
                // The two filled chips keep the base padding and no border, which is what the
                // reduced padding above is compensating against.
                .contains(".conf-commitment--going { background: #166534; color: #ffffff; }")
                .contains("padding: 2px 6px; border-radius: 4px; white-space: nowrap;");
        assertThat(html.indexOf("/plan-conference"))
                .as("inside the filter row, so it comes before the first section heading")
                .isLessThan(html.indexOf("<div class=\"dashboard-section\""));
    }

    /**
     * Most cases here are about how a <em>row</em> renders, which is independent of its group — so
     * they wrap their conferences in one arbitrary section. The grouping itself is
     * {@code ConferenceDashboardTest}'s subject; how a group is headed is asserted below.
     */
    private static List<DashboardSection> oneSection(ConferenceView... conferences) {
        return List.of(new DashboardSection(DashboardGroup.CFP_CLOSES_SOON, openRows(conferences)));
    }

    /**
     * Rows whose CFP the dashboard judged still open — the state every row-rendering case assumes
     * unless it is about the deadline having passed, which says so with its own {@link DashboardRow}.
     */
    private static List<DashboardRow> openRows(ConferenceView... conferences) {
        return Arrays.stream(conferences)
                     .map(conference -> new DashboardRow(conference, true, false))
                     .toList();
    }

    /**
     * "Add to Google" hangs under the dates, carrying the conference's own wall-clock and zone —
     * not the UTC instant behind them, which Google would re-display wherever it thinks Ted is.
     * The venue leads the location, and the whole attribute is asserted because a bare word here
     * would pass on any URL at all.
     */
    @Test
    void datesCellCarriesAnAddToGoogleLinkWithTheVenuesWallClock() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("<div class=\"conf-gcal\">")
                .contains("href=\"https://calendar.google.com/calendar/render?action=TEMPLATE"
                          + "&amp;text=Conf"
                          + "&amp;dates=20260607T110000/20260610T170000"
                          + "&amp;ctz=Europe%2FAmsterdam"
                          + "&amp;location=Venue%2C+City%2C+Country\"")
                .contains("<span class=\"gcal-label\">Add to Google</span>")
                .doesNotContain("20260607T090000");
    }

    /** Its own glyph, never the pencil or the bin: those two already mean edit and cancel. */
    @Test
    void theAddToGoogleControlUsesItsOwnIcon() {
        String html = ConferencesRenderer.render(oneSection(
                view("Conf", "2026-06-07T11:00", "2026-06-10T17:00", "City", "Country")
        ), TimeView.FUTURE);

        assertThat(html)
                .contains("class=\"gcal-add\"")
                .contains("viewBox=\"0 0 640 640\"");
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country) {
        return view(name, start, end, city, country, AttendanceCommitment.WATCHING);
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment) {
        return view(name, start, end, city, country, commitment, false);
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment, boolean speaking) {
        return view(name, start, end, city, country, commitment, speaking, null);
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment, boolean speaking,
                                       ZonedTimestamp cfpClosesOn) {
        return view(name, start, end, city, country, commitment, speaking, cfpClosesOn,
                    ConferenceFormat.CALL_FOR_PAPERS);
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment, boolean speaking,
                                       ZonedTimestamp cfpClosesOn, ConferenceFormat format) {
        return view(name, start, end, city, country, commitment, speaking,
                    SpeakingStatus.NOT_SPEAKING, cfpClosesOn, format);
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment, boolean speaking,
                                       SpeakingStatus speakingStatus,
                                       ZonedTimestamp cfpClosesOn, ConferenceFormat format) {
        return view(name, start, end, city, country, commitment, speaking, speakingStatus,
                    cfpClosesOn, "", format, "");
    }

    /** The venue is "Venue" in every other fixture; this is for the cases that vary it. */
    private static ConferenceView viewWithVenue(String name, String start, String end,
                                                String city, String country, String venueName) {
        return new ConferenceView(
                ConferenceId.random(), name, venueName,
                new Address("1 Street", city, "", "", country, null),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(start), ZONE),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(end), ZONE),
                AttendanceCommitment.WATCHING, false, SpeakingStatus.NOT_SPEAKING, null, "",
                ConferenceFormat.CALL_FOR_PAPERS, ""
        );
    }

    private static ConferenceView view(String name, String start, String end,
                                       String city, String country,
                                       AttendanceCommitment commitment, boolean speaking,
                                       SpeakingStatus speakingStatus,
                                       ZonedTimestamp cfpClosesOn, String cfpSubmissionUrl,
                                       ConferenceFormat format, String infoUrl) {
        return new ConferenceView(
                ConferenceId.random(), name, "Venue",
                new Address("1 Street", city, "", "", country, null),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(start), ZONE),
                ZonedTimestamp.fromLocal(LocalDateTime.parse(end), ZONE),
                commitment, speaking, speakingStatus, cfpClosesOn, cfpSubmissionUrl, format, infoUrl
        );
    }
}