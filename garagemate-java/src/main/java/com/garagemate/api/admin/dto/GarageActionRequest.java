package com.garagemate.api.admin.dto;

/** Body for reject / request-changes / suspend / reactivate garage endpoints. */
public record GarageActionRequest(
        String reason,
        String notes
) {
    /** Returns reason if present, otherwise notes — covers all action variants */
    public String message() {
        if (reason != null && !reason.isBlank()) return reason;
        return notes;
    }
}
