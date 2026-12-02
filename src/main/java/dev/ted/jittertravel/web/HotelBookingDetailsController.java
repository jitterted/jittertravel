package dev.ted.jittertravel.web;

import dev.ted.jittertravel.application.HotelBookingDetailsProjector;
import dev.ted.jittertravel.application.ViewerTodayZone;
import dev.ted.jittertravel.domain.HotelBookingId;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.util.WebUtils;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * {@code /booked-hotels/{id}/details}: one hotel booking, read-only (mockup
 * {@code docs/mockups/HotelBookingDetails.html}). Reached from the hotel's name on
 * {@code /booked-hotels}. OWNER-only by {@code SecurityConfig}; an unknown or malformed id is 404.
 * <p>
 * {@code jittertravel.gmail.account} is the Gmail address the forwarded confirmations live in
 * ({@code JITTERTRAVEL_GMAIL_ACCOUNT}). It is configuration rather than code so the address never
 * reaches the public repo; unset, the page simply has no "Open in Gmail" links.
 */
@Controller
public class HotelBookingDetailsController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final HotelBookingDetailsProjector projector;
    private final ViewerTodayZone viewerTodayZone;
    private final String gmailAccount;

    public HotelBookingDetailsController(HotelBookingDetailsProjector projector, ViewerTodayZone viewerTodayZone,
                                         @Value("${jittertravel.gmail.account:}") String gmailAccount) {
        this.projector = projector;
        this.viewerTodayZone = viewerTodayZone;
        this.gmailAccount = gmailAccount.trim();
    }

    @GetMapping("/booked-hotels/{hotelBookingId}/details")
    public ResponseEntity<String> details(@PathVariable String hotelBookingId, HttpServletRequest request) {
        UUID id;
        try {
            id = UUID.fromString(hotelBookingId);
        } catch (IllegalArgumentException notAnId) {
            return ResponseEntity.notFound().build();
        }
        Cookie zoneCookie = WebUtils.getCookie(request, ViewerTodayZone.COOKIE_NAME);
        return projector.find(HotelBookingId.of(id))
                .map(stay -> ResponseEntity.ok().contentType(HTML).body(HotelBookingDetailsRenderer.render(stay,
                        gmailAccount, viewerTodayZone.resolve(zoneCookie == null ? null : zoneCookie.getValue()))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
