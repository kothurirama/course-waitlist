# Course Waitlist

Enrollment, drop and FIFO waitlist promotion for **one course offering**, built as a small Java service
with an in-memory store and a minimal command-line front end (no starter project was supplied, so this
uses the assessment's "minimal service or CLI fallback").

- Design specification: [`docs/DESIGN.md`](docs/DESIGN.md)
- AI prompt and use record: [`docs/AI_USAGE.md`](docs/AI_USAGE.md)

## Requirements

- JDK 21 or later
- Maven 3.9 or later
- No other dependencies at runtime. JUnit 5 is the only test dependency.

## Build and test

```bash
mvn test                                     # all tests (unit, concurrency, CLI)
mvn "-Dtest=WaitlistServiceTest*" test       # functional tests only (AC1-AC5); the * includes the @Nested classes
mvn "-Dtest=WaitlistConcurrencyTest" test    # concurrency tests only (AC6)
mvn package                                  # tests + builds target/course-waitlist-1.0.0.jar
```

The quotes around `-Dtest=...` make the same command work in bash, Windows `cmd` and PowerShell.

## Run the CLI

```bash
# scripted demo that walks through every acceptance criterion
java -jar target/course-waitlist-1.0.0.jar < demo/demo-script.txt                       # bash, zsh, Windows cmd
Get-Content demo/demo-script.txt | java -jar target/course-waitlist-1.0.0.jar           # Windows PowerShell

# interactive
java -jar target/course-waitlist-1.0.0.jar
java -jar target/course-waitlist-1.0.0.jar --offering CS301-F26 --capacity 3 --prereqs CS101,MATH200
```

Commands: `learner <id> [course,course,...]`, `enroll <id>`, `drop <id>`, `show`, `help`, `quit`.
Defaults: offering `CS201-F26`, capacity `2`, prerequisite `CS101` (`--prereqs -` means none).

Expected output of the demo script (abridged):

```text
ENROLLED: L1 enrolled; 1 seat(s) left
ENROLLED: L2 enrolled; 0 seat(s) left
WAITLISTED: CS201-F26 is full; L3 is waitlisted at position 1
WAITLISTED: CS201-F26 is full; L4 is waitlisted at position 2
ALREADY_WAITLISTED: L3 is already on the waitlist at position 1
ALREADY_ENROLLED: L1 is already enrolled in CS201-F26
REJECTED_PREREQUISITE: NOPRE is missing prerequisites [CS101]
DROPPED: L1 dropped; removed ineligible waitlisted learner(s) [L3]; promoted [L4]
NOT_ENROLLED: L1 is not enrolled or waitlisted; nothing changed
INVALID_REQUEST: Unknown learner: GHOST
INVALID_REQUEST: Learner id is required
```

## Project layout

```text
src/main/java/com/example/registration/
  WaitlistService.java          enroll / drop / promotion, all under one lock
  CourseOffering.java           id, capacity, prerequisite rule
  Learner.java                  id, completed courses
  LearnerDirectory.java         read-only learner lookup (interface)
  InMemoryLearnerDirectory.java thread-safe in-memory implementation
  Outcome.java, Result.java     explicit request results (no exceptions for business outcomes)
  Snapshot.java                 immutable, consistent view of offering state
  cli/WaitlistCli.java          minimal command-line front end
src/test/java/com/example/registration/
  WaitlistServiceTest.java      AC1-AC5 grouped with @Nested per criterion, plus model validation and the
                                documented-limitation test for a failing learner directory
  WaitlistConcurrencyTest.java  AC6, start-latch concurrency tests, each repeated 25 times
  Invariants.java               shared invariant assertions
  cli/WaitlistCliTest.java      CLI smoke tests
demo/demo-script.txt            scripted CLI walkthrough
docs/DESIGN.md, docs/AI_USAGE.md
```

## Key assumptions (details in DESIGN.md)

1. **Prerequisite rule:** a learner must have completed *every* course code in the offering's prerequisite set.
   It is checked at enroll time and again when the learner reaches the front of the waitlist.
2. **Ineligible at enroll:** rejected with `REJECTED_PREREQUISITE`; never added to the waitlist.
3. **Ineligible at the front of the waitlist** (prerequisite revoked while waiting): **skip and remove**.
   The learner is removed, reported in `Result.skipped()`, and promotion continues with the next learner.
4. **Duplicates:** a repeat enroll returns `ALREADY_ENROLLED` / `ALREADY_WAITLISTED` and changes nothing. Membership
   is checked first, so this holds even if the learner has since lost the prerequisite or their record is missing.
5. **Drop:** an enrolled learner frees a seat and triggers promotion; a waitlisted learner is withdrawn
   (`WITHDRAWN_FROM_WAITLIST`); anyone else gets `NOT_ENROLLED`; a blank or unknown id gets `INVALID_REQUEST`.
6. **Promotion is automatic:** the promoted learner is enrolled immediately (no offer/accept window).

## Acceptance criteria traceability

| AC | What it requires | Tests |
|----|------------------|-------|
| 1 | Enroll when capacity remains and prerequisite met | `WaitlistServiceTest.AvailableCapacity.*` |
| 2 | Full → eligible learner waitlisted once; duplicates create no records | `WaitlistServiceTest.FullCapacityAndDuplicates.*`, `WaitlistConcurrencyTest.concurrentDuplicateEnrollsCreateOneRecord`, `WaitlistConcurrencyTest.concurrentEnrollAndDropOfSameLearnerEndConsistently` |
| 3 | Drop opens a seat and promotes the earliest eligible learner | `WaitlistServiceTest.DropAndFifoPromotion.*` |
| 4 | Ineligible learner never enrolled or promoted; skip policy applied consistently | `WaitlistServiceTest.PrerequisitesAndIneligibility.*`, `WaitlistConcurrencyTest.concurrentDropsSkipIneligibleLearnersInOrder` |
| 5 | Invalid requests and duplicate drops give clear results, state unchanged | `WaitlistServiceTest.InvalidAndRepeatedRequests.*` (each also checks the invariants afterwards), `WaitlistConcurrencyTest.concurrentDropsOfEnrolledAndWaitingLearnerLeaveNobody` |
| 6 | Tests for capacity, full, duplicates, FIFO, prerequisite failure, invalid/repeated drops; concurrency | All of the above, plus `WaitlistConcurrencyTest.*` (8 tests × 25 repeats), including `snapshotsTakenDuringConcurrentWritesAlwaysSatisfyInvariants` |
| 7 | AI use recorded with decisions and verification | [`docs/AI_USAGE.md`](docs/AI_USAGE.md) |

## Limitations and follow-up risks

- **In-memory only.** All state is lost on restart, and there is no audit history of who was promoted or skipped.
- **Single-process locking.** The `ReentrantLock` only protects one JVM. Running several instances would need
  database-level control: a row lock on the offering (`SELECT ... FOR UPDATE`) or an optimistic version column
  with retry, plus a unique constraint on (offering, learner).
- **Coarse lock.** All requests for the offering are serialised. That is correct and simple for one offering,
  but would become a hotspot during a registration-opening spike.
- **Learner lookups run under the lock.** That is fine for the in-memory directory. A slow remote directory would
  hold the lock for the length of the call.
- **A learner directory that throws is not handled.** The in-memory directory cannot fail. A directory that throws
  during promotion (for example a remote store timing out) would leave that drop half-applied: the dropped learner
  and the promotion candidate are already removed, and the caller gets an exception. A real store would need the
  lookups done before any change, or a transaction that rolls back. The test
  `throwingDirectoryDuringPromotionLeavesTheDropHalfApplied` documents this behaviour.
- **Skipped learners are not notified.** They appear only in the `Result` of the drop that skipped them.
- **Not in scope:** waitlist size limit, offer/accept window for promoted learners, capacity changes,
  re-checking prerequisites for learners who are already enrolled, authentication of the caller.
- **Concurrency tests are probabilistic.** They show races are present but cannot prove they are absent. In the
  latest mutation check with the lock removed, 7 of the 8 concurrency tests failed at least once in 25 runs, but
  some only rarely (overbooking and repeated drops 1 in 25), and the enroll-and-drop-of-the-same-learner test did
  not fail. The repeated-drop test is kept as a duplicate-drop check, not as evidence for the lock
  (see `docs/AI_USAGE.md`).
