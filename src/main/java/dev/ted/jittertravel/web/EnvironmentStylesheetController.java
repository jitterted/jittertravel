package dev.ted.jittertravel.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.Duration;

/**
 * Serves {@code /environment.css}, the last stylesheet on every page: <strong>empty when hosted,
 * and a red "local dev" banner plus a fixed red frame around the viewport when running
 * locally</strong>. Ted kept making changes in his local instance thinking it was production
 * (2026-11-27), and the home page's old badge did not help, because he almost always opens a page
 * directly.
 * <p>
 * <strong>Why a stylesheet and not a fragment:</strong> there is no shared page layout. The j2html
 * renderers share {@link Page#head} and every Thymeleaf template has its own {@code <head>}, and
 * eight of those do not load {@code site.css}, so the one thing every page can do the same way is
 * link this. {@code EnvironmentStylesheetConventionTest} fails a page that forgets.
 * <p>
 * <strong>Why CSS-generated content and not a response filter</strong> that writes markup into the
 * body: a filter has to buffer the response to edit it, which changes when the response commits.
 * That would hide the large-page CSRF failure {@code CsrfCookieOnARealServerTest} exists for, so
 * local runs would no longer reproduce something production can hit.
 * <p>
 * Local is decided the same way as {@code BackupSource}: Railway injects
 * {@code RAILWAY_ENVIRONMENT_NAME} on the hosted service, and locally it is absent. The banner
 * scrolls away with the page so it does not have to fit into the measured sticky-nav stack
 * ({@code --nav-height}); the frame stays put and ignores clicks.
 */
@Controller
class EnvironmentStylesheetController {

    static final String PATH = "/environment.css";

    static final String LOCAL_CSS = """
            html::before {
                content: "LOCAL DEV \\2014  not production";
                display: block;
                background: #991b1b;
                color: #fcd34d;
                font: 700 0.8rem/1.6 system-ui, -apple-system, sans-serif;
                letter-spacing: 0.08em;
                text-align: center;
                padding: 0.15rem 1rem;
            }
            html::after {
                content: "";
                position: fixed;
                inset: 0;
                border: 4px solid #991b1b;
                pointer-events: none;
                z-index: 90;
            }
            """;

    private final String css;

    EnvironmentStylesheetController(@Value("${RAILWAY_ENVIRONMENT_NAME:}") String railwayEnvironmentName) {
        boolean runningLocally = railwayEnvironmentName == null || railwayEnvironmentName.isBlank();
        this.css = runningLocally ? LOCAL_CSS : "";
    }

    @GetMapping(PATH)
    ResponseEntity<String> stylesheet() {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "css"))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)))
                .body(css);
    }
}
