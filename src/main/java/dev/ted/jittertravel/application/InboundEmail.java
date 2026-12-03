package dev.ted.jittertravel.application;

import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One email as Brevo delivered it to the webhook: the <em>forward</em>, which may or may not be the
 * email Ted means. {@link #original()} finds the one he means.
 * <p>
 * Two ways an email arrives, and they differ in where the original's identity sits
 * ({@code docs/BookingEmailReconciliationPlan.md}, slice 0's answers):
 * <ul>
 *   <li><strong>A Gmail filter forward</strong> keeps the original: {@code From} is the hotel and
 *       {@code Message-ID} is the hotel's own. The body is the hotel's.</li>
 *   <li><strong>A hand forward</strong> is Ted's own email: {@code From} is Ted and the
 *       {@code Message-ID} is one Gmail minted. The hotel appears only in the body's "Forwarded
 *       message" block, and the original's {@code Message-ID} only in {@code In-Reply-To} and
 *       {@code References}.</li>
 * </ul>
 * The forwarded block is what tells them apart. It is Gmail's own wording; if Gmail ever changes
 * it, a hand forward is read as if Ted sent it, which no handler recognizes, so the email lands as
 * not recognized rather than wrongly read.
 *
 * @param messageId  the delivered email's own {@code Message-ID}
 * @param inReplyTo  {@code In-Reply-To}, blank when absent
 * @param references {@code References}, blank when absent; space-separated ids, oldest first
 */
public record InboundEmail(
        String messageId,
        String inReplyTo,
        String references,
        String fromName,
        String fromAddress,
        String subject,
        String textBody
) {

    private static final String FORWARD_MARKER = "---------- Forwarded message ---------";
    private static final Pattern FORWARDED_FROM = Pattern.compile("^From:\\s*(.*?)\\s*<([^>]+)>\\s*$");
    private static final Pattern FORWARDED_FROM_BARE = Pattern.compile("^From:\\s*(\\S+@\\S+)\\s*$");
    private static final Pattern MESSAGE_ID = Pattern.compile("<[^>]+>");

    public InboundEmail {
        messageId = blankIfNull(messageId);
        inReplyTo = blankIfNull(inReplyTo);
        references = blankIfNull(references);
        fromName = blankIfNull(fromName);
        fromAddress = blankIfNull(fromAddress);
        subject = blankIfNull(subject);
        textBody = blankIfNull(textBody).replace("\r\n", "\n").replace('\r', '\n');
    }

    /** The email Ted means: the forwarded one for a hand forward, this one otherwise. */
    public OriginalEmail original() {
        int marker = textBody.indexOf(FORWARD_MARKER);
        if (marker < 0) {
            return new OriginalEmail(messageId, fromName, fromAddress, subject, textBody);
        }
        List<String> lines = textBody.substring(marker + FORWARD_MARKER.length()).lines().toList();
        String senderName = "";
        String senderAddress = "";
        StringBuilder forwardedSubject = new StringBuilder();
        int bodyStart = lines.size();
        boolean inSubject = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("To:")) {
                bodyStart = i + 1;
                break;
            }
            if (line.startsWith("Subject:")) {
                inSubject = true;
                forwardedSubject.append(line.substring("Subject:".length()).trim());
                continue;
            }
            if (inSubject) {
                // Gmail wraps a long subject onto the following lines, up to "To:".
                forwardedSubject.append(' ').append(line.trim());
                continue;
            }
            Matcher named = FORWARDED_FROM.matcher(line);
            Matcher bare = FORWARDED_FROM_BARE.matcher(line);
            if (named.matches()) {
                senderName = named.group(1);
                senderAddress = named.group(2);
            } else if (bare.matches()) {
                senderAddress = bare.group(1);
            }
        }
        String body = String.join("\n", lines.subList(bodyStart, lines.size())).strip();
        return new OriginalEmail(originalMessageId(), senderName, senderAddress,
                forwardedSubject.toString().trim(), body);
    }

    /**
     * Gmail sets {@code In-Reply-To} to the forwarded email's id, and {@code References} ends with
     * it. Falling back to this email's own id keeps a forward with neither header receivable; it
     * then dedupes only against itself.
     */
    private String originalMessageId() {
        if (!inReplyTo.isBlank()) {
            return inReplyTo;
        }
        List<String> ids = MESSAGE_ID.matcher(references).results().map(MatchResult::group).toList();
        return ids.isEmpty() ? messageId : ids.getLast();
    }

    private static String blankIfNull(String value) {
        return value == null ? "" : value.trim();
    }
}
