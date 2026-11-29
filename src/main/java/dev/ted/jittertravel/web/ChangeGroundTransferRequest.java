package dev.ted.jittertravel.web;

import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Form-backing record for changing a ground transfer: {@link PlanGroundTransferRequest} without the
 * id. Which ride is being changed comes from the path, as on every {@code Change*} form, so nothing
 * on the page can re-target the POST.
 * <p>
 * Each end is a token picked from the same lists the plan form offers. An end whose thing is gone
 * comes back blank, and the form asks for a new one.
 */
public record ChangeGroundTransferRequest(
        String origin,
        String destination,
        String mode,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
        @DateTimeFormat(pattern = "HH:mm") LocalTime departureTime,
        @DateTimeFormat(pattern = "HH:mm") LocalTime arrivalTime
) {
}
