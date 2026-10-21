package dev.projectionnetwork.core;

import java.math.BigInteger;
import java.util.*;

/** Single authority for quantities. Transactions are optimistic, isolated and all-or-nothing. */
public final class Ledger<K> {
    private Map<K, BigInteger> stock = new LinkedHashMap<>();
    private long revision;

    public synchronized BigInteger count(K key) { return stock.getOrDefault(key, BigInteger.ZERO); }
    public synchronized Map<K, BigInteger> snapshot() { return Map.copyOf(stock); }
    public synchronized long revision() { return revision; }
    public synchronized Transaction begin() { return new Transaction(revision, new LinkedHashMap<>(stock)); }

    public synchronized void restore(Map<K, BigInteger> data) {
        var copy = new LinkedHashMap<K, BigInteger>();
        data.forEach((key, value) -> {
            Objects.requireNonNull(key);
            if (value.signum() <= 0) throw new IllegalArgumentException("Nonpositive persisted quantity");
            copy.put(key, value);
        });
        stock = copy;
        revision++;
    }

    public final class Transaction implements AutoCloseable {
        private final long baseRevision;
        private Map<K, BigInteger> working;
        private boolean closed;
        private Transaction(long revision, Map<K, BigInteger> values) {
            baseRevision = revision;
            working = values;
        }
        private void checkOpen() { if (closed) throw new IllegalStateException("Transaction closed"); }
        public BigInteger count(K key) { checkOpen(); return working.getOrDefault(key, BigInteger.ZERO); }
        public Set<K> keys() { checkOpen(); return Set.copyOf(working.keySet()); }
        public Map<K, BigInteger> checkpoint() { checkOpen(); return new LinkedHashMap<>(working); }
        public void rewind(Map<K, BigInteger> checkpoint) {
            checkOpen();
            checkpoint.forEach((k,v) -> { if (k == null || v == null || v.signum() <= 0) throw new IllegalArgumentException(); });
            working = new LinkedHashMap<>(checkpoint);
        }
        public void add(K key, BigInteger amount) {
            checkOpen(); Objects.requireNonNull(key); requirePositive(amount);
            working.merge(key, amount, BigInteger::add);
        }
        public boolean remove(K key, BigInteger amount) {
            checkOpen(); requirePositive(amount);
            BigInteger remaining = count(key).subtract(amount);
            if (remaining.signum() < 0) return false;
            if (remaining.signum() == 0) working.remove(key); else working.put(key, remaining);
            return true;
        }
        public void commit() {
            checkOpen();
            synchronized (Ledger.this) {
                if (baseRevision != revision) throw new ConcurrentModificationException("Inventory changed; retry request");
                stock = new LinkedHashMap<>(working);
                revision++;
                closed = true;
            }
        }
        @Override public void close() { closed = true; }
    }
    private static void requirePositive(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("Quantity must be positive");
    }
}
