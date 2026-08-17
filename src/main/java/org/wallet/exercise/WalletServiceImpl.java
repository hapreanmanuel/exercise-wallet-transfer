package org.wallet.exercise;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WalletServiceImpl implements WalletService {

    private final WalletRepository walletRepository;

    @Override
    @Transactional
    public boolean transfer(long sourceWalletId, long targetWalletId, long balanceInCents) {
        if (balanceInCents <= 0) {
            // we can refactor to throw specific exceptions
            return false;
        }

        if (sourceWalletId == targetWalletId) {
            return false;
        }

        // Guarantee lock order by sorting IDs
        final List<Long> walletIds = Stream.of(sourceWalletId, targetWalletId).sorted().toList();
        final Map<Long, Wallet> walletMap = new HashMap<>();
        walletMap.put(walletIds.get(0), walletRepository.getWalletWithPessimisticLock(walletIds.get(0)));
        walletMap.put(walletIds.get(1), walletRepository.getWalletWithPessimisticLock(walletIds.get(1)));

        final Wallet source = walletMap.get(sourceWalletId);
        final Wallet target = walletMap.get(targetWalletId);

        if (source == null || target == null) {
            return false;
        }
        if (source.getBalanceInCents() < balanceInCents) {
            return false;
        }

        // Update operations - atomicity guaranteed by springframework @Transactional
        final boolean sourceSuccess = walletRepository.updateWallet(sourceWalletId, source.getBalanceInCents() - balanceInCents);
        final boolean targetSuccess = walletRepository.updateWallet(targetWalletId, target.getBalanceInCents() + balanceInCents);

        // Should rollback in case one of them returns false?
        return sourceSuccess && targetSuccess;
    }
}
