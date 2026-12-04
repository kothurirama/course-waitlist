package com.example.registration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.example.registration.Invariants.assertInvariants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaitlistServiceTest {

    private static final String PREREQ = "CS101";

    private InMemoryLearnerDirectory learners;

    @BeforeEach
    void setUp() {
        learners = new InMemoryLearnerDirectory();
        for (String id : List.of("L1", "L2", "L3", "L4", "L5")) {
            learners.save(eligible(id));
        }
        learners.save(new Learner("NOPRE", Set.of("MATH100"))); // missing CS101
    }

    // ---------------------------------------------------------------- AC1

    @Nested
    @DisplayName("AC1: enrollment with available capacity")
    class AvailableCapacity {

        @Test
        void enrollsWhenSeatAvailableAndPrerequisiteMet() {
            WaitlistService service = serviceWithCapacity(2);

            Result result = service.enroll("L1");

            assertEquals(Outcome.ENROLLED, result.outcome());
            assertEquals("L1", result.learnerId());
            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(1, service.snapshot().availableSeats());
            assertTrue(service.snapshot().waitlist().isEmpty());
        }

        @Test
        void fillsSeatsUpToCapacityInRequestOrder() {
            WaitlistService service = serviceWithCapacity(3);

            assertEquals(Outcome.ENROLLED, service.enroll("L1").outcome());
            assertEquals(Outcome.ENROLLED, service.enroll("L2").outcome());
            assertEquals(Outcome.ENROLLED, service.enroll("L3").outcome());

            Snapshot s = service.snapshot();
            assertEquals(List.of("L1", "L2", "L3"), s.enrolled());
            assertEquals(0, s.availableSeats());
            assertInvariants(s);
        }

        @Test
        void offeringWithoutPrerequisitesAcceptsAnyKnownLearner() {
            WaitlistService service = new WaitlistService(new CourseOffering("ART101-F26", 1, Set.of()), learners);

            assertEquals(Outcome.ENROLLED, service.enroll("NOPRE").outcome());
        }
    }

    // ---------------------------------------------------------------- AC2

    @Nested
    @DisplayName("AC2: full capacity and duplicate enroll requests")
    class FullCapacityAndDuplicates {

        @Test
        void eligibleLearnerJoinsWaitlistWhenFull() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");

            Result result = service.enroll("L2");

            assertEquals(Outcome.WAITLISTED, result.outcome());
            assertTrue(result.message().contains("position 1"), result.message());
            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(List.of("L2"), service.snapshot().waitlist());
        }

        @Test
        void waitlistKeepsJoinOrder() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");

            assertTrue(service.enroll("L2").message().contains("position 1"));
            assertTrue(service.enroll("L3").message().contains("position 2"));
            assertTrue(service.enroll("L4").message().contains("position 3"));

            assertEquals(List.of("L2", "L3", "L4"), service.snapshot().waitlist());
        }

        @Test
        void duplicateEnrollOfEnrolledLearnerCreatesNoRecord() {
            WaitlistService service = serviceWithCapacity(2);
            service.enroll("L1");

            Result result = service.enroll("L1");

            assertEquals(Outcome.ALREADY_ENROLLED, result.outcome());
            assertFalse(result.outcome().stateChanged());
            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(1, service.snapshot().availableSeats());
        }

        @Test
        void duplicateEnrollOfWaitlistedLearnerCreatesNoRecord() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");

            Result result = service.enroll("L2");

            assertEquals(Outcome.ALREADY_WAITLISTED, result.outcome());
            assertTrue(result.message().contains("position 1"), result.message());
            assertEquals(List.of("L2", "L3"), service.snapshot().waitlist());
        }

        @Test
        void duplicateEnrollIsRecognisedEvenWhenLearnerRecordIsMissing() { // review finding 2
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            learners.remove("L1");
            learners.remove("L2");

            assertEquals(Outcome.ALREADY_ENROLLED, service.enroll("L1").outcome());
            assertEquals(Outcome.ALREADY_WAITLISTED, service.enroll("L2").outcome());
            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(List.of("L2"), service.snapshot().waitlist());
        }

        @Test
        void manyDuplicateRequestsLeaveExactlyOneRecordEach() {
            WaitlistService service = serviceWithCapacity(1);
            for (int i = 0; i < 5; i++) {
                service.enroll("L1");
                service.enroll("L2");
            }

            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(List.of("L2"), service.snapshot().waitlist());
        }
    }

    // ---------------------------------------------------------------- AC3

    @Nested
    @DisplayName("AC3: drop opens a seat and promotes the earliest eligible learner")
    class DropAndFifoPromotion {

        @Test
        void dropWithEmptyWaitlistOpensSeat() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");

            Result result = service.drop("L1");

            assertEquals(Outcome.DROPPED, result.outcome());
            assertTrue(result.promoted().isEmpty());
            assertEquals(1, service.snapshot().availableSeats());
            assertEquals(Outcome.ENROLLED, service.enroll("L2").outcome(), "freed seat is reusable");
        }

        @Test
        void dropPromotesEarliestWaitlistedLearner() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");

            Result result = service.drop("L1");

            assertEquals(Outcome.DROPPED, result.outcome());
            assertEquals(List.of("L2"), result.promoted());
            assertEquals(List.of("L2"), service.snapshot().enrolled());
            assertEquals(List.of("L3", "L4"), service.snapshot().waitlist());
            assertInvariants(service.snapshot());
        }

        @Test
        void successiveDropsPromoteInJoinOrder() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");

            assertEquals(List.of("L2"), service.drop("L1").promoted());
            assertEquals(List.of("L3"), service.drop("L2").promoted());
            assertEquals(List.of("L4"), service.drop("L3").promoted());
            assertEquals(List.of("L4"), service.snapshot().enrolled());
            assertTrue(service.snapshot().waitlist().isEmpty());
        }

        @Test
        void droppedLearnerWhoReEnrollsJoinsBackOfQueue() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");

            service.drop("L1");                 // L2 promoted
            Result again = service.enroll("L1");

            assertEquals(Outcome.WAITLISTED, again.outcome());
            assertEquals(List.of("L3", "L1"), service.snapshot().waitlist());
        }

        @Test
        void withdrawingFromWaitlistKeepsOthersInOrderAndDoesNotPromote() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");

            Result result = service.drop("L3");

            assertEquals(Outcome.WITHDRAWN_FROM_WAITLIST, result.outcome());
            assertTrue(result.promoted().isEmpty());
            assertEquals(List.of("L1"), service.snapshot().enrolled());
            assertEquals(List.of("L2", "L4"), service.snapshot().waitlist());
            assertInvariants(service.snapshot());
        }

        @Test
        void dropFromMiddleOfEnrolledListPromotesFromWaitlist() {
            WaitlistService service = serviceWithCapacity(3);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");

            assertEquals(List.of("L4"), service.drop("L2").promoted());
            assertEquals(List.of("L1", "L3", "L4"), service.snapshot().enrolled());
            assertInvariants(service.snapshot());
        }

        @Test
        void dropWhenSeatsAreAlreadyOpenPromotesNobody() { // review finding 13
            WaitlistService service = serviceWithCapacity(3);
            service.enroll("L1");

            Result result = service.drop("L1");

            assertEquals(Outcome.DROPPED, result.outcome());
            assertTrue(result.promoted().isEmpty());
            assertTrue(result.skipped().isEmpty());
            assertEquals(3, service.snapshot().availableSeats());
            assertInvariants(service.snapshot());
        }
    }

    // ---------------------------------------------------------------- AC4

    @Nested
    @DisplayName("AC4: ineligible learners are never enrolled or promoted (skip-and-remove policy)")
    class PrerequisitesAndIneligibility {

        @Test
        void learnerMissingPrerequisiteIsRejectedWhenSeatsAreFree() {
            WaitlistService service = serviceWithCapacity(2);

            Result result = service.enroll("NOPRE");

            assertEquals(Outcome.REJECTED_PREREQUISITE, result.outcome());
            assertTrue(result.message().contains(PREREQ), result.message());
            assertTrue(service.snapshot().enrolled().isEmpty());
            assertTrue(service.snapshot().waitlist().isEmpty());
        }

        @Test
        void learnerMissingPrerequisiteIsNotWaitlistedWhenFull() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");

            Result result = service.enroll("NOPRE");

            assertEquals(Outcome.REJECTED_PREREQUISITE, result.outcome());
            assertTrue(service.snapshot().waitlist().isEmpty());
        }

        @Test
        void learnerMustHaveEveryPrerequisite() {
            learners.save(new Learner("HALF", Set.of("CS101")));
            learners.save(new Learner("FULL", Set.of("CS101", "MATH200")));
            WaitlistService service = new WaitlistService(
                    new CourseOffering("CS301-F26", 2, Set.of("CS101", "MATH200")), learners);

            Result half = service.enroll("HALF");
            assertEquals(Outcome.REJECTED_PREREQUISITE, half.outcome());
            assertTrue(half.message().contains("MATH200"), half.message());
            assertEquals(Outcome.ENROLLED, service.enroll("FULL").outcome());
        }

        @Test
        void ineligibleLearnerAtFrontIsSkippedAndRemoved() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");
            loseEligibility("L2");

            Result result = service.drop("L1");

            assertEquals(List.of("L2"), result.skipped());
            assertEquals(List.of("L3"), result.promoted());
            assertEquals(List.of("L3"), service.snapshot().enrolled());
            assertEquals(List.of("L4"), service.snapshot().waitlist());
            assertInvariants(service.snapshot());
        }

        @Test
        void policyIsAppliedConsistentlyAcrossDrops() {
            WaitlistService service = serviceWithCapacity(2);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");
            service.enroll("L5");
            loseEligibility("L3");
            loseEligibility("L5");

            Result first = service.drop("L1");
            assertEquals(List.of("L3"), first.skipped());
            assertEquals(List.of("L4"), first.promoted());

            Result second = service.drop("L2");
            assertEquals(List.of("L5"), second.skipped());
            assertTrue(second.promoted().isEmpty());

            Snapshot s = service.snapshot();
            assertEquals(List.of("L4"), s.enrolled());
            assertTrue(s.waitlist().isEmpty());
            assertEquals(1, s.availableSeats());
            assertInvariants(s);
        }

        @Test
        void allWaitingLearnersIneligibleLeavesSeatOpenForNextEligibleLearner() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            loseEligibility("L2");
            loseEligibility("L3");

            Result result = service.drop("L1");

            assertEquals(List.of("L2", "L3"), result.skipped());
            assertTrue(result.promoted().isEmpty());
            assertEquals(1, service.snapshot().availableSeats());
            assertTrue(service.snapshot().waitlist().isEmpty());
            assertEquals(Outcome.ENROLLED, service.enroll("L4").outcome());
        }

        @Test
        void skippedLearnerWhoRegainsPrerequisiteRejoinsAtBackOfQueue() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            service.enroll("L4");
            loseEligibility("L2");
            service.drop("L1");                 // L2 skipped and removed, L3 promoted

            learners.save(eligible("L2"));      // L2 completes the prerequisite again
            Result result = service.enroll("L2");

            assertEquals(Outcome.WAITLISTED, result.outcome());
            assertEquals(List.of("L4", "L2"), service.snapshot().waitlist());
        }

        @Test
        void enrollAfterLosingPrerequisiteReportsTheExistingPlace() { // review finding 11
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            loseEligibility("L1");
            loseEligibility("L2");
            Snapshot before = service.snapshot();

            // Membership is checked before eligibility, so the learner is told where they already are.
            assertEquals(Outcome.ALREADY_ENROLLED, service.enroll("L1").outcome());
            assertEquals(Outcome.ALREADY_WAITLISTED, service.enroll("L2").outcome());
            assertEquals(before, service.snapshot());
        }

        @Test
        void learnerRemovedFromDirectoryWhileWaitingIsSkipped() { // review finding 12
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            learners.remove("L2");

            Result result = service.drop("L1");

            assertEquals(List.of("L2"), result.skipped());
            assertEquals(List.of("L3"), result.promoted());
            assertEquals(List.of("L3"), service.snapshot().enrolled());
            assertTrue(service.snapshot().waitlist().isEmpty());
            assertInvariants(service.snapshot());
        }
    }

    // ---------------------------------------------------------------- AC5

    @Nested
    @DisplayName("AC5: invalid requests and repeated drops do not corrupt state")
    class InvalidAndRepeatedRequests {

        private WaitlistService service;
        private Snapshot before;

        @BeforeEach
        void populate() {
            service = serviceWithCapacity(1);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            before = service.snapshot();
        }

        @AfterEach
        void invariantsStillHold() { // review finding 5
            assertInvariants(service.snapshot());
        }

        @Test
        void invalidEnrollRequestsAreRejectedWithoutStateChange() {
            for (String bad : new String[] {null, "", "   ", "GHOST"}) {
                Result result = service.enroll(bad);
                assertEquals(Outcome.INVALID_REQUEST, result.outcome(), "input: " + bad);
                assertFalse(result.message().isBlank());
            }
            assertEquals(before, service.snapshot());
        }

        @Test
        void invalidDropRequestsAreRejectedWithoutStateChange() {
            for (String bad : new String[] {null, "", "   ", "GHOST"}) {
                Result result = service.drop(bad);
                assertEquals(Outcome.INVALID_REQUEST, result.outcome(), "input: " + bad);
            }
            assertEquals(before, service.snapshot());
        }

        @Test
        void dropOfKnownLearnerWhoIsNotEnrolledReturnsNotEnrolled() {
            Result result = service.drop("L4");

            assertEquals(Outcome.NOT_ENROLLED, result.outcome());
            assertFalse(result.outcome().stateChanged());
            assertEquals(before, service.snapshot());
        }

        @Test
        void repeatedDropDoesNotFreeAnotherSeatOrPromoteAgain() {
            Result first = service.drop("L1");
            assertEquals(Outcome.DROPPED, first.outcome());
            assertEquals(List.of("L2"), first.promoted());
            Snapshot afterFirstDrop = service.snapshot();

            Result second = service.drop("L1");

            assertEquals(Outcome.NOT_ENROLLED, second.outcome());
            assertTrue(second.promoted().isEmpty());
            assertEquals(afterFirstDrop, service.snapshot());
            assertEquals(List.of("L2"), afterFirstDrop.enrolled());
            assertEquals(List.of("L3"), afterFirstDrop.waitlist());
        }

        @Test
        void repeatedWithdrawFromWaitlistIsHarmless() {
            assertEquals(Outcome.WITHDRAWN_FROM_WAITLIST, service.drop("L3").outcome());
            assertEquals(Outcome.NOT_ENROLLED, service.drop("L3").outcome());
            assertEquals(List.of("L2"), service.snapshot().waitlist());
        }

        @Test
        void rejectedEnrollDoesNotChangeState() {
            assertEquals(Outcome.REJECTED_PREREQUISITE, service.enroll("NOPRE").outcome());
            assertEquals(before, service.snapshot());
        }
    }

    // ---------------------------------------------------------------- documented limitation

    @Nested
    @DisplayName("Documented limitation: a learner directory that throws (review finding 6)")
    class DirectoryFailure {

        /**
         * Characterisation test for a known limitation (README limitations, DESIGN §3), not desired behaviour.
         * The in-memory directory cannot throw; a remote one could. If the drop is ever made failure-safe,
         * this test will fail and should be rewritten to expect unchanged state.
         */
        @Test
        void throwingDirectoryDuringPromotionLeavesTheDropHalfApplied() {
            AtomicBoolean directoryDown = new AtomicBoolean(false);
            LearnerDirectory flaky = id -> {
                if (directoryDown.get() && "L2".equals(id)) {
                    throw new IllegalStateException("directory timeout");
                }
                return learners.find(id);
            };
            WaitlistService service = new WaitlistService(new CourseOffering("CS201-F26", 1, Set.of(PREREQ)), flaky);
            service.enroll("L1");
            service.enroll("L2");
            service.enroll("L3");
            directoryDown.set(true);

            assertThrows(IllegalStateException.class, () -> service.drop("L1"));

            Snapshot s = service.snapshot();
            assertTrue(s.enrolled().isEmpty(), "L1 was already removed when the lookup failed");
            assertEquals(List.of("L3"), s.waitlist(), "L2 was taken off the waitlist and is lost");
            assertEquals(1, s.availableSeats(), "a seat is free while L3 waits: invariant 5 is broken");
        }
    }

    // ---------------------------------------------------------------- model guards

    @Nested
    @DisplayName("Model validation")
    class ModelValidation {

        @Test
        void offeringRejectsNonPositiveCapacity() {
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering("X", 0, Set.of()));
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering("X", -1, Set.of()));
        }

        @Test
        void offeringAndLearnerRejectBlankIds() {
            assertThrows(IllegalArgumentException.class, () -> new CourseOffering(" ", 1, Set.of()));
            assertThrows(IllegalArgumentException.class, () -> new Learner("", Set.of()));
        }

        @Test
        void snapshotCannotBeUsedToModifyState() {
            WaitlistService service = serviceWithCapacity(1);
            service.enroll("L1");
            Snapshot s = service.snapshot();

            assertThrows(UnsupportedOperationException.class, () -> s.enrolled().add("HACK"));
            assertEquals(List.of("L1"), service.snapshot().enrolled());
        }
    }

    // ---------------------------------------------------------------- helpers

    private WaitlistService serviceWithCapacity(int capacity) {
        return new WaitlistService(new CourseOffering("CS201-F26", capacity, Set.of(PREREQ)), learners);
    }

    private static Learner eligible(String id) {
        return new Learner(id, Set.of(PREREQ));
    }

    /** Simulates a learner's prerequisite being revoked after they joined the waitlist. */
    private void loseEligibility(String id) {
        learners.save(new Learner(id, Set.of()));
    }
}
