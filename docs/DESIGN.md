# Design Specification: Course Waitlist

## 1. Scope and service boundary

One service object, `WaitlistService`, owns the enrollment and waitlist state of **one** `CourseOffering`.
It exposes three operations: `enroll`, `drop` and `snapshot`. Learner records are read through the
`LearnerDirectory` interface and are never changed by the service.

Out of scope: course catalog, multiple offerings or terms, payments, identity, frontend, persistence.

```text
 CLI / tests ──► WaitlistService ──reads──► LearnerDirectory (InMemoryLearnerDirectory)
                   │  owns, under one lock:
                   │    enrolled : LinkedHashSet<learnerId>
                   │    waitlist : LinkedHashSet<learnerId>  (front = earliest)
                   └─ CourseOffering (id, capacity, prerequisites)
```

## 2. Data model

| Type | Fields | Notes |
|------|--------|-------|
| `CourseOffering` | `id`, `capacity` (> 0), `prerequisites: Set<String>` | Immutable. `isEligible(learner)` = learner completed every prerequisite. |
| `Learner` | `id`, `completedCourses: Set<String>` | Immutable. A change of eligibility means saving a new `Learner` to the directory. |
| `Result` | `outcome`, `learnerId`, `message`, `promoted`, `skipped` | Returned by every request. |
| `Snapshot` | `offeringId`, `capacity`, `enrolled`, `waitlist` | Immutable copy taken under the lock. |

`LinkedHashSet` is used for both collections because it gives constant-time membership checks, keeps
insertion order (FIFO for the waitlist) and cannot hold duplicates.

## 3. API

```java
Result enroll(String learnerId)
Result drop(String learnerId)
Snapshot snapshot()
```

| Outcome | Returned by | State changed? |
|---------|-------------|----------------|
| `ENROLLED` | enroll | yes |
| `WAITLISTED` | enroll | yes |
| `ALREADY_ENROLLED`, `ALREADY_WAITLISTED` | enroll | no |
| `REJECTED_PREREQUISITE` | enroll | no |
| `DROPPED` (with `promoted`, `skipped`) | drop | yes |
| `WITHDRAWN_FROM_WAITLIST` | drop | yes |
| `NOT_ENROLLED` | drop | no |
| `INVALID_REQUEST` (blank id, unknown learner) | both | no |

Business outcomes are returned rather than thrown, so a caller always gets a clear result. With the
in-memory learner directory no step of a request can fail partway, so state is never left half-updated.
A directory that can throw (for example a remote store) could interrupt a drop after the dropped learner and
the promotion candidate have been removed; that case is out of scope and listed under limitations in the README
(review finding 1). Exceptions are used only for programming errors, such as an offering constructed with
capacity 0.

## 4. Prerequisite and waitlist policy (assumptions)

1. A learner is **eligible** if they have completed every course code in `prerequisites`. An empty set means anyone is eligible.
2. Eligibility is checked **at enroll** and **again at promotion**, because a learner's record can change while they wait.
3. An ineligible learner who asks to enroll gets `REJECTED_PREREQUISITE` and is **not** waitlisted (AC2 says only eligible learners join).
4. **Skip-and-remove:** when promotion reaches a learner who is no longer eligible, that learner is removed
   from the waitlist, reported in `Result.skipped()`, and promotion moves to the next learner. The loop runs until
   the seat is filled or the waitlist is empty. A removed learner may enroll again later and joins the back of the queue.
5. Dropping a **waitlisted** learner withdraws them; no seat opens, so no promotion runs.
6. A promoted learner is enrolled immediately; there is no offer/accept step.

**Why skip-and-remove rather than skip-and-retain:** keeping an ineligible learner at the front would mean
re-checking them on every promotion, and would leave the queue holding learners who can never be promoted.
Removing them keeps invariant 5 below simple and true: whenever a seat is free, nobody is waiting. The cost is
that a learner who regains the prerequisite loses their place. That is a deliberate, documented tradeoff and is
covered by the test `skippedLearnerWhoRegainsPrerequisiteRejoinsAtBackOfQueue`.

## 5. Invariants

These hold after every public method returns. Tests check invariants 1, 2, 3 and 5 through
`Invariants.assertInvariants`. Invariant 4 (join order) cannot be checked from a snapshot alone, so tests check it
with explicit expected-order assertions (review finding 4).

1. `enrolled.size() <= capacity`
2. No duplicates in `enrolled` or in `waitlist`.
3. No learner is both enrolled and waitlisted.
4. The waitlist is in join order.
5. If a seat is free, the waitlist is empty.

## 6. Algorithms

**enroll(id)**: under the lock:
blank id → `INVALID_REQUEST`; already enrolled → `ALREADY_ENROLLED`; already waiting → `ALREADY_WAITLISTED`;
unknown learner → `INVALID_REQUEST`; not eligible → `REJECTED_PREREQUISITE`;
seat free **and** waitlist empty → `ENROLLED`; otherwise append to the waitlist → `WAITLISTED`.

Membership is checked before the directory lookup and the prerequisite check, as in `drop`. A learner who already
holds a seat or a place is told so even if their record is missing or they have since lost the prerequisite
(review findings 2 and 11).

The extra "waitlist empty" check is defence in depth. Invariant 5 already guarantees it, and the check makes it
impossible for a newcomer to take a seat ahead of someone waiting.

**drop(id)**: under the lock:
blank id → `INVALID_REQUEST`; in waitlist → remove, `WITHDRAWN_FROM_WAITLIST`;
in enrolled → remove, then promote; unknown learner → `INVALID_REQUEST`; otherwise `NOT_ENROLLED`.

**promote** (runs inside drop, lock already held):

```text
while seats free and waitlist not empty:
    candidate = waitlist.removeFirst()
    if candidate is still eligible: enrolled.add(candidate), record as promoted
    else: record as skipped          # skip-and-remove
```

## 7. Concurrency and persistence

- **Persistence:** in memory only, as allowed by the assessment when no starter project is supplied.
- **Concurrency:** every operation runs as one critical section under a single `ReentrantLock`. Each request is a
  check-then-act across *two* collections (for example "not enrolled, not waiting, seat free → add"). Making
  each collection thread-safe on its own (`ConcurrentHashMap`, `ConcurrentLinkedQueue`) would not make that
  sequence atomic, so that approach was rejected.
- `snapshot()` takes the same lock, so readers never see a half-applied change.
- A fair lock was not used. FIFO order is defined by the order requests acquire the lock, and promotion order is
  defined by the waitlist, not by thread scheduling.
- **Multi-instance path (not built):** keep the same algorithm inside a database transaction that locks the
  offering row (`SELECT ... FOR UPDATE`), with a unique constraint on (offering_id, learner_id) and a
  `joined_at`/sequence column for waitlist order.

## 8. Testing approach

- `WaitlistServiceTest`: one `@Nested` group per acceptance criterion (AC1–AC5), plus model validation.
- `WaitlistConcurrencyTest` (AC6): threads are released together through a start latch, and each of the 8 tests is
  repeated 25 times. They cover overbooking, concurrent duplicate enrolls, concurrent repeated drops, drops racing
  new enrolls (FIFO must hold and newcomers must not jump the queue), snapshots read during writes, skipping
  ineligible learners under contention, and two requests racing on the same learner.
- **Mutation checks**: the code was deliberately broken to confirm the tests catch it. Removing the lock, switching
  FIFO to LIFO, skipping the eligibility check at promotion, checking eligibility before membership, and treating a
  learner missing from the directory as eligible were each caught. Results are in `AI_USAGE.md`.
