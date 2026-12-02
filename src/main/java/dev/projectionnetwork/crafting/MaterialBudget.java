package dev.projectionnetwork.crafting;

import dev.projectionnetwork.storage.NetworkRepository;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;

/** Reserves all directly requested stock first, then shares the remaining ingredients in list order. */
public final class MaterialBudget {
    private MaterialBudget() {}
    public record Allocation(int stocked, int craftable, boolean limited) {}

    public static Map<String,Allocation> plan(ServerLevel level, NetworkRepository.Network network,
                                               Map<String,Integer> demands) {
        var rows = new LinkedHashMap<String,Allocation>();
        try (var tx = network.inventory().begin()) {
            for (var entry : demands.entrySet()) {
                var key = entry.getKey();
                var wanted = BigInteger.valueOf(Math.max(0,entry.getValue()));
                var stocked = tx.count(key).min(wanted);
                if (stocked.signum() > 0) tx.remove(key,stocked);
                rows.put(key,new Allocation(stocked.intValueExact(),0,false));
            }
            CraftingService crafter = null;
            long started = System.nanoTime();
            for (var entry : demands.entrySet()) {
                String key = entry.getKey();
                int stocked = rows.get(key).stocked();
                int remaining = entry.getValue() - stocked;
                int crafted = 0;
                boolean limited = false;
                while (crafted < remaining) {
                    var amount = tx.count(key).min(BigInteger.valueOf(remaining - crafted));
                    if (amount.signum() > 0) {
                        tx.remove(key,amount);
                        crafted += amount.intValueExact();
                        continue;
                    }
                    if (System.nanoTime() - started > 100_000_000L) { limited = true; break; }
                    if (crafter == null) crafter = new CraftingService(level);
                    var before = tx.checkpoint();
                    try {
                        crafter.ensureAvailable(tx,key,BigInteger.ONE,"");
                    } catch (IllegalArgumentException | IllegalStateException unavailable) {
                        tx.rewind(before);
                        limited = unavailable instanceof IllegalStateException;
                        break;
                    }
                }
                rows.put(key,new Allocation(stocked,crafted,limited));
            }
        }
        return rows;
    }
}
