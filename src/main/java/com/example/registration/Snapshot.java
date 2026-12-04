package com.example.registration;

import java.util.List;

/**
 * A consistent, immutable view of one offering's state, taken under the service lock.
 *
 * @param enrolled learners holding a seat, in the order they got it
 * @param waitlist waiting learners, front of the queue first
 */
public record Snapshot(String offeringId, int capacity, List<String> enrolled, List<String> waitlist) {

    public Snapshot {
        enrolled = List.copyOf(enrolled);
        waitlist = List.copyOf(waitlist);
    }

    public int availableSeats() {
        return capacity - enrolled.size();
    }
}
