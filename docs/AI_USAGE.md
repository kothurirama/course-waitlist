# AI Prompt and Use Record

**Tool:** Claude (Anthropic, Claude Opus 5.5) in the Claude app. No credentials, secrets, employer data or
personal data were included in any prompt. The material shared was the assessment PDF, the review comments,
and the project folder, which the candidate gave Claude access to.

**About the candidate entries:** every decision recorded here is the candidate's own. The candidate chose each option
in the chat; Claude then drafted the wording of these entries from those choices. The accepted changes were then
made in prompts 5 and 6. At the candidate's request, Claude also filled the remaining factual entries (dates and
test results) from the session. Where a fact was not available, the entry says so rather than guessing.

## Summary of what AI contributed

| Area | AI contribution | Candidate contribution |
|------|-----------------|------------------------|
| Task breakdown and assumptions | Proposed the assumptions, skip-and-remove policy, code shape, test order (prompt 1) | Reviewed the assumptions and, after the independent code review, kept skip-and-remove (reasoning in DESIGN §4) |
| Production code | Generated all classes in `src/main` (prompt 2); made the accepted finding 2 change (prompt 5) | Had the code independently reviewed (prompt 3) and decided on every finding. Changed: finding 2, so `enroll` now checks membership before the directory lookup. The change is proven by a test that failed before it. Kept the single-lock design. Questioned how the lock orders simultaneous requests and how it behaves across several servers: it serialises one JVM only, which is a documented limitation |
| Tests | Generated all 37 tests, including concurrency tests (prompt 2); wrote the 9 tests for the accepted findings (prompts 5 and 6) | Added 9 tests (findings 2, 6, 8, 9, 10 ×2, 11, 12, 13) and invariant-helper calls for finding 5: 46 tests now, 8 of them concurrency tests repeated 25 times. Kept the repeated-drop test as a duplicate-drop check, but no longer cite it as evidence for the lock. Rejected finding 7 (already covered) |
| Docs | Drafted README, DESIGN and this record (prompt 2); made the accepted doc corrections and recorded the candidate's decisions (prompt 5) | Decided to correct two claims that are stronger than the code: DESIGN §3 on half-updated state (finding 1) and DESIGN §5 on what the invariant helper checks (finding 4), and to add a README limitation for a failing learner directory. Done: DESIGN §3, §5, §6 and §8 and the README assumptions, traceability table and limitations are updated |
| Verification | Compiled and ran the tests and mutation checks in its own sandbox (see below) | Before the review changes: ran `mvn package` locally (Windows 11, JDK 25.0.4 Microsoft, 3 Dec 2026 12:38 IST). Every test set passed: 133 test executions, counting each of the 4 concurrency tests' 25 repeats, with 0 failures and 0 errors (Surefire reports). After the review changes: ran `mvn test` locally (same machine and JDK, 3 Dec 2026 18:37 IST): `Tests run: 237, Failures: 0, Errors: 0, Skipped: 0`. That is 45 tests, counting each of the 8 concurrency tests' 25 repeats (Surefire reports). After the finding 6 test was added (prompt 6): reran `mvn test` (3 Dec 2026 19:29 IST): `Tests run: 238, Failures: 0, Errors: 0, Skipped: 0` |
| Code review | A fresh Claude Code session reviewed the code and tests (13 findings, prompt 3); a follow-up review prioritised them (prompt 4); Claude in the chat suggested a triage | Ran the review prompt myself in a fresh Claude Code session and obtained a follow-up review. Accepted 12 findings (finding 1 as a documentation fix, finding 3 as a documented limitation, finding 6 as a limitation test) and rejected 1 (finding 7). All accepted changes are made and tested (prompts 5 and 6). Details in the prompt 3 table |

---

## Prompt 1: Task breakdown and planning

**Prompt (verbatim):**

> [attached: Course-Registration-AI-Assisted-Assessment_2.pdf] Guide me to finish this assigment

**AI response (summary):**

- Stated the assumptions to write down before coding: prerequisite = all listed courses completed; an ineligible
  learner is rejected at enroll and never waitlisted; for an ineligible learner at the front of the queue it
  recommended **skip-and-remove** over skip-and-retain; duplicates return `ALREADY_ENROLLED`/`ALREADY_WAITLISTED`;
  dropping a waitlisted learner withdraws them; invalid input returns `INVALID_REQUEST`; results instead of exceptions.
