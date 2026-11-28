package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every page links {@code /environment.css}, the stylesheet that draws the local-dev banner (see
 * {@link EnvironmentStylesheetController}). There is no shared layout, so each Thymeleaf template
 * carries the link itself, and a new template that forgets it fails here by name. Fragments are
 * not pages and are skipped.
 */
class EnvironmentStylesheetConventionTest {

    private static final Path TEMPLATES = Path.of("src/main/resources/templates");
    private static final String LINK = "<link rel=\"stylesheet\" href=\"/environment.css\">";

    static List<Path> pageTemplates() throws IOException {
        try (Stream<Path> files = Files.list(TEMPLATES)) {
            return files.filter(path -> path.toString().endsWith(".html"))
                        .sorted()
                        .toList();
        }
    }

    @Test
    void thereArePageTemplatesToCheck() throws IOException {
        assertThat(pageTemplates())
                .as("a wrong templates path would make every case vacuously pass")
                .hasSizeGreaterThan(30);
    }

    @ParameterizedTest
    @MethodSource("pageTemplates")
    void templateLinksTheEnvironmentStylesheetInItsHead(Path template) throws IOException {
        String html = Files.readString(template);
        String head = html.substring(0, html.indexOf("</head>"));

        assertThat(head)
                .as(template.getFileName() + " must link /environment.css inside <head>")
                .contains(LINK);
    }

    @Test
    void j2htmlPagesLinkItLastSoItWinsOverThePageCss() {
        String head = Page.head("Any", ".x { color: red; }").render();

        assertThat(head)
                .as("Page.head ends with the environment stylesheet")
                .endsWith(LINK + "</head>");
    }
}
