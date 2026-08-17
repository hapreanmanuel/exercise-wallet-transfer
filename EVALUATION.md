# Test Notes

## 1–7: Validation and Basic Transfer

Layout and expected outcome for these are already exact in the README's numbered list — only pitfalls are worth adding here.

| # | Test | Pitfall |
|---|------|---------|
| 2 | Successful transfer | Asserting only the boolean return value, not the actual post-transfer balances — a service that always returns `true` without doing anything would still pass a return-value-only check. |
| 3 | Insufficient funds | Off-by-one at the boundary: a transfer for *exactly* the current balance should succeed, not reject — testing only comfortably-insufficient amounts can hide a `<` vs `<=` bug. |
| 4 | Zero amount | Should reject before touching the database at all — a version that fetches/locks wallets first and only rejects afterward still passes but does unnecessary work (and locking) on every invalid call. |
| 5 | Negative amount | Same as zero — validate up front. |
| 6 | Same wallet | Must reject regardless of balance or amount — a version that only "works" because the debit and credit cancel out mathematically (rather than an explicit `source == target` check) looks correct here and misbehaves elsewhere. |
| 7 | Nonexistent wallet | Two independent scenarios — missing source, missing destination. Testing only one and assuming symmetry is a common gap. |

## 8. Atomic Rollback

**Layout:** a source wallet with enough balance, a destination wallet already near the upper-bound constraint, and a transfer that clears the debit's own precondition but pushes the destination over the cap.

**Outcome:** the call throws (a real `DataIntegrityViolationException` from the constraint, not an application-level rejection), and both wallets are byte-for-byte unchanged afterward — including the source, even though its debit was the first statement to run.

**Pitfalls:**
- Mocking the failure instead of forcing a genuine constraint violation proves nothing about the real transaction boundary.
- Asserting only the destination is unchanged and forgetting the source — the source's debit is the one that actually executed and needs the rollback to undo it.
- Catching the exception broadly (`catch (Exception e)`) instead of asserting the specific failure type can hide the test passing for the wrong reason.
- If the debit and credit ever move outside the `@Transactional` boundary, this is the test that catches it — by the source staying debited forever.

## 9. Same-Source Concurrency

**Layout:** one source, one destination, 100 threads all calling `transfer` with the same arguments, released simultaneously via a `CountDownLatch` gate. Starting them in a plain loop instead gives the JVM time to interleave them "nicely" and can mask the race entirely.

**Outcome:** exactly 66 succeed and 34 are rejected (`1000 / 15 = 66` remainder `10`), final balances exactly `10` / `990`, and the source balance never goes negative mid-run.

**Pitfalls:**
- Collecting each thread's `Future` and calling `.get()` on all of them before asserting is required — a bare `pool.shutdown()` returns immediately without waiting for in-flight tasks, so assertions can run against a still-in-progress state and flake or read a partial count.
- The shared success counter needs to be an `AtomicInteger`; a plain `int` incremented from 100 threads is itself a race and will undercount.
- The default HikariCP pool (10 connections) means most of the 100 callers queue for a connection — expected, not a hang. A connection-acquisition timeout set too low makes a correct implementation look broken.
- This is the test a naive (unlocked) implementation fails *visibly* — expect wrong final balances or a source balance that went negative mid-run, not necessarily an exception.

## 10. Opposite-Direction Concurrency

**Layout:** two wallets, 50 threads transferring A→B and 50 transferring B→A, same gate-release pattern as test 9.

**Outcome:** all 100 succeed, both wallets end back at their starting balance, no deadlock inside the test's timeout.

**Pitfalls:**
- The single highest-value thing to double check here: the `@Test` annotation is actually present on this method. It's easy to write a fully correct concurrent test, have it compile cleanly, and have it silently never run at all — a missing annotation produces a green build with zero coverage of the one scenario the whole locking-order design exists to prove.
- Locking source-then-destination (rather than sorting by wallet ID) passes test 9 without issue and deadlocks only here — this is the one test that actually distinguishes "locks acquired in a consistent order" from "locks acquired in argument order."
- A hung deadlock reads very differently from a failed assertion — without a bounded timeout on `Future.get()` or the test framework itself, a real deadlock here doesn't fail the test, it just never finishes.
