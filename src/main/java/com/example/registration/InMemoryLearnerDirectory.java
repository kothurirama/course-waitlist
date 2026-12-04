package com.example.registration;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory learner store. {@link #save} adds a learner or replaces their record;
 * {@link #remove} deletes a record (used to test learners whose record disappears while enrolled or waiting).
 */
public final class InMemoryLearnerDirectory implements LearnerDirectory {

    private final Map<String, Learner> learners = new ConcurrentHashMap<>();

    public void save(Learner learner) {
        Objects.requireNonNull(learner, "learner");
        learners.put(learner.id(), learner);
    }

    public void remove(String learnerId) {
        learners.remove(Objects.requireNonNull(learnerId, "learnerId"));
    }

    @Override
    public Optional<Learner> find(String learnerId) {
        if (learnerId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(learners.get(learnerId));
    }
}
