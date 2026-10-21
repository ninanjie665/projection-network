package dev.projectionnetwork.core;

import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import java.util.ConcurrentModificationException;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class LedgerTest {
    @Test void arbitraryPrecisionSurvivesRestoreAndWithdrawal() {
        var ledger = new Ledger<String>();
        var huge = BigInteger.TEN.pow(100);
        try (var tx = ledger.begin()) { tx.add("stone", huge); tx.commit(); }
        var restored = new Ledger<String>(); restored.restore(ledger.snapshot());
        try (var tx = restored.begin()) { assertTrue(tx.remove("stone", BigInteger.ONE)); tx.commit(); }
        assertEquals(huge.subtract(BigInteger.ONE), restored.count("stone"));
    }
    @Test void rollbackDoesNotConsumeOrProduce() {
        var ledger = new Ledger<String>(); ledger.restore(Map.of("log", BigInteger.ONE));
        try (var tx = ledger.begin()) { tx.remove("log", BigInteger.ONE); tx.add("plank", BigInteger.valueOf(4)); }
        assertEquals(Map.of("log", BigInteger.ONE), ledger.snapshot());
    }
    @Test void staleTransactionsCannotDuplicateStock() {
        var ledger = new Ledger<String>(); ledger.restore(Map.of("iron", BigInteger.ONE));
        try (var a = ledger.begin(); var b = ledger.begin()) {
            assertTrue(a.remove("iron", BigInteger.ONE)); assertTrue(b.remove("iron", BigInteger.ONE));
            a.commit(); assertThrows(ConcurrentModificationException.class, b::commit);
        }
        assertEquals(BigInteger.ZERO, ledger.count("iron"));
    }
    @Test void underflowAndInvalidQuantitiesAreRejected() {
        var ledger = new Ledger<String>();
        try (var tx = ledger.begin()) {
            assertFalse(tx.remove("stone", BigInteger.ONE));
            assertThrows(IllegalArgumentException.class, () -> tx.add("stone", BigInteger.ZERO));
            assertThrows(IllegalArgumentException.class, () -> tx.remove("stone", BigInteger.valueOf(-1)));
        }
        assertThrows(IllegalArgumentException.class, () -> ledger.restore(Map.of("stone", BigInteger.valueOf(-1))));
    }
    @Test void distinctComponentsAndManyTypesRemainSeparate() {
        var ledger = new Ledger<String>();
        try (var tx = ledger.begin()) {
            for (int i = 0; i < 10000; i++) tx.add("item:" + i, BigInteger.ONE);
            tx.add("sword{damage:1}", BigInteger.ONE); tx.add("sword{damage:2}", BigInteger.TWO); tx.commit();
        }
        assertEquals(10002, ledger.snapshot().size());
        assertEquals(BigInteger.ONE, ledger.count("sword{damage:1}"));
    }
}
