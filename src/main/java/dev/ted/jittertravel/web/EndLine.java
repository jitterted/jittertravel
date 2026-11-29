package dev.ted.jittertravel.web;

/**
 * The line under one end of the Change Ground Transfer form (mockup {@code ChangeGroundTransfer.html}
 * C). A line about a change is amber, the problem's colour; "Unchanged." is the form's ordinary grey
 * hint; and with nothing wrong anywhere there is no line at all.
 *
 * @param text    blank for no line
 * @param problem whether it reports something wrong with the end, which decides its colour
 */
public record EndLine(String text, boolean problem) {

    public static final EndLine NONE = new EndLine("", false);

    static EndLine problem(String text) {
        return new EndLine(text, true);
    }

    static EndLine hint(String text) {
        return new EndLine(text, false);
    }

    public boolean shown() {
        return !text.isBlank();
    }
}
