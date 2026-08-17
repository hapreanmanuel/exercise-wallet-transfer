package org.wallet.exercise;

public interface WalletService {

    boolean transfer(long sourceWalletId, long targetWalletId, long balanceInCents);
}
