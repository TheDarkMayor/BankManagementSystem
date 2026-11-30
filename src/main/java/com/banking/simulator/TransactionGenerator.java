package com.banking.simulator;

import com.banking.dto.TransactionRequest;
import com.banking.entity.Account;
import com.banking.enums.AccountStatus;
import com.banking.enums.TransactionType;
import com.banking.repository.AccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Generates deterministic, realistic transaction workloads for load benchmarking.
 *
 * <p>Distribution: 50% TRANSFER, 30% WITHDRAWAL, 20% DEPOSIT, with ~2% duplicate
 * transaction IDs and ~2% nonexistent account IDs injected for edge-case coverage.
 */
@Component
@RequiredArgsConstructor
public class TransactionGenerator {

    private static final long SEED = 42L;
    private static final double DUPLICATE_RATE = 0.02;
    private static final double INVALID_ACCOUNT_RATE = 0.02;
    private static final String CHANNEL = "BENCHMARK";

    private final AccountRepository accountRepository;

    /**
     * Generates {@code count} transactions using all ACTIVE accounts in the database.
     */
    public List<TransactionRequest> generate(int count) {
        List<String> activeIds = accountRepository.findAll().stream()
                .filter(a -> a.getStatus() == AccountStatus.ACTIVE)
                .map(Account::getAccountId)
                .toList();
        return generate(count, activeIds);
    }

    /**
     * Generates {@code count} transactions using the supplied list of active account IDs.
     * Uses a fixed seed so every benchmark configuration receives an identical workload.
     */
    public List<TransactionRequest> generate(int count, List<String> activeAccountIds) {
        if (activeAccountIds == null || activeAccountIds.size() < 2) {
            throw new IllegalStateException(
                    "At least 2 active accounts are required to generate transactions");
        }
        if (count <= 0) {
            return List.of();
        }

        Random random = new Random(SEED);
        List<TransactionRequest> transactions = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            TransactionType type = pickWeightedType(random);
            String txId = new DeterministicUuid(random).toString();
            BigDecimal amount = randomAmount(random, 100, 5000);
            String src = null;
            String dest = null;

            switch (type) {
                case DEPOSIT -> dest = pickRandom(random, activeAccountIds);
                case WITHDRAWAL -> src = pickRandom(random, activeAccountIds);
                case TRANSFER -> {
                    src = pickRandom(random, activeAccountIds);
                    dest = pickRandomExcluding(random, activeAccountIds, src);
                }
            }

            transactions.add(new TransactionRequest(txId, type, src, dest, amount, CHANNEL));
        }

        injectDuplicates(transactions, random, (int) (count * DUPLICATE_RATE));
        injectInvalidAccounts(transactions, random, (int) (count * INVALID_ACCOUNT_RATE));

        Collections.shuffle(transactions, random);
        return transactions;
    }

    private TransactionType pickWeightedType(Random random) {
        int roll = random.nextInt(100);
        if (roll < 50) return TransactionType.TRANSFER;
        if (roll < 80) return TransactionType.WITHDRAWAL;
        return TransactionType.DEPOSIT;
    }

    private BigDecimal randomAmount(Random random, int min, int max) {
        int amount = min + random.nextInt(max - min + 1);
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.HALF_UP);
    }

    private String pickRandom(Random random, List<String> ids) {
        return ids.get(random.nextInt(ids.size()));
    }

    private String pickRandomExcluding(Random random, List<String> ids, String exclude) {
        String picked;
        do {
            picked = pickRandom(random, ids);
        } while (picked.equals(exclude));
        return picked;
    }

    private void injectDuplicates(List<TransactionRequest> transactions, Random random, int dupCount) {
        if (transactions.size() < 2 || dupCount <= 0) return;

        for (int i = 0; i < dupCount; i++) {
            int sourceIdx = random.nextInt(transactions.size() / 2);
            int targetIdx = (transactions.size() / 2) + random.nextInt(transactions.size() - transactions.size() / 2);
            TransactionRequest target = transactions.get(targetIdx);
            String duplicateTxId = transactions.get(sourceIdx).transactionId();

            transactions.set(targetIdx, new TransactionRequest(
                    duplicateTxId,
                    target.type(),
                    target.sourceAccountId(),
                    target.destinationAccountId(),
                    target.amount(),
                    target.channel()
            ));
        }
    }

    private void injectInvalidAccounts(List<TransactionRequest> transactions, Random random, int invalidCount) {
        if (transactions.isEmpty() || invalidCount <= 0) return;

        for (int i = 0; i < invalidCount; i++) {
            int idx = random.nextInt(transactions.size());
            TransactionRequest orig = transactions.get(idx);
            String badAccount = "INVALID-ACC-" + (i + 1);

            String src = orig.type() == TransactionType.DEPOSIT ? null : badAccount;
            String dest = orig.type() == TransactionType.DEPOSIT ? badAccount : orig.destinationAccountId();

            transactions.set(idx, new TransactionRequest(
                    orig.transactionId(),
                    orig.type(),
                    src,
                    dest,
                    orig.amount(),
                    orig.channel()
            ));
        }
    }

    private static final class DeterministicUuid {
        private final UUID uuid;

        DeterministicUuid(Random random) {
            this.uuid = new UUID(random.nextLong(), random.nextLong());
        }

        @Override
        public String toString() {
            return uuid.toString();
        }
    }
}
