package com.example.registration;

import java.util.Optional;

/** Read access to learner records. The waitlist service never mutates learners. */
public interface LearnerDirectory {

    Optional<Learner> find(String learnerId);
}
