package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.BookedHotelsProjector;
import dev.ted.jittertravel.application.CancelledView;
import dev.ted.jittertravel.application.HotelEmailsProjector;
import dev.ted.jittertravel.application.TimeView;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;

@Controller
public class BookedHotelsController {

    private final BookedHotelsProjector projector;
    private final HotelEmailsProjector hotelEmailsProjector;
    private final Clock clock;

    public BookedHotelsController(BookedHotelsProjector projector, HotelEmailsProjector hotelEmailsProjector,
                                  Clock clock) {
        this.projector = projector;
        this.hotelEmailsProjector = hotelEmailsProjector;
        this.clock = clock;
    }

    @GetMapping("/booked-hotels")
    public ResponseEntity<String> bookedHotels(
            @RequestParam(required = false) String filter,
            @RequestParam(required = false) String cancelled) {
        TimeView timeView = TimeView.fromParam(filter);
        CancelledView cancelledView = CancelledView.fromParam(cancelled);
        Instant now = Instant.now(clock);
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .body(BookedHotelsRenderer.render(projector.views(timeView, cancelledView, now),
                        timeView, cancelledView, projector.cancelledCount(timeView, now),
                        hotelEmailsProjector.waitingCount()));
    }
}
