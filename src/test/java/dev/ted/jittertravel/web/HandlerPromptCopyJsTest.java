package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Copy button on {@code /hotel-emails/{id}/prompt} ({@link HandlerPromptRenderer#COPY_SCRIPT}).
 * The clipboard is stubbed before the page loads, so the test sees exactly what was written and
 * can make the browser refuse; a real clipboard is neither readable nor reliable headless.
 */
class HandlerPromptCopyJsTest extends JsBehaviorTest {

    private static final String PROMPT = "Write a handler for it.\nThe email:\nArrival 3 Mar 2027";

    /**
     * Installed after the page loads: init scripts do not run for {@code setContent}, and the copy
     * script reaches for the clipboard only when tapped, so a stub put in place now is the one it
     * meets. (A first version used {@code addInitScript}, and its refusal case passed only because
     * the headless browser happened to refuse on its own.)
     */
    private void clipboard(String writeText) {
        page.evaluate("Object.defineProperty(navigator, 'clipboard', {configurable: true, value: {writeText: "
                      + writeText + "}})");
    }

    @Test
    void copyingWritesTheWholePromptAndSaysItWorked() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => { window.copied = text; return Promise.resolve(); }");

        assertThat(page.locator("#prompt-copied").isVisible())
                .as("Nothing said before the tap")
                .isFalse();

        page.locator("#prompt-copy").click();

        assertThat(page.evaluate("window.copied"))
                .as("The box's whole text, not what is visible of it")
                .isEqualTo(PROMPT);
        assertThat(page.locator("#prompt-copied").textContent())
                .as("The tap visibly did something")
                .isEqualTo("Copied. Paste it into Claude Code.");
        assertThat(page.locator("#prompt-copied").isVisible())
                .isTrue();
    }

    @Test
    void aRefusedCopySelectsTheTextAndSaysSoRatherThanClaimingSuccess() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => { window.refused = text; return Promise.reject(new Error('denied')); }");

        page.locator("#prompt-copy").click();

        assertThat(page.evaluate("window.refused"))
                .as("The stub was the clipboard the script met")
                .isEqualTo(PROMPT);
        assertThat(page.locator("#prompt-copied").textContent())
                .as("Honest about the failure")
                .isEqualTo("Could not copy. The text is selected: copy it from the menu.");
        assertThat(page.evaluate("(() => { const b = document.getElementById('prompt-text');"
                                 + " return b.selectionEnd - b.selectionStart; })()"))
                .as("The whole prompt is selected, ready to copy by hand")
                .isEqualTo(PROMPT.length());
    }
}
