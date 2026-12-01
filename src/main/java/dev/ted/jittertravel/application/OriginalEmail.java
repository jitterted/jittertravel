package dev.ted.jittertravel.application;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The email Ted forwarded, as a sender's handler reads it: who sent it, its subject and its text.
 * See {@link InboundEmail#original()} for how it is found inside a forward.
 * <p>
 * {@link #lines()} and {@link #flattened()} are the body with what email templates hide in it taken
 * out: zero-width characters (IHG puts them inside the address and around the check-in times) and
 * non-breaking spaces. A handler reads labels, never raw bytes.
 */
public record OriginalEmail(
        String messageId,
        String senderName,
        String senderAddress,
        String subject,
        String text
) {

    private static final Pattern INVISIBLE = Pattern.compile("[\\u200B\\u200C\\u200D\\u2060\\uFEFF]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    public OriginalEmail {
        messageId = blankIfNull(messageId);
        senderName = blankIfNull(senderName);
        senderAddress = blankIfNull(senderAddress);
        subject = WHITESPACE.matcher(blankIfNull(subject)).replaceAll(" ");
        text = text == null ? "" : text;
    }

    /** Whether the sender's address is at {@code domain} or one of its subdomains. */
    public boolean sentFrom(String domain) {
        String address = senderAddress.toLowerCase();
        String host = address.substring(address.indexOf('@') + 1);
        return host.equals(domain) || host.endsWith("." + domain);
    }

    /** The body's lines, cleaned and trimmed, blank lines dropped. */
    public List<String> lines() {
        return cleaned().lines().map(String::trim).filter(line -> !line.isEmpty()).toList();
    }

    /** The whole body on one line, every run of whitespace a single space: for sentences a template wraps. */
    public String flattened() {
        return WHITESPACE.matcher(cleaned()).replaceAll(" ").trim();
    }

    private String cleaned() {
        return INVISIBLE.matcher(text).replaceAll("").replace(' ', ' ');
    }

    private static String blankIfNull(String value) {
        return value == null ? "" : value.trim();
    }
}
