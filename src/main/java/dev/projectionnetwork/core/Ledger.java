package dev.projectionnetwork.core;

import java.math.BigInteger;
import java.util.*;

/** Single authority for quantities. Transactions are optimistic, isolated and all-or-nothing. */
public final class Ledger<K> {
    private Map<K, BigInteger> stock = new LinkedHashMap<>();
    private long revision;
    private final Runnable beforeCommit;
    public Ledger(){this(()->{});}
    public Ledger(Runnable beforeCommit){this.beforeCommit=beforeCommit;}

    public synchronized BigInteger count(K key) { return stock.getOrDefault(key, BigInteger.ZERO); }
    public synchronized Map<K, BigInteger> snapshot() { return Map.copyOf(stock); }
    public synchronized long revision() { return revision; }
    public synchronized Transaction begin() { return new Transaction(revision); }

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
        private Map<K, BigInteger> working = new LinkedHashMap<>();
        private boolean fullSnapshot;
        private boolean closed;
        private Transaction(long revision) {
            baseRevision = revision;
        }
        private void checkOpen() { if (closed) throw new IllegalStateException("Transaction closed"); }
        public BigInteger count(K key) {
            checkOpen();
            synchronized (Ledger.this) {
                if (baseRevision != revision) throw new ConcurrentModificationException("Inventory changed");
                return working.getOrDefault(key, fullSnapshot ? BigInteger.ZERO : stock.getOrDefault(key, BigInteger.ZERO));
            }
        }
        public Set<K> keys() { return Set.copyOf(checkpoint().keySet()); }
        public Map<K, BigInteger> checkpoint() {
            checkOpen();
            synchronized (Ledger.this) {
                if (baseRevision != revision) throw new ConcurrentModificationException("Inventory changed");
                var result = fullSnapshot ? new LinkedHashMap<K, BigInteger>() : new LinkedHashMap<>(stock);
                working.forEach((k,v) -> { if (v.signum() == 0) result.remove(k); else result.put(k,v); });
                return result;
            }
        }
        public void rewind(Map<K, BigInteger> checkpoint) {
            checkOpen();
            checkpoint.forEach((k,v) -> { if (k == null || v == null || v.signum() <= 0) throw new IllegalArgumentException(); });
            working = new LinkedHashMap<>(checkpoint);
            fullSnapshot = true;
        }
        public void add(K key, BigInteger amount) {
            checkOpen(); Objects.requireNonNull(key); requirePositive(amount);
            working.put(key, count(key).add(amount));
        }
        public boolean remove(K key, BigInteger amount) {
            checkOpen(); requirePositive(amount);
            BigInteger remaining = count(key).subtract(amount);
            if (remaining.signum() < 0) return false;
            working.put(key, remaining);
            return true;
        }
        public void commit() {
            checkOpen();
            synchronized (Ledger.this) {
                if (baseRevision != revision) throw new ConcurrentModificationException("Inventory changed; retry request");
                if(!working.isEmpty()||fullSnapshot)beforeCommit.run();
                if (fullSnapshot) stock = new LinkedHashMap<>();
                working.forEach((k,v) -> { if (v.signum() == 0) stock.remove(k); else stock.put(k,v); });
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