- Proposed the code shape (one service, `LinkedHashSet`s, a single `ReentrantLock`, immutable snapshot) and
  promotion pseudocode.
- Proposed 11 test-first steps ending with a 100-thread concurrency test.
- Suggested keeping this record as the work progressed. It flagged that the obvious AI suggestion of
  `ConcurrentHashMap` plus `ConcurrentLinkedQueue` should be rejected, because two individually thread-safe
  collections do not make check-then-act atomic.
- Suggested proving the concurrency test works by removing the lock and showing the test fails.

**Decision:** Accepted the assumptions as proposed. Kept **skip-and-remove** after reviewing it against
skip-and-retain: removing an ineligible learner avoids re-checking the same learner on every promotion, and keeps
invariant 5 (no free seat while learners wait) simple. The cost, that a learner who regains the prerequisite loses
their place, is accepted and tested.

**Informed:** the assumptions in `README.md` and `DESIGN.md` §4, the test structure, the locking approach.

---

## Prompt 2: Implementation, tests and docs

**Prompt (verbatim):**

> generate the complete source code.. in working conditions

**AI response (summary):** A complete Maven project (Java 21, JUnit 5):

- `src/main`: `WaitlistService`, `CourseOffering`, `Learner`, `LearnerDirectory`, `InMemoryLearnerDirectory`,
  `Outcome`, `Result`, `Snapshot`, `cli/WaitlistCli`
- `src/test`: `WaitlistServiceTest` (AC1–AC5, 30 tests), `WaitlistConcurrencyTest` (4 tests × 25 repeats),
  `WaitlistCliTest` (3 tests), `Invariants` helper
- `demo/demo-script.txt`, `README.md`, `docs/DESIGN.md`, and a draft of this file

**Design decisions the AI made inside the generated code (for the candidate to review):**

| # | Decision | Alternative the AI rejected, and why | Candidate decision |
|---|----------|--------------------------------------|--------------------|
| D1 | Skip-and-remove for a learner who is ineligible at the front of the queue | Skip-and-retain: re-checks the same learner on every promotion and keeps unpromotable learners queued | Accept: chosen after the code review; reasoning in DESIGN §4 |
| D2 | One `ReentrantLock` around every operation and snapshot | Concurrent collections only: not atomic across two collections | Accept: kept after asking how the lock orders simultaneous requests and how it behaves across several servers. It serialises one JVM only; that is a documented limitation (finding 3, DESIGN §7) |
| D3 | Return `Result`/`Outcome` for business cases; throw only for programming errors | Exceptions for duplicates and invalid ids: easier to mishandle, and AC5 asks for "clear results" | Accept: AC5 asks for clear results, and business outcomes returned as values are easier for callers to handle than exceptions |
| D4 | Drop of a waitlisted learner = withdraw from the waitlist | Return `NOT_ENROLLED`: leaves no way to leave the waitlist | Accept: gives a waitlisted learner a way to leave the queue |
| D5 | Unknown learner → `INVALID_REQUEST`; known but not enrolled → `NOT_ENROLLED` | A single `NOT_ENROLLED` for both: hides typos in ids | Accept: keeps typos in learner ids visible instead of hiding them as NOT_ENROLLED |
| D6 | `enroll` also requires an empty waitlist before giving a seat (defence in depth) | Capacity check only: relies entirely on invariant 5 | Accept: defence in depth, so a newcomer can never take a seat ahead of someone waiting |
| D7 | Promoted learners are enrolled immediately | Offer/accept window: out of scope | Accept: the assignment asks to promote the earliest eligible learner, and an offer-and-accept window is out of scope. First answered Reject, then changed to Accept after weighing the scope (prompt 6) |

### Verification performed by the AI (in its own sandbox)

Maven Central could not be reached from the AI's sandbox, so `mvn test` could not run there. Instead:

1. All main and test sources were compiled with `javac --release 21 -Xlint:all`. No errors and no warnings.
2. The tests were run with a small stand-in for the JUnit 5 API: the same method signatures for `@Test`,
   `@RepeatedTest`, `@BeforeEach`, `@Nested` and `Assertions`, plus a reflection-based runner. The stand-in lived
   outside this project and is not submitted. Result, repeated 4 times:

   ```text
   Tests run: 37, Passed: 37, Failed: 0
   ```

   (The 4 concurrency tests each ran 25 times inside every run.)
