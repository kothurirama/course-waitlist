package com.example.registration;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedSet;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Enrollment, drop and FIFO waitlist promotion for exactly one {@link CourseOffering}.
 *
 * <h2>Invariants (hold after every public method returns)</h2>
 * <ol>
 *   <li>{@code enrolled.size() <= capacity}</li>
 *   <li>A learner appears at most once in {@code enrolled} and at most once in {@code waitlist}.</li>
 *   <li>No learner is both enrolled and waitlisted.</li>
 *   <li>The waitlist is in join order (FIFO).</li>
 *   <li>If a seat is free, the waitlist is empty (promotion always runs after a seat opens).</li>
 * </ol>
 *
 * <h2>Policies</h2>
 * <ul>
 *   <li>Eligibility (prerequisites) is checked when a learner enrolls <b>and</b> again when they reach
 *       the front of the waitlist.</li>
 *   <li>An ineligible learner who asks to enroll is rejected and never joins the waitlist.</li>
 *   <li><b>Skip-and-remove:</b> a waitlisted learner who is ineligible when they reach the front is
 *       removed from the waitlist and reported in {@link Result#skipped()}. Promotion then moves to the
 *       next learner. They can enroll again later and join the back of the queue.</li>
 *   <li>Dropping a waitlisted learner withdraws them from the waitlist (no promotion needed).</li>
 * </ul>
 *
 * <h2>Concurrency</h2>
 * Every read and write of {@code enrolled} and {@code waitlist} happens while holding one
 * {@link ReentrantLock}. Each request is a check-then-act sequence across both collections, so
 * individually thread-safe collections would not be enough; the single lock makes each request atomic.
 */
public final class WaitlistService {

    private final CourseOffering offering;
    private final LearnerDirectory learners;
    private final ReentrantLock lock = new ReentrantLock();

    // Guarded by lock. LinkedHashSet gives O(1) membership, insertion order (FIFO) and no duplicates.
    private final SequencedSet<String> enrolled = new LinkedHashSet<>();
    private final SequencedSet<String> waitlist = new LinkedHashSet<>();

    public WaitlistService(CourseOffering offering, LearnerDirectory learners) {
        this.offering = Objects.requireNonNull(offering, "offering");
        this.learners = Objects.requireNonNull(learners, "learners");
    }

    public CourseOffering offering() {
        return offering;
    }

    /** Enroll a learner, or put them on the waitlist if the offering is full. */
    public Result enroll(String learnerId) {
        lock.lock();
        try {
            if (isBlank(learnerId)) {
                return Result.of(Outcome.INVALID_REQUEST, learnerId, "Learner id is required");
            }
            // Membership is checked before the directory lookup, as in drop(), so a learner who holds a seat
            // or a waitlist place is always reported as such, even if their directory record is missing.
            if (enrolled.contains(learnerId)) {
                return Result.of(Outcome.ALREADY_ENROLLED, learnerId,
                        learnerId + " is already enrolled in " + offering.id());
            }
            if (waitlist.contains(learnerId)) {
                return Result.of(Outcome.ALREADY_WAITLISTED, learnerId,
                        learnerId + " is already on the waitlist at position " + waitlistPosition(learnerId));
            }
            Optional<Learner> learner = learners.find(learnerId);
            if (learner.isEmpty()) {
                return Result.of(Outcome.INVALID_REQUEST, learnerId, "Unknown learner: " + learnerId);
            }
            if (!offering.isEligible(learner.get())) {
                return Result.of(Outcome.REJECTED_PREREQUISITE, learnerId,
                        learnerId + " is missing prerequisites " + missingPrerequisites(learner.get()));
            }
            // waitlist.isEmpty() is defence in depth: invariant 5 already guarantees it when a seat is
            // free, and it ensures a new learner can never take a seat ahead of someone waiting.
            if (enrolled.size() < offering.capacity() && waitlist.isEmpty()) {
                enrolled.add(learnerId);
                return Result.of(Outcome.ENROLLED, learnerId,
                        learnerId + " enrolled; " + availableSeats() + " seat(s) left");
            }
            waitlist.add(learnerId);
            return Result.of(Outcome.WAITLISTED, learnerId,
                    offering.id() + " is full; " + learnerId + " is waitlisted at position " + waitlist.size());
        } finally {
            lock.unlock();
        }
    }

    /**
     * Drop a learner. An enrolled learner frees a seat, which is filled from the front of the waitlist.
     * A waitlisted learner is withdrawn from the waitlist.
     */
    public Result drop(String learnerId) {
        lock.lock();
        try {
            if (isBlank(learnerId)) {
                return Result.of(Outcome.INVALID_REQUEST, learnerId, "Learner id is required");
            }
            if (waitlist.remove(learnerId)) {
                return Result.of(Outcome.WITHDRAWN_FROM_WAITLIST, learnerId,
                        learnerId + " withdrawn from the waitlist");
            }
            if (enrolled.remove(learnerId)) {
                return promoteAfterDrop(learnerId);
            }
            if (learners.find(learnerId).isEmpty()) {
                return Result.of(Outcome.INVALID_REQUEST, learnerId, "Unknown learner: " + learnerId);
            }
            return Result.of(Outcome.NOT_ENROLLED, learnerId,
                    learnerId + " is not enrolled or waitlisted; nothing changed");
        } finally {
            lock.unlock();
        }
    }

    /** A consistent copy of the current state. */
    public Snapshot snapshot() {
        lock.lock();
        try {
            return new Snapshot(offering.id(), offering.capacity(), List.copyOf(enrolled), List.copyOf(waitlist));
        } finally {
            lock.unlock();
        }
    }

    // ---- internals: callers must hold the lock ----

    private Result promoteAfterDrop(String droppedId) {
        List<String> promoted = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        while (enrolled.size() < offering.capacity() && !waitlist.isEmpty()) {
            String candidate = waitlist.removeFirst();
            boolean eligible = learners.find(candidate).map(offering::isEligible).orElse(false);
            if (eligible) {
                enrolled.add(candidate);
                promoted.add(candidate);
            } else {
                skipped.add(candidate); // skip-and-remove policy
            }
        }

        StringBuilder message = new StringBuilder(droppedId).append(" dropped");
        if (!skipped.isEmpty()) {
            message.append("; removed ineligible waitlisted learner(s) ").append(skipped);
        }
        if (promoted.isEmpty()) {
            message.append("; no eligible learner waiting, ").append(availableSeats()).append(" seat(s) open");
        } else {
            message.append("; promoted ").append(promoted);
        }
        return new Result(Outcome.DROPPED, droppedId, message.toString(), promoted, skipped);
    }

    private int availableSeats() {
        return offering.capacity() - enrolled.size();
    }

    private int waitlistPosition(String learnerId) {
        int position = 1;
        for (String id : waitlist) {
            if (id.equals(learnerId)) {
                return position;
            }
            position++;
        }
        return -1;
    }

    private List<String> missingPrerequisites(Learner learner) {
        return offering.prerequisites().stream()
                .filter(code -> !learner.hasCompleted(code))
                .sorted()
                .toList();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
