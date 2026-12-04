package com.example.registration;

import java.util.Objects;
import java.util.Set;

/**
 * One course offering with a fixed seat capacity and a prerequisite rule.
 *
 * <p>Prerequisite rule: a learner is eligible only if they have completed
 * <b>every</b> course code in {@link #prerequisites()}. An empty set means no prerequisites.
 */
public record CourseOffering(String id, int capacity, Set<String> prerequisites) {

    public CourseOffering {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Offering id must not be blank");
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be positive, was " + capacity);
        }
        prerequisites = Set.copyOf(Objects.requireNonNull(prerequisites, "prerequisites"));
    }

    public boolean isEligible(Learner learner) {
        return prerequisites.stream().allMatch(learner::hasCompleted);
    }
}
