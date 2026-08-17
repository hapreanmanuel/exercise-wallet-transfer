package org.wallet.exercise;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class Wallet {
    private long walletId;
    private long balanceInCents;
}
