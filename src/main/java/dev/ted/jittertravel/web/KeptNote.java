package dev.ted.jittertravel.web;

import j2html.tags.DomContent;

import java.util.Optional;

import static j2html.TagCreator.div;
import static j2html.TagCreator.span;

/**
 * The green line Schedule Problems shows once after a Still fine (mockup M7): "Kept BER → Leonardo
 * Hotel Berlin Mitte, Fri, Nov 20, 7:30 PM, with Flight LH 1234 arriving 3:00 PM." It arrives as a
 * flash attribute from {@link AcceptTransferEndpointMoveController}, so it is gone on the next visit.
 * <p>
 * Shared by the list and the calendar view of the report, which are both where the Still fine link
 * is clicked from. Drawn under the view toggle on both rather than in the card's old slot: after the
 * tap the card is gone, and the confirmation page already named the ride, so the line's job is to
 * say it worked.
 * <p>
 * The itinerary draws the same line on the kept ride's card instead, where its strip was (M7, 4a):
 * there the card is still on the page.
 */
final class KeptNote {

    static final String CSS = """
            .kept-note {
                background: #ecfdf5; border-left: 4px solid #047857; border-radius: 0 6px 6px 0;
                padding: 0.5rem 0.8rem; margin-bottom: 1rem; font-size: 0.85rem; color: #065f46;
            }
            """;

    private KeptNote() {
    }

    static DomContent render(Optional<String> kept) {
        return kept.<DomContent>map(sentence -> div(sentence).withClass("kept-note")).orElseGet(() -> span());
    }
}
