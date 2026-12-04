package com.example.registration;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shared checks for the enrollment and waitlist invariants documented on {@link WaitlistService}. */
final class Invariants {

    private Invariants() {
    }

    static void assertInvariants(Snapshot s) {
        assertTrue(s.enrolled().size() <= s.capacity(),
                "over capacity: " + s.enrolled().size() + " > " + s.capacity());
        assertEquals(s.enrolled().size(), new HashSet<>(s.enrolled()).size(), "duplicate in enrolled: " + s.enrolled());
        assertEquals(s.waitlist().size(), new HashSet<>(s.waitlist()).size(), "duplicate in waitlist: " + s.waitlist());

        Set<String> both = new HashSet<>(s.enrolled());
        both.retainAll(s.waitlist());
        assertTrue(both.isEmpty(), "learner both enrolled and waitlisted: " + both);

        if (s.availableSeats() > 0) {
            assertTrue(s.waitlist().isEmpty(), "seat free while learners wait: " + s);
        }
    }
}
