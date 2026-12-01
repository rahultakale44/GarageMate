package com.garagemate.api.domain.notification;

/**
 * NotificationType constants — mirrors the original TypeScript enum exactly.
 * Stored as a plain String in the Notification entity to avoid migration risk
 * when new types are added, and to match the original MongoDB mixed-string storage.
 */
public final class NotificationType {
    private NotificationType() {}

    public static final String REQUEST_CREATED       = "REQUEST_CREATED";
    public static final String REQUEST_BROADCASTED   = "REQUEST_BROADCASTED";
    public static final String OFFER_RECEIVED        = "OFFER_RECEIVED";
    public static final String OFFER_ACCEPTED        = "OFFER_ACCEPTED";
    public static final String OFFER_REJECTED        = "OFFER_REJECTED";
    public static final String GARAGE_ACCEPTED       = "GARAGE_ACCEPTED";
    public static final String GARAGE_REJECTED       = "GARAGE_REJECTED";
    public static final String MECHANIC_ASSIGNED     = "MECHANIC_ASSIGNED";
    public static final String MECHANIC_ARRIVING     = "MECHANIC_ARRIVING";
    public static final String QUOTATION_RECEIVED    = "QUOTATION_RECEIVED";
    public static final String QUOTATION_APPROVED    = "QUOTATION_APPROVED";
    public static final String PAYMENT_SUCCESSFUL    = "PAYMENT_SUCCESSFUL";
    public static final String SERVICE_COMPLETED     = "SERVICE_COMPLETED";
    public static final String VERIFICATION_APPROVED = "VERIFICATION_APPROVED";
    public static final String VERIFICATION_REJECTED = "VERIFICATION_REJECTED";
    public static final String COMPLAINT_UPDATED     = "COMPLAINT_UPDATED";
    public static final String REVIEW_RECEIVED       = "REVIEW_RECEIVED";
}
