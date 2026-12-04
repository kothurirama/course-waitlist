package com.example.registration;

/** Every possible result of an enroll or drop request. Requests never throw for business outcomes. */
public enum Outcome {

    // enroll outcomes
    ENROLLED(true),
    WAITLISTED(true),
    ALREADY_ENROLLED(false),
    ALREADY_WAITLISTED(false),
    REJECTED_PREREQUISITE(false),

    // drop outcomes
    DROPPED(true),
    WITHDRAWN_FROM_WAITLIST(true),
    NOT_ENROLLED(false),

    // either
    INVALID_REQUEST(false);

    private final boolean stateChanged;

    Outcome(boolean stateChanged) {
        this.stateChanged = stateChanged;
    }

    /** True if this outcome changed enrollment or waitlist state. */
    public boolean stateChanged() {
        return stateChanged;
    }
}