3. **Mutation checks**: the code was broken on purpose to confirm the tests detect it:

   | Mutation | Result | What caught it |
   |----------|--------|----------------|
   | Removed `lock.lock()` / `lock.unlock()` | 3 of 37 failed | FIFO-under-race test failed in 11/25 runs (`[W1, W2, W3, W4, W6, W5]` instead of `[W1..W5]`); duplicate-enroll test in 7/25 (`2` enrolled instead of `1`); overbooking test in 2/25 (`89` waitlisted instead of `90`) |
   | `waitlist.removeFirst()` → `removeLast()` (LIFO) | 10 of 37 failed | 3 AC3 promotion-order tests, 4 AC4 tests, the AC5 repeated-drop test, 2 concurrency tests |
   | Promotion ignores eligibility (`isEligible` check removed) | 4 of 37 failed | The 4 AC4 skip-and-remove tests |

   **Gap found:** with the lock removed, `concurrentRepeatedDropsPromoteExactlyOnce` still passed in all 25 runs,
   and the overbooking test caught the race in only 2 of 25 runs. Concurrency tests are probabilistic; this is
   listed under limitations in the README.
4. The CLI demo script was run end to end. The output matches the abridged transcript in `README.md`.

**Candidate decision on prompt 2:** Accepted the generated structure (single service, one lock, results instead of
exceptions). After the independent review in prompt 3, decided to edit: finding 2 in `WaitlistService.enroll`,
the DESIGN §3 and §5 wording, and the test suite (new tests for findings 8–13 and more invariant-helper calls). Kept
the repeated-drop concurrency test but no longer cite it as evidence for the lock. These edits were made in prompt 5.

---

## Prompt 3: Independent code review (fresh Claude Code session)

**Tool:** Claude Code, started in a new session in the project folder, so the reviewer had not seen the code being
written. Run by the candidate, Rama Koteswararao Kothuri, on 3 Dec 2026; the findings were shared with Claude in
the chat at 13:35 IST. The Claude Code version was not recorded. 

**Prompt (verbatim):**

> Review WaitlistService.java and its tests against the invariants in docs/DESIGN.md §5. List concrete bugs, race
> conditions or missing test cases, each with a line number and a scenario that would fail. Do not rewrite the code.

**AI response (summary):** 13 findings. The reviewer stated that it changed no code, and that the rest of the
logic matches DESIGN §5–6: the capacity check, duplicate handling, FIFO promotion, the skip-and-remove loop and the
single lock.

- **Code (3):**
  - **1:** a half-applied drop if a directory lookup throws during promotion. The dropped learner and the
    candidate are already removed, and nothing rolls back. DESIGN §3 says state cannot be left half-updated.
  - **2:** `enroll` looks up the directory before checking membership, while `drop` checks membership first.
  - **3:** directory calls happen while the lock is held.
- **Invariant helper (2):**
  - **4:** invariant 4 (join order) is never checked by the helper.
  - **5:** the helper is not called after every operation.
- **Missing tests (8):**
  - **6:** no test for the exception path in finding 1.
  - **7:** waitlist order is not checked in the large concurrency test.
  - **8:** snapshots are not read during concurrent writes.
  - **9:** skipping ineligible learners is not tested under contention.
  - **10:** no race between two operations on the same waiting learner.
  - **11:** no test of enroll after losing eligibility.
  - **12:** no test of a learner removed from the directory while waiting.
  - **13:** no test of a drop when seats are already open.

**Checking the citations:** every cited line number was compared with the source in the chat session with Claude,
and all of them matched. The candidate did not re-check the line numbers separately. Instead, each accepted
finding was confirmed by a test or a documentation change (see the verification column below).

**Follow-up AI use (triage):** the candidate gave the 13 findings to Claude in the chat and asked for help assessing
them. Claude's suggestions are listed below so that its contribution is visible separately from the candidate's
decisions. Claude also pointed out that none of the findings shows the in-memory build giving a wrong capacity, a
duplicate or a FIFO result.

