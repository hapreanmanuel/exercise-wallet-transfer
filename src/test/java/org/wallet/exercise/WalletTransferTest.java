package org.wallet.exercise;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public class WalletTransferTest extends PostgresTransactionsTestBase {

    private static final long WALLET_A = 123456;
    private static final long WALLET_B = 234567;

    @Autowired
    private WalletService walletService;

    private void cleanupTestWallets() {
        this.jdbcTemplate.update(
                "DELETE FROM wallet WHERE wallet_id = ? OR wallet_id = ?",
                WALLET_A, WALLET_B
        );
    }

    private void insertTestWallet(long walletId, long balanceInCents) {
        this.jdbcTemplate.update(
                "INSERT INTO wallet (wallet_id, balance_in_cents) VALUES (?, ?)",
                walletId, balanceInCents
        );
    }

    private Wallet getWalletFromDatabase(long walletId) {
        return this.jdbcTemplate.query(
                "SELECT wallet_id, balance_in_cents FROM wallet WHERE wallet_id = ?",
                rs -> {
                    if (!rs.next()) {
                        return null; // no wallet found
                    }
                    return new Wallet(
                            rs.getLong("wallet_id"),
                            rs.getLong("balance_in_cents")
                    );
                },
                walletId
        );
    }

    @BeforeEach
    void cleanUp() {
        this.cleanupTestWallets();
    }

    // 1. Smoke test (provided)
    @Test
    void walletTableExists() {
        Integer count = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM information_schema.tables
                        WHERE table_name = 'wallet'
                        """,
                Integer.class
        );

        assertEquals(1, count);
    }

    //2. Successful transfer: sufficient funds → committed; source debited and destination credited by exactly the amount.
    @Test
    void successfulTransfer() {
        // Given
        insertTestWallet(WALLET_A, 2000);
        insertTestWallet(WALLET_B, 500);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_B, 1000);

        // Then - check operation succeeded, check wallet A balance and check wallet B balance
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);
        assertTrue(success);
        assertEquals(1000, walletA.getBalanceInCents());
        assertEquals(1500, walletB.getBalanceInCents());
    }

    //3. Insufficient funds: rejected (`false`); neither wallet changes.
    @Test
    void insufficientFunds() {
        // Given
        insertTestWallet(WALLET_A, 2000);
        insertTestWallet(WALLET_B, 500);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_B, 3000);

        // Then - check operation rejected, check no balance changed
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());
        assertEquals(500, walletB.getBalanceInCents());
    }

    //4. Zero amount: rejected; neither wallet changes.
    @Test
    void zeroAmount() {
        // Given
        insertTestWallet(WALLET_A, 2000);
        insertTestWallet(WALLET_B, 500);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_B, 0);

        // Then - reject operation. This one does not even need to hit the database
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());
        assertEquals(500, walletB.getBalanceInCents());
    }

    //5. Negative amount: rejected; neither wallet changes.
    @Test
    void negativeAmount() {
        // Given
        insertTestWallet(WALLET_A, 2000);
        insertTestWallet(WALLET_B, 500);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_B, -1000);

        // Then - reject operation. This also does not need to hit the database
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());
        assertEquals(500, walletB.getBalanceInCents());
    }

    //6. Same wallet: source equals destination → rejected; neither wallet changes.
    @Test
    void sameWallet() {
        // Given
        insertTestWallet(WALLET_A, 2000);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_A, 1000);

        // Then - reject operation. This also does not need to hit the database
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());
    }

    //7a. Nonexistent wallet: source or destination ID does not exist → rejected; neither wallet changes.
    @Test
    void nonexistentWalletDestination() {
        // Given
        insertTestWallet(WALLET_A, 2000);

        // When
        final boolean success = walletService.transfer(WALLET_A, WALLET_B, 1000);

        // Then - reject operation
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());

    }

    //7b. Nonexistent wallet: source or destination ID does not exist → rejected; neither wallet changes.
    @Test
    void nonexistentWalletSource() {
        // Given
        insertTestWallet(WALLET_A, 2000);

        // When
        final boolean success = walletService.transfer(WALLET_B, WALLET_A, 1000);

        // Then - reject operation
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        assertFalse(success);
        assertEquals(2000, walletA.getBalanceInCents());

    }


    // Setup for tests
    // - concurrency / multi thread setup
    // - force real database-level failures


    // 8. Atomic rollback: debit and credit run in one transaction.
    // `balance_in_cents >= 0` won't trigger — your insufficient-funds check already blocks a bad debit.
    // Add an upper-bound constraint instead: source affords the transfer, destination + amount exceeds the cap → credit fails after debit applies.
    // No mocking.
    // Both wallets unchanged, for any exception, not just this scenario.
    @Test
    void atomicRollback() {
        // Given
        insertTestWallet(WALLET_A, 2000);
        insertTestWallet(WALLET_B, 999999000);

        // When
        try {
            walletService.transfer(WALLET_A, WALLET_B, 2000);
            fail("Expected constraint violation");
        } catch (DataIntegrityViolationException e) {
            // expected — Spring rolls back the @Transactional service method
        }

        // Then
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);

        assertEquals(2000, walletA.getBalanceInCents());
        assertEquals(999999000, walletB.getBalanceInCents());
    }

    //9. Same-source concurrency:
    // 100 concurrent `transfer(source, dest, 15)` calls, source=1000, dest=0
    // → 66 succeed, 34 rejected;
    // → final source=10, dest=990.
    @Test
    void sameSourceConcurrency() {
        // Given
        insertTestWallet(WALLET_A, 1000);
        insertTestWallet(WALLET_B, 0);

        // Concurrent test setup
        final int threadCount = 100;
        final AtomicInteger successCounter = new AtomicInteger(0);
        final CountDownLatch gate = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(threadCount)) {
            final List<Future<?>> tasks = new ArrayList<>();

            IntStream.range(0, threadCount).forEach(i -> tasks.add(pool.submit(() -> {
                        try {
                            // pause execution here
                            gate.await();
                            final boolean result = walletService.transfer(WALLET_A, WALLET_B, 15);
                            if (result) {
                                successCounter.incrementAndGet();
                            }
                        } catch (InterruptedException e) {
                            throw new RuntimeException(e);
                        }
                    })
            ));
            // Trigger processing on all threads
            gate.countDown();
            // Wait for all futures to complete
            tasks.forEach(f -> {
                try {
                    f.get();
                } catch (InterruptedException | ExecutionException e) {
                    throw new RuntimeException(e);
                }
            });

            // thread resources we created get cleaned up here
        }

        // Then
        assertEquals(66, successCounter.get());

        // final 10  and 990 respectively
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);

        assertEquals(10, walletA.getBalanceInCents());
        assertEquals(990, walletB.getBalanceInCents());

    }

    // 10. Opposite-direction concurrency:
    // 50× `transfer(A,B,10)` + 50× `transfer(B,A,10)` concurrently,
    // A=B=1000 → all 100 succeed;
    // final A=B=1000,
    // total=2000;

    @Test
    void oppositeDirectionConcurrency() {
        // Given
        insertTestWallet(WALLET_A, 1000);
        insertTestWallet(WALLET_B, 1000);

        // When
        final List<Future<?>> tasks = new ArrayList<>();
        final CountDownLatch gate = new CountDownLatch(1);
        final AtomicInteger successCounter = new AtomicInteger(0);

        try (ExecutorService pool = Executors.newFixedThreadPool(100)) {
            // Loop 50 times and add 2 tasks on each loop
            IntStream.range(0, 50).forEach(i -> {
                tasks.add(
                        // Wallet A -> Wallet B operation
                        pool.submit(() -> {
                            try {
                                // Sync execution of threads at this point
                                gate.await();
                                final boolean success = walletService.transfer(WALLET_A, WALLET_B, 10);
                                if (success) {
                                    successCounter.incrementAndGet();
                                }
                            } catch (InterruptedException e) {
                                throw new RuntimeException(e);
                            }
                        })
                );
                tasks.add(
                        // Wallet B -> Wallet A operation
                        pool.submit(() -> {
                            try {
                                // Sync execution of threads at this point
                                gate.await();
                                final boolean success = walletService.transfer(WALLET_B, WALLET_A, 10);
                                if (success) {
                                    successCounter.incrementAndGet();
                                }
                            } catch (InterruptedException e) {
                                throw new RuntimeException(e);
                            }
                        })
                );
            });

            // Signal all threads to continue
            gate.countDown();
            // Wait for all tasks to complete
            tasks.forEach(f -> {
                try {
                    f.get();
                } catch (InterruptedException | ExecutionException e) {
                    throw new RuntimeException(e);
                }
            });
            // Auto clean-up resources - thanks try with resources!
        }

        // Then
        assertEquals(100, successCounter.get());
        final Wallet walletA = getWalletFromDatabase(WALLET_A);
        final Wallet walletB = getWalletFromDatabase(WALLET_B);

        assertEquals(1000, walletA.getBalanceInCents());
        assertEquals(1000, walletB.getBalanceInCents());

    }
}
