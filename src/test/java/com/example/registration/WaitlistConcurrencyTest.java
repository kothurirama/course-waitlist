package com.example.registration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.example.registration.Invariants.assertInvariants;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AC6: focused concurrency tests. Every test releases all threads at the same instant through a
 * start latch so that requests really overlap, and is repeated to make interleavings more likely.
 */
@DisplayName("AC6: concurrent requests keep capacity and queue state correct")
class WaitlistConcurrencyTest {

    private static final String PREREQ = "CS101";
    private static final int REPEATS = 25;

    private InMemoryLearnerDirectory learners;

    @BeforeEach
    void setUp() {
        learners = new InMemoryLearnerDirectory();
    }

    @RepeatedTest(REPEATS)
    void concurrentEnrollmentsNeverOverbook() throws Exception {
        List<String> ids = register("S", 100);
        WaitlistService service = service(10);

        List<Result> results = runConcurrently(ids.stream()
                .map(id -> (Callable<Result>) () -> service.enroll(id))
                .toList());

        assertEquals(10, count(results, Outcome.ENROLLED));
        assertEquals(90, count(results, Outcome.WAITLISTED));
        Snapshot s = service.snapshot();
        assertEquals(10, s.enrolled().size());
        assertEquals(90, s.waitlist().size());
        Set<String> everyone = new HashSet<>(s.enrolled());
        everyone.addAll(s.waitlist());
        assertEquals(new HashSet<>(ids), everyone);
        assertInvariants(s);
    }

    @RepeatedTest(REPEATS)
    void concurrentDuplicateEnrollsCreateOneRecord() throws Exception {
        register("S", 1);
        WaitlistService service = service(5);

        List<Result> results = runConcurrently(IntStream.range(0, 50)
                .mapToObj(i -> (Callable<Result>) () -> service.enroll("S1"))
                .toList());

        assertEquals(1, count(results, Outcome.ENROLLED));
        assertEquals(49, count(results, Outcome.ALREADY_ENROLLED));
        assertEquals(List.of("S1"), service.snapshot().enrolled());
        assertInvariants(service.snapshot());
    }

    /**
     * Duplicate-drop check under concurrency: exactly one of many identical drops succeeds.
     * In a mutation check this test still passed with the lock removed, so it is not evidence that the lock
     * works; {@link #concurrentDropsAndNewEnrollsPreserveFifoPromotion} is (see docs/AI_USAGE.md).
     */
    @RepeatedTest(REPEATS)
    void concurrentRepeatedDropsPromoteExactlyOnce() throws Exception {
        register("S", 3);
        WaitlistService service = service(1);
        service.enroll("S1");
        service.enroll("S2");
        service.enroll("S3");

        List<Result> results = runConcurrently(IntStream.range(0, 30)
                .mapToObj(i -> (Callable<Result>) () -> service.drop("S1"))
                .toList());

        assertEquals(1, count(results, Outcome.DROPPED));
        assertEquals(29, count(results, Outcome.NOT_ENROLLED));
        assertEquals(List.of("S2"), service.snapshot().enrolled());
        assertEquals(List.of("S3"), service.snapshot().waitlist());
        assertInvariants(service.snapshot());
    }

    @RepeatedTest(REPEATS)
    void concurrentDropsAndNewEnrollsPreserveFifoPromotion() throws Exception {
        List<String> enrolled = register("E", 5);
        List<String> waiting = register("W", 20);
        List<String> newcomers = register("N", 10);
        WaitlistService service = service(5);
        enrolled.forEach(service::enroll);
        waiting.forEach(service::enroll);   // W1..W20 waitlisted in order

        List<Callable<Result>> tasks = new ArrayList<>();
        enrolled.forEach(id -> tasks.add(() -> service.drop(id)));
        newcomers.forEach(id -> tasks.add(() -> service.enroll(id)));
        List<Result> results = runConcurrently(tasks);

        assertEquals(5, count(results, Outcome.DROPPED));
        assertEquals(10, count(results, Outcome.WAITLISTED), "newcomers must never jump the queue");

        Snapshot s = service.snapshot();
        assertEquals(waiting.subList(0, 5), s.enrolled(), "the five earliest waiters are promoted, in order");
        assertEquals(waiting.subList(5, 20), s.waitlist().subList(0, 15), "remaining waiters keep their order");
        assertEquals(new HashSet<>(newcomers), new HashSet<>(s.waitlist().subList(15, 25)));
        assertInvariants(s);
    }

