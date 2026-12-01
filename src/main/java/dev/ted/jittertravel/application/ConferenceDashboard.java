package dev.ted.jittertravel.application;

import dev.ted.jittertravel.domain.ConferenceFormat;
import dev.ted.jittertravel.domain.SpeakingStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Sorts the conference list into "what needs doing next" — the dashboard that replaced one flat
 * table sorted by start date.
 * <p>
 * A flat list could not answer the question the page exists for. Everything looked alike whether its
 * CFP closed on Friday, closed last month, or never had one, and the answer to "what am I committed
 * to?" was scattered down a column. Grouping puts the conferences with someone else's clock running
 * at the top and the ones needing nothing at the bottom.
 * <p>
 * <strong>Derived per request from {@code now}, which is passed in.</strong> A conference crosses
 * from {@link DashboardGroup#CFP_CLOSES_SOON} to {@link DashboardGroup#DECIDE} the moment its deadline
 * passes, with no event and no write — so this reads a clock it is handed and never one of its own
 * (CLAUDE.md, "Time comes from the injected Clock").
 * <p>
 * Empty groups are left out: a heading over nothing is noise on a page whose job is to be scanned.
 */
public class ConferenceDashboard {

    /**
     * Group the conferences, in {@link DashboardGroup} declaration order, dropping empty groups.
     *
     * @param conferences already filtered by the FUTURE/ALL toggle — the dashboard groups what it is
     *                    given and does not second-guess that filter.
     * @param now         captured at the boundary; decides only whether a CFP deadline has passed.
     */
    public List<DashboardSection> sections(List<ConferenceView> conferences, Instant now) {
        Map<DashboardGroup, List<DashboardRow>> byGroup = new EnumMap<>(DashboardGroup.class);
        for (ConferenceView conference : conferences) {
            byGroup.computeIfAbsent(groupFor(conference, now), group -> new ArrayList<>())
                   .add(new DashboardRow(conference, conference.cfpOpenAt(now),
                                         conference.cfpClosingDayPassed(now)));
        }

        List<DashboardSection> sections = new ArrayList<>();
        for (DashboardGroup group : DashboardGroup.values()) {
            List<DashboardRow> members = byGroup.get(group);
            if (members != null && !members.isEmpty()) {
                sections.add(new DashboardSection(group, sorted(group, members)));
            }
        }
        return List.copyOf(sections);
    }

    /**
     * <strong>Commitment is asked first, and that ordering is the rule.</strong> A conference Ted
     * has answered — going, or dropped — needs nothing from him whatever its CFP is doing, and
     * showing it under "CFP closes soon" would be nagging about a question he answered. Everything
     * below those two lines is therefore about a conference still merely watched.
     */
    private DashboardGroup groupFor(ConferenceView conference, Instant now) {
        if (conference.commitment() == AttendanceCommitment.NOT_GOING) {
            return DashboardGroup.DROPPED;
        }
        if (conference.commitment() == AttendanceCommitment.GOING) {
            return DashboardGroup.GOING;
        }
        // The speaking axis is asked before the CFP clock: once a talk is in, the deadline has
        // nothing left to say, and once it is turned down the deadline cannot bring it back.
        if (conference.speakingStatus() == SpeakingStatus.INVITED) {
            return DashboardGroup.INVITED;
        }
        if (conference.speakingStatus() == SpeakingStatus.SUBMITTED) {
            return DashboardGroup.WAITING_TO_HEAR;
        }
        if (conference.speakingStatus() == SpeakingStatus.REJECTED) {
            return DashboardGroup.DECIDE;
        }
        if (conference.format() == ConferenceFormat.OPEN_SPACE) {
            return DashboardGroup.NOTHING_TO_SUBMIT;
        }
        // Nothing submitted, or a talk withdrawn — either way the CFP is the open question again,
        // and whether it has closed is what decides between finding the date, submitting, and
        // deciding to go anyway.
        if (conference.cfpClosesOn() == null) {
            return DashboardGroup.CFP_DATE_UNKNOWN;
        }
        // The same question the row's Submit link reads, which is what makes that link go at the
        // instant the row leaves CFP_CLOSES_SOON.
        return conference.cfpOpenAt(now)
                ? DashboardGroup.CFP_CLOSES_SOON
                : DashboardGroup.DECIDE;
    }

    /**
     * The closing group sorts by its deadline — the soonest is the most urgent, and the whole point
     * of the group. Every other group keeps the list's start-date order, which is how a calendar
     * reads.
     */
    private List<DashboardRow> sorted(DashboardGroup group, List<DashboardRow> members) {
        Comparator<DashboardRow> order = group == DashboardGroup.CFP_CLOSES_SOON
                ? Comparator.comparing(row -> row.conference().cfpClosesOn().utc())
                : Comparator.comparing(row -> row.conference().startDate().utc());
        return members.stream().sorted(order).toList();
    }
}
