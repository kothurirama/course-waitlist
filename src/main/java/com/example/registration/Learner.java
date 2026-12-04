package com.example.registration;

import java.util.Objects;
import java.util.Set;

/**
 * A learner and the course codes they have completed.
 * Immutable: to change a learner's completed courses, save a new instance to the directory.
 */
public record Learner(String id, Set<String> completedCourses) {

    public Learner {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Learner id must not be blank");
        }
        completedCourses = Set.copyOf(Objects.requireNonNull(completedCourses, "completedCourses"));
    }

    public boolean hasCompleted(String courseCode) {
        return completedCourses.contains(courseCode);
    }
}