    @RepeatedTest(REPEATS)
    void snapshotsTakenDuringConcurrentWritesAlwaysSatisfyInvariants() throws Exception { // review finding 8
        List<String> enrolled = register("E", 10);
        List<String> waiting = register("W", 10);
        List<String> newcomers = register("N", 20);
        WaitlistService service = service(10);
        enrolled.forEach(service::enroll);
        waiting.forEach(service::enroll);

        List<Callable<Object>> tasks = new ArrayList<>();
        enrolled.forEach(id -> tasks.add(() -> service.drop(id)));
        newcomers.forEach(id -> tasks.add(() -> service.enroll(id)));
        for (int reader = 0; reader < 10; reader++) {
            tasks.add(() -> {
                for (int i = 0; i < 200; i++) {
                    assertInvariants(service.snapshot()); // a failure here surfaces from runConcurrently
                }
                return "reader done";
            });
        }
        runConcurrently(tasks);

        Snapshot s = service.snapshot();
        assertEquals(waiting, s.enrolled(), "every drop promoted the earliest waiter");
        assertEquals(20, s.waitlist().size());
        assertInvariants(s);
    }

    @RepeatedTest(REPEATS)
    void concurrentDropsSkipIneligibleLearnersInOrder() throws Exception { // review finding 9
        List<String> enrolled = register("E", 5);
        List<String> waiting = register("W", 10);
        List<String> newcomers = register("N", 5);
        WaitlistService service = service(5);
        enrolled.forEach(service::enroll);
        waiting.forEach(service::enroll);
        for (String id : List.of("W2", "W4", "W6")) {
            learners.save(new Learner(id, Set.of())); // prerequisite revoked while waiting
        }

        List<Callable<Result>> tasks = new ArrayList<>();
        enrolled.forEach(id -> tasks.add(() -> service.drop(id)));
        newcomers.forEach(id -> tasks.add(() -> service.enroll(id)));
        List<Result> results = runConcurrently(tasks);

        Set<String> skipped = new HashSet<>();
        results.forEach(r -> skipped.addAll(r.skipped()));
        assertEquals(Set.of("W2", "W4", "W6"), skipped);
        Snapshot s = service.snapshot();
        assertEquals(List.of("W1", "W3", "W5", "W7", "W8"), s.enrolled());
        assertEquals(List.of("W9", "W10"), s.waitlist().subList(0, 2));
        assertEquals(new HashSet<>(newcomers), new HashSet<>(s.waitlist().subList(2, 7)));
        assertInvariants(s);
    }

    @RepeatedTest(REPEATS)
    void concurrentDropsOfEnrolledAndWaitingLearnerLeaveNobody() throws Exception { // review finding 10
        register("S", 2);
        WaitlistService service = service(1);
        service.enroll("S1");
        service.enroll("S2");
        List<Callable<Result>> tasks = List.of(() -> service.drop("S1"), () -> service.drop("S2"));

        List<Result> results = runConcurrently(tasks);

        // Either S2 is withdrawn first, or S1's drop promotes S2 and S2 is then dropped. Both end empty.
        assertEquals(Outcome.DROPPED, results.get(0).outcome());
        Outcome s2 = results.get(1).outcome();
        assertTrue(s2 == Outcome.WITHDRAWN_FROM_WAITLIST || s2 == Outcome.DROPPED, "S2 outcome: " + s2);
        assertEquals(s2 == Outcome.DROPPED ? List.of("S2") : List.of(), results.get(0).promoted());
        assertTrue(service.snapshot().enrolled().isEmpty());
        assertTrue(service.snapshot().waitlist().isEmpty());
        assertInvariants(service.snapshot());
    }

    @RepeatedTest(REPEATS)
    void concurrentEnrollAndDropOfSameLearnerEndConsistently() throws Exception { // review finding 10
        register("S", 1);
        WaitlistService service = service(1);
        List<Callable<Result>> tasks = List.of(() -> service.enroll("S1"), () -> service.drop("S1"));

        List<Result> results = runConcurrently(tasks);

        assertEquals(Outcome.ENROLLED, results.get(0).outcome());
        Outcome drop = results.get(1).outcome();
        if (drop == Outcome.DROPPED) {      // the enroll ran first
            assertTrue(service.snapshot().enrolled().isEmpty());
        } else {                            // the drop ran first and found nothing
            assertEquals(Outcome.NOT_ENROLLED, drop);
            assertEquals(List.of("S1"), service.snapshot().enrolled());
        }
        assertInvariants(service.snapshot());
    }

    // ---------------------------------------------------------------- helpers

    private WaitlistService service(int capacity) {
        return new WaitlistService(new CourseOffering("CS201-F26", capacity, Set.of(PREREQ)), learners);
    }

    /** Registers eligible learners prefix1..prefixN and returns their ids in order. */
    private List<String> register(String prefix, int n) {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            String id = prefix + i;
            learners.save(new Learner(id, Set.of(PREREQ)));
            ids.add(id);
        }
        return ids;
    }

    private static int count(List<Result> results, Outcome outcome) {
        return (int) results.stream().filter(r -> r.outcome() == outcome).count();
    }

    /** Runs all tasks on separate threads, releasing them together, and returns results in task order. */
    private static <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return task.call();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "threads did not start");
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
