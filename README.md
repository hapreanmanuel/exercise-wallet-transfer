# Transactional Wallet Transfer

A Java exercise practicing Test Driven Development, Database Transactions and Concurrency Control.

## Setup and stack
- Java 21 (JDK) 
- Maven 3.9+
- Docker running and reachable — Testcontainers starts a real PostgreSQL container per test run. No local PostgreSQL install needed.
- Spring Boot
- Spring JDBC
- PostgreSQL
- JUnit 5
- Testcontainers
- Flyway

**Given:** a `WalletService` interface to implement, a `Wallet` domain model you can extend (add constructors, accessors, immutability, a record, whatever your implementation needs), a minimal database schema containing a wallet ID and balance in cents, and Testcontainers-based test infrastructure with a Flyway migration already wired up.

**Focus:** database transactions, row-level locking, atomicity, isolation, deadlocks, concurrent money operations.

## Objective

Implement `transfer`, moving money from one wallet to another atomically and safely under concurrent access:

```java
boolean transfer(long sourceWalletId, long destinationWalletId, long balanceInCents);
```

- `true` — the transfer committed.
- `false` — the transfer was rejected and nothing changed: insufficient funds, a zero or negative amount, source equals destination, or a wallet ID that doesn't exist.
- Unexpected database/infrastructure failures may propagate as exceptions.

## Practicing This Under Interview Conditions

One can imagine receiving an exercise like this as part of a live/pairing session. If that's how you want to use it, treat it as a timed session and practice verbalizing your thought process as you go — reasoning out loud is its own skill, separate from writing correct code.

If time runs out before the exercise is complete, that's fine — note what's finished and reason through the rest out loud anyway (e.g. "if I had more time, I'd prevent a deadlock here by..." is a reasonable substitute for a completed Deadlocks write-up).

In a timed run, treat the **Self Analysis** headings as a discussion guide and answer them out loud instead of writing prose — the goal is fluency under time pressure, not a polished document.

## Requirements

Each numbered item is both a requirement and (at least) a test that proves it — write the test first, watch it fail, implement the code, repeat. 

Concurrent tests are more complex to write, but they highlight specific behaviors that normal tests can't. When a naive implementation fails, diagnose *why* (race condition, lost update, non-atomic read-then-write) before reaching for a fix.

Each test creates its own wallets and cleans up after itself — no test may depend on state left by another.

1. Smoke test: the `wallet` table exists, migrations ran. (provided)
2. Successful transfer: sufficient funds → committed; source debited and destination credited by exactly the amount.
3. Insufficient funds: rejected (`false`); neither wallet changes.
4. Zero amount: rejected; neither wallet changes.
5. Negative amount: rejected; neither wallet changes.
6. Same wallet: source equals destination → rejected; neither wallet changes.
7. Nonexistent wallet: source or destination ID does not exist → rejected; neither wallet changes.
8. Atomic rollback: debit and credit run in one transaction. `balance_in_cents >= 0` won't trigger — your insufficient-funds check already blocks a bad debit. Add an upper-bound constraint instead: source affords the transfer, destination + amount exceeds the cap → credit fails after debit applies. No mocking — force a real database-level failure. Both wallets unchanged, for any exception, not just this one.
9. Same-source concurrency: 100 concurrent `transfer(source, dest, 15)` calls, source=1000, dest=0 → 66 succeed, 34 rejected; final source=10, dest=990. Source never negative mid-run. A wrong implementation fails this visibly.
10. Opposite-direction concurrency: 50× `transfer(A,B,10)` + 50× `transfer(B,A,10)` concurrently, A=B=1000 → all 100 succeed; final A=B=1000, total=2000; No deadlock within timeout. A wrong implementation deadlocks here.

Must not:

- Use a JVM-level lock (`synchronized`, `ReentrantLock`, or similar) to protect database state. 
- Introduce distributed locking infrastructure. (out of scope for this exercise)
- Use an in-memory representation as the source of truth — PostgreSQL is the source of truth.

## Self Analysis

Document the following decisions in writing in the ANALYSIS.md file, in your own words.

### Transaction Atomicity

Explain why debit and credit must occur inside the same database transaction and what could go wrong if this is not the case

### Isolation

Explain which transaction isolation guarantees are relevant to the problem. Explain why the selected isolation level and locking strategy provide the required behavior.

### Locking Strategy

Compare optimistic and pessimistic locking. Explain which strategy was selected and why. Explain how the implementation obtains the required locks.

### Deadlocks

Explain how concurrent transfers can deadlock. Explain how the implementation prevents deadlocks.

### Java Locks vs Database Locks

Explain why `synchronized` or `ReentrantLock` is insufficient when multiple application instances access the same database.