| # | Finding | Claude (chat) suggested | Candidate decision (Accept / Edit / Reject) | Why | How verified |
|---|---------|-------------------------|---------------------------------------------|-----|--------------|
| 1 | Half-applied drop when a directory lookup throws | Borderline: make a small fix (look up before mutating) or correct the DESIGN §3 claim; do not build remote-store handling | Accept (documentation fix) | This cannot happen with the in-memory store, and building failure handling for a remote store is outside the scoped workflow. The DESIGN §3 claim is stronger than the code, so soften it and add a README limitation | DESIGN §3 reworded and a README limitation added (prompt 5) |
| 2 | `enroll` checks the directory before membership | Fix: move the membership checks above the lookup | Accept | enroll and drop should agree about the same learner; a small, in-scope change | Test `duplicateEnrollIsRecognisedEvenWhenLearnerRecordIsMissing` failed before the change (`INVALID_REQUEST` instead of `ALREADY_ENROLLED`) and passes after it; putting the lookup back first makes it fail again (prompt 5) |
| 3 | Directory calls under the lock | Keep as a documented limitation (already in the README); outside the scoped workflow | Accept (documented limitation, no code change) | A real risk only with a slow remote directory, which is outside the scoped workflow. Already listed in the README limitations | README limitations section |
| 4 | Helper skips invariant 4 | Reword DESIGN: order is checked by explicit list assertions, which a snapshot alone cannot prove | Accept | DESIGN claims the helper checks all five invariants, but it cannot check join order from a snapshot | DESIGN §5 reworded (prompt 5) |
| 5 | Helper not called after every operation | Add `assertInvariants` calls to the tests the reviewer listed | Accept | Calling the helper after more operations is a cheap way to catch regressions | Helper calls added to the withdraw, drop-from-the-middle and two concurrency tests, and an `@AfterEach` check after every AC5 test (prompt 5) |
| 6 | No test for the finding-1 exception path | Add it with finding 1, written first so it fails before the fix | Accept: keep as a limitation test | Documents the known half-applied drop, so a future fix is noticed: the test fails once the drop becomes failure-safe | `throwingDirectoryDuringPromotionLeavesTheDropHalfApplied` passes against the current code (prompt 6) |
| 7 | Waitlist order not checked in the large concurrency test | Optional: FIFO under contention is already covered by `concurrentDropsAndNewEnrollsPreserveFifoPromotion` | Reject | FIFO under contention is already covered by `concurrentDropsAndNewEnrollsPreserveFifoPromotion`, which failed in 11 of 25 runs with the lock removed. Reading positions from message text would be brittle | Existing test and mutation result (prompt 2 verification) |
| 8 | No snapshot reads during concurrent writes | Add the test | Accept | Real gap: DESIGN §7 claims readers never see a half-applied change, but no test shows it | `snapshotsTakenDuringConcurrentWritesAlwaysSatisfyInvariants` passes; it failed in 12 of 25 runs with the lock removed |
| 9 | Skipping not tested under contention | Reasonable to reject: the skip loop runs entirely inside the lock | Accept | Real gap in concurrency coverage, and the test is cheap | `concurrentDropsSkipIneligibleLearnersInOrder` passes; it failed 25 of 25 runs when promotion ignored eligibility, and 7 of 25 with the lock removed |
| 10 | No race between two operations on the same waiting learner | Add the test | Accept | Real gap: both valid orderings of two operations on the same waiting learner should be tested | `concurrentDropsOfEnrolledAndWaitingLearnerLeaveNobody` passes and failed 4 of 25 runs with the lock removed. `concurrentEnrollAndDropOfSameLearnerEndConsistently` passes but did not catch the missing lock: two threads rarely collide |
| 11 | No test of enroll after losing eligibility | Add the test | Accept | Pins down which check wins when an enrolled or waiting learner loses the prerequisite | `enrollAfterLosingPrerequisiteReportsTheExistingPlace` passes, and fails when eligibility is checked before membership |
| 12 | No test of a learner removed from the directory while waiting | Add the test, reusing the stub from finding 6 | Accept | The fallback to 'not eligible' is otherwise untested | `learnerRemovedFromDirectoryWhileWaitingIsSkipped` passes, and fails when a missing learner counts as eligible |
| 13 | No test of a drop when seats are already open | Add the test | Accept | Only capacity 1 is tested for a drop with no promotion | `dropWhenSeatsAreAlreadyOpenPromotesNobody` passes |

---

## Prompt 4: Follow-up review of priorities and the AI record

