package dev.ted.jittertravel.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentStylesheetControllerTest {

    @Test
    void runningLocallyServesTheBannerAndTheFrame() {
        ResponseEntity<String> response = new EnvironmentStylesheetController("").stylesheet();

        assertThat(response.getHeaders().getContentType())
                .as("served as a stylesheet, or the browser ignores it")
                .hasToString("text/css");
        assertThat(response.getBody())
                .as("the local banner and frame")
                .contains("content: \"LOCAL DEV \\2014  not production\";")
                .contains("border: 4px solid #991b1b;");
    }

    @Test
    void anAbsentMarkerIsLocalToo() {
        assertThat(new EnvironmentStylesheetController(null).stylesheet().getBody())
                .as("no RAILWAY_ENVIRONMENT_NAME at all")
                .isEqualTo(EnvironmentStylesheetController.LOCAL_CSS);
    }

    @Test
    void hostedServesAnEmptyStylesheet() {
        ResponseEntity<String> response = new EnvironmentStylesheetController("production").stylesheet();

        assertThat(response.getHeaders().getContentType())
                .as("still a stylesheet, so the link does not log an error")
                .hasToString("text/css");
        assertThat(response.getBody())
                .as("nothing at all on the hosted service")
                .isEmpty();
    }
}
