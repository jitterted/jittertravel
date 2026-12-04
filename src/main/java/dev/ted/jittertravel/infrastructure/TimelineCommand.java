package dev.ted.jittertravel.infrastructure;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TimelineCommand(
        UUID commandId,
        OffsetDateTime timestamp,
        String type,
        String payloadJson,
        String status
) {
    public String simpleType() {
        int dot = type.lastIndexOf('.');
        return dot >= 0 ? type.substring(dot + 1) : type;
    }

    public boolean succeeded() {
        return "SUCCEEDED".equals(status);
    }

    public boolean pending() {
        return "PENDING".equals(status);
    }

    public boolean failed() {
        return status != null && status.startsWith("FAILED");
    }

    /**
     * A send whose outcome is unknown: the request went out and no answer came back, so it may have
     * been delivered. Not {@link #failed()}, because "failed" is wrong in exactly the case someone
     * would look it up ({@code docs/BookingEmailReconciliationPlan.md}, O9).
     */
    public boolean unconfirmed() {
        return "SEND_UNCONFIRMED".equals(status);
    }

    /** Failed or unconfirmed: a command that produced no events and is worth a look. */
    public boolean notSucceeded() {
        return failed() || unconfirmed();
    }

    public boolean abandoned() {
        return "ABANDONED".equals(status);
    }

    public String statusLabel() {
        return switch (status) {
            case "SUCCEEDED" -> "Succeeded";
            case "PENDING" -> "Pending";
            case "FAILED_DOMAIN" -> "Failed: domain";
            case "FAILED_PERSIST" -> "Failed: persist";
            case "FAILED_SEND" -> "Failed: send";
            case "SEND_UNCONFIRMED" -> "Unconfirmed: send";
            case "ABANDONED" -> "Abandoned";
            case null -> "Unknown";
            default -> status;
        };
    }
}