**Tool and prompt:** Claude Code with a Claude Opus model (candidate's entry). The exact prompt is not recorded
here. The comments were received on 3 Dec 2026 and pasted into the chat at 15:31 IST.

**AI response (summary):**

- **Still worth acting on:**
  - **Half-applied drop (finding 1).** AC5 requires that requests never corrupt state, and the design doc's claim is
    stronger than the code. The minimum fix is to soften the claim and add a README limitation. The alternative is
    to check eligibility before removing the candidate, plus one test with a throwing stub directory.
  - **Invariant 4.** The helper does not check join order, although the design doc says it checks all five
    invariants. Correct the sentence or add order checks.
  - **The repeated-drop concurrency test catches nothing.** It passed all 25 runs with the lock removed. The
    reviewer suggested concurrent drops of *different* enrolled learners that each promote someone.
  - **The enroll-after-losing-eligibility test (finding 11)** pins down which check wins when an enrolled or waiting
    learner loses the prerequisite.
- **AC7 gaps:** this record still had placeholders, including the prompt 2 decision and the whole independent-review
  section. The reviewer said to record this review as a prompt, mark each finding accepted or rejected with a reason
  and verification, and noted that rejecting out-of-scope findings with a stated reason also counts as evidence of
  review.

| Point | Claude (chat) note | Candidate decision (Accept / Edit / Reject) | Why | How verified |
|-------|--------------------|---------------------------------------------|-----|--------------|
| Half-applied drop: soften the claim, or fix and test | Either option is valid; record which you chose and why | Accept: soften the claim | Cannot happen with the in-memory store; the doc claim is what is wrong | DESIGN §3 reworded and README limitation added (prompt 5) |
| Invariant 4: correct the sentence or add order checks | Correcting the sentence matches what the tests actually do | Accept: correct the sentence | Join order is checked by explicit list assertions in the tests, not by the helper | DESIGN §5 reworded (prompt 5) |
| Replace the repeated-drop test with concurrent drops of different enrolled learners | That test already exists: `concurrentDropsAndNewEnrollsPreserveFifoPromotion` does this and caught the missing lock in 11 of 25 runs. The real choice is to keep the repeated-drop test as a duplicate-drop check without citing it as lock evidence, or to delete it | Edit | The suggested replacement already exists (`concurrentDropsAndNewEnrollsPreserveFifoPromotion`). Keep the repeated-drop test as a duplicate-drop check and stop citing it as evidence for the lock | The test now has a comment saying it is not evidence for the lock, and the README limitations are updated. In the latest lock-removal run it failed only 1 of 25 times (prompt 5) |
| Add the enroll-after-losing-eligibility test | Same as finding 11 | Accept | Same as finding 11 | See finding 11 |
| Fill in this record | This entry and prompt 3 are the start; the decisions are yours | Accept | This update records the decisions; verification is filled in as each change is made | This file |

---

## Prompt 5: Recording the decisions and making the accepted changes

**Prompts (verbatim):**

> fill the Candidate contribution sections as well

Claude asked the candidate four multiple-choice questions and recorded the answers in this file:
- **Policy:** keep skip-and-remove.
- **Finding 1:** soften the claim in the docs.
- **Repeated-drop test:** keep it, but stop citing it as evidence for the lock.
- **Rejections:** reject finding 7 only.

> project is located at this location E:\...\course-waitlist _[path shortened for this record]_
>
> update in that location

**AI response (summary):** the candidate approved access to the project folder, and Claude made the accepted changes there.

- **Code:**
  - `WaitlistService.enroll` now checks membership before the directory lookup (finding 2).
  - `InMemoryLearnerDirectory.remove` was added so tests can simulate a missing learner record (findings 2 and 12).
- **Tests:** 37 → 45.
  - `duplicateEnrollIsRecognisedEvenWhenLearnerRecordIsMissing` (finding 2)
  - `enrollAfterLosingPrerequisiteReportsTheExistingPlace` (finding 11)
  - `learnerRemovedFromDirectoryWhileWaitingIsSkipped` (finding 12)
  - `dropWhenSeatsAreAlreadyOpenPromotesNobody` (finding 13)
  - Four concurrency tests: findings 8, 9 and 10 (two tests)
  - More invariant-helper calls, plus an `@AfterEach` check for the AC5 group (finding 5)
  - A comment on the repeated-drop test saying what it does and does not prove
- **Docs:**
  - DESIGN §3 (finding 1), §5 (finding 4), §6 (the new check order) and §8 (tests and mutation checks).
  - README: the duplicate assumption, the traceability table, a new limitation for a directory that throws, and
    updated concurrency-test results.
- **This record:** the rows that were marked pending are completed.
- **Not changed:**
  - Finding 6 is still awaiting the candidate's decision.
  - Finding 7 was rejected.
  - Finding 3 is a documented limitation only.

**Verification performed by Claude (sandbox):** Maven Central is still unreachable from Claude's sandbox, so it used
`javac` with the same JUnit 5 stand-in as in prompt 2, extended with `@AfterEach`.

1. **Test-first for finding 2.** The new test failed before the change (`expected ALREADY_ENROLLED but was
   INVALID_REQUEST`) and passed after it.
2. **Full suite.** `Tests run: 45, Passed: 45, Failed: 0`, in 3 consecutive runs. The 8 concurrency tests ran 25
   times each in every run.
3. **Mutation checks on the new tests:**

   | Mutation | Result | What caught it |
   |----------|--------|----------------|
   | Eligibility checked before membership in `enroll` | 2 of 45 failed | Finding 11 and finding 2 tests |
   | A learner missing from the directory counts as eligible at promotion | 1 of 45 failed | Finding 12 test |
   | Promotion ignores eligibility | 5 of 45 failed | 4 AC4 tests, plus the finding 9 concurrency test (25 of 25 runs) |
   | Lock removed | 7 of 45 failed | 7 of the 8 concurrency tests failed at least once in 25 runs: FIFO race 10, duplicate enroll 14, snapshots during writes 12, skip under contention 7, drops on the same waiting learner 4, overbooking 1, repeated drops 1. The enroll-and-drop-of-the-same-learner test did not fail |

**Candidate decision on prompt 5:** Accepted. Verified by running `mvn test` locally on the updated code at 18:37 IST
(`Tests run: 237, Failures: 0, Errors: 0, Skipped: 0`).

---

## Prompt 6: Finding 6 and the remaining design decisions

**Prompt (verbatim):**

> yes

This was the candidate's reply to Claude's offer to ask the remaining decisions as multiple-choice questions and write
up the answers. The answers were:
- **Finding 6:** keep it as a limitation test.
- **D3–D6:** not answered at first.
- **D7:** answered "Reject" at first.

Claude then pointed out that rejecting D7 would mean building an offer-and-accept window outside the assignment's
scope, while the code still promotes instantly. The candidate replied:

> accept

Claude recorded that as accepting D3–D6 and changing D7 to Accept.

**AI response (summary):**
- Claude added `WaitlistServiceTest.DirectoryFailure.throwingDirectoryDuringPromotionLeavesTheDropHalfApplied`. It is
  a characterisation test: a stub directory throws while a drop is promoting, and the test shows the documented
  half-applied state (the seat is free, the candidate is lost, the caller gets the exception). Its comment says it
  documents a limitation, not the behaviour we want, and must be rewritten if the drop is made failure-safe.
- Claude added a pointer to the test in the README limitations.
- Claude wrote the candidate's 18:37 `mvn test` result into the verification row.

**Verification performed by Claude (sandbox):** `Tests run: 46, Passed: 46, Failed: 0` with the same JUnit 5 stand-in.
The new test passes against the current code. That is expected: it describes the existing limitation.

**Candidate decision on prompt 6:** Accepted. Verified by running `mvn test` locally at 19:29 IST
(`Tests run: 238, Failures: 0, Errors: 0, Skipped: 0`).

---

## Candidate's independent review and verification

Evidence of the candidate's own review and verification:

| # | What was reviewed or changed | Why | How verified |
|---|------------------------------|-----|--------------|
| R1 | Questioned how the lock decides which of several simultaneous requests goes first, and what happens when the service runs on several servers | To confirm the concurrency claims in DESIGN §7 | Worked through it with Claude in the chat. Any order of acquiring the lock gives a valid state, and FIFO is defined as lock-acquisition order. The in-JVM lock does not protect state across servers; that is already a README limitation and a DESIGN §7 note. No change |
| R2 | Decided on every finding from the independent review (prompts 3 and 4) | To act only on what is in the scoped workflow, and record a reason for each rejection | See the prompt 3 and 4 tables. Every accepted change is made and verified (prompt 5) |
| R3 | Built and tested the delivered project locally before the review changes | To confirm the code runs with real JUnit 5, not only in Claude's sandbox | `mvn package` on Windows 11, JDK 25.0.4 (Microsoft), 3 Dec 2026 12:38 IST: 133 test executions, 0 failures, 0 errors (Surefire reports in `target/surefire-reports`). After all review changes: `mvn test` at 19:29 IST gave `Tests run: 238, Failures: 0, Errors: 0, Skipped: 0` |
