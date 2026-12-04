package com.example.registration;

import java.util.List;
import java.util.Objects;

/**
 * The result of one enroll or drop request.
 *
 * @param outcome  what happened
 * @param learnerId the learner the request was for (may be null/blank for invalid requests)
 * @param message  human-readable explanation
 * @param promoted learners promoted from the waitlist as a side effect of a drop (FIFO order)
 * @param skipped  waitlisted learners removed because they were ineligible when they reached the front
 */
public record Result(Outcome outcome, String learnerId, String message,
                     List<String> promoted, List<String> skipped) {

    public Result {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(message, "message");
        promoted = List.copyOf(promoted);
        skipped = List.copyOf(skipped);
    }

    static Result of(Outcome outcome, String learnerId, String message) {
        return new Result(outcome, learnerId, message, List.of(), List.of());
    }
}
