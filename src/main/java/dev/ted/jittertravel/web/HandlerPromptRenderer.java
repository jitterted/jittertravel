package dev.ted.jittertravel.web;

import j2html.tags.DomContent;

import static j2html.TagCreator.*;

/**
 * {@code /hotel-emails/{id}/prompt}: the prompt that writes a handler for an unrecognised sender, in
 * a read-only box with a Copy button (mockup D4 A). After a copy a green line says it worked, so the
 * tap is never left looking like it did nothing.
 * <p>
 * The copy script is inline and so ships its comments; it names nothing private. Its behaviour is
 * covered in the {@code js} tier ({@code HandlerPromptCopyJsTest}).
 */
public class HandlerPromptRenderer {

    private static final String CSS = """
            .page { max-width: 60rem; }
            .prompt-intro { color: var(--muted-text); font-size: 0.92rem; margin-bottom: 0.75rem; }
            .prompt-text {
                display: block; width: 100%; box-sizing: border-box; min-height: 18rem;
                font-family: ui-monospace, 'SF Mono', Menlo, Consolas, monospace; font-size: 0.8rem;
                line-height: 1.45; padding: 0.6rem; border: 1px solid #ced4da; border-radius: 4px;
                background: #fff; color: var(--text-color); resize: vertical;
            }
            .prompt-actions { display: flex; flex-wrap: wrap; gap: 0.75rem 1rem; align-items: center; margin-top: 0.75rem; }
            .prompt-copy {
                background: var(--accent-color); color: #fff; border: none; border-radius: 6px;
                padding: 0.45rem 1.2rem; font: inherit; font-size: 0.95rem; font-weight: 600; cursor: pointer;
            }
            .prompt-actions a { color: var(--accent-color); text-decoration: none; }
            .prompt-copied {
                margin-top: 0.75rem; padding: 0.6rem 0.9rem; border-radius: 6px;
                background: #dcfce7; border-left: 4px solid #16a34a; color: #14532d; font-size: 0.92rem;
            }
            .prompt-missing {
                padding: 0.75rem 1rem; border-radius: 6px; background: #fef3c7;
                border-left: 4px solid #d97706; color: #422006;
            }
            """;

    /**
     * Copies the box's text. Falls back to selecting it when the clipboard API is refused (an
     * insecure origin, or a browser that says no), and says so rather than claiming success.
     */
    static final String COPY_SCRIPT = """
            document.getElementById('prompt-copy').addEventListener('click', async () => {
                const box = document.getElementById('prompt-text');
                const done = document.getElementById('prompt-copied');
                try {
                    await navigator.clipboard.writeText(box.value);
                    done.textContent = 'Copied. Paste it into Claude Code.';
                } catch (refused) {
                    box.focus();
                    box.select();
                    done.textContent = 'Could not copy. The text is selected: copy it from the menu.';
                }
                done.hidden = false;
            });
            """;

    static String render(String senderAddress, String prompt) {
        return page(senderAddress,
                p("Paste this into Claude Code in the jittertravel repo. It includes the email's full text.")
                        .withClass("prompt-intro"),
                textarea(prompt).withId("prompt-text").withClass("prompt-text").isReadonly()
                        .attr("aria-label", "Prompt"),
                div(button("Copy prompt").withId("prompt-copy").withType("button").withClass("prompt-copy"),
                        back()).withClass("prompt-actions"),
                div().withId("prompt-copied").withClass("prompt-copied").attr("role", "status").isHidden(),
                script(rawHtml(COPY_SCRIPT)));
    }

    /** The text was deleted, or never kept (a restore loses it): there is nothing to build a prompt from. */
    static String renderMissing(String senderAddress) {
        return page(senderAddress,
                p("The text of this email is no longer kept, so there is no prompt to build. "
                  + "Forward the email again to get one.").withClass("prompt-missing"),
                div(back()).withClass("prompt-actions"));
    }

    private static String page(String senderAddress, DomContent... content) {
        return "<!DOCTYPE html>\n" + html(
                Page.head("Write a handler", CSS),
                body(div().withClass("page").with(
                        Page.viewNav(Page.NavAudience.OWNER, ""),
                        h1("Write a handler for " + domainOf(senderAddress)),
                        each(content)))
        ).withLang("en").render();
    }

    private static DomContent back() {
        return a("Back to Hotel Emails").withHref(HotelEmailsController.PAGE);
    }

    private static String domainOf(String senderAddress) {
        int at = senderAddress.indexOf('@');
        return at < 0 || senderAddress.isBlank() ? "this sender" : senderAddress.substring(at + 1);
    }
}
