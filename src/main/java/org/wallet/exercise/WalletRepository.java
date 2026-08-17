package org.wallet.exercise;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WalletRepository {
    private final JdbcTemplate jdbcTemplate;

    /**
     * Pessimistic lock syntax 'SELECT ... where ID = ? FOR UPDATE'
     * The row is locked until the current transaction ends, serializing access to the same wallet at a database level
     */
    public Wallet getWalletWithPessimisticLock(long walletId) {
        return this.jdbcTemplate.query(
                "SELECT wallet_id, balance_in_cents FROM wallet WHERE wallet_id = ? FOR UPDATE",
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

    public boolean updateWallet(long walletId, long balanceInCents) {
        return this.jdbcTemplate.update(
                "UPDATE wallet SET balance_in_cents = ? WHERE wallet_id = ?",
                balanceInCents, walletId) > 0;
    }
}
