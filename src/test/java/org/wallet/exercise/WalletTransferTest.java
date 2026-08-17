package org.wallet.exercise;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class WalletTransferTest extends PostgresTransactionsTestBase {

    @Autowired
    private WalletService walletService;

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
}
