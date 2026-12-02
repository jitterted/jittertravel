package dev.ted.jittertravel.web;

import com.microsoft.playwright.Page;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Copy button on {@code /hotel-emails/{id}/prompt} ({@link HandlerPromptRenderer#COPY_SCRIPT}).
 * The clipboard is stubbed after the page loads: init scripts do not run for {@code setContent}, and
 * the copy script reaches for the clipboard only when tapped. (A first version used
 * {@code addInitScript}, and its refusal case passed only because the headless browser happened to
 * refuse on its own.) The message is written on the next frame, so a repeat is announced; hence the
 * waits.
 */
class HandlerPromptCopyJsTest extends JsBehaviorTest {

    private static final String PROMPT = "Write a handler for it.\nThe email:\nArrival 3 Mar 2027";
    private static final String SAID = "document.getElementById('prompt-copied').textContent";
    private static final String COPIED = "Copied. Paste it into Claude Code.";

    @Test
    void copyingWritesTheWholePromptAndSaysItWorked() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => { window.copied = text; return Promise.resolve(); }");

        assertThat(page.locator("#prompt-copied").textContent())
                .as("Nothing said before the tap, though the region is already in the page")
                .isEmpty();

        page.locator("#prompt-copy").click();
        waitUntilSaid(COPIED);

        assertThat(page.evaluate("window.copied"))
                .as("The box's whole text, not what is visible of it")
                .isEqualTo(PROMPT);
        assertThat(page.locator("#prompt-copied").isVisible())
                .as("The tap visibly did something")
                .isTrue();
    }

    @Test
    void aRefusedCopySelectsTheTextAndSaysSoRatherThanClaimingSuccess() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => { window.refused = text; return Promise.reject(new Error('denied')); }");

        page.locator("#prompt-copy").click();
        waitUntilSaid("Could not copy. The text is selected: copy it from the menu.");

        assertThat(page.evaluate("window.refused"))
                .as("The stub was the clipboard the script met")
                .isEqualTo(PROMPT);
        assertThat(page.evaluate("(() => { const b = document.getElementById('prompt-text');"
                                 + " return b.selectionEnd - b.selectionStart; })()"))
                .as("The whole prompt is selected, ready to copy by hand")
                .isEqualTo(PROMPT.length());
        assertThat(page.locator("#prompt-copied").getAttribute("data-failed"))
                .as("Styled as a failure as well as worded as one")
                .isNotNull();
    }

    @Test
    void aSecondCopyIsWordedDifferentlySoVoiceOverAnnouncesIt() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => Promise.resolve()");

        page.locator("#prompt-copy").click();
        waitUntilSaid(COPIED);
        page.locator("#prompt-copy").click();

        page.waitForFunction(SAID + " === '" + COPIED + "\\u00A0'");
    }

    @Test
    void theMessageClearsItself() {
        loadRendered(HandlerPromptRenderer.render("booking@strandhotel.example", PROMPT));
        clipboard("text => Promise.resolve()");

        page.locator("#prompt-copy").click();
        waitUntilSaid(COPIED);

        page.waitForFunction(SAID + " === ''", null, new Page.WaitForFunctionOptions().setTimeout(6000));
    }

    private void waitUntilSaid(String message) {
        page.waitForFunction(SAID + " === '" + message + "'");
    }

    private void clipboard(String writeText) {
        page.evaluate("Object.defineProperty(navigator, 'clipboard', {configurable: true, value: {writeText: "
                      + writeText + "}})");
    }
}
