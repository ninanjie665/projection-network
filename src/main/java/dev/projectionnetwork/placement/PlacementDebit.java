package dev.projectionnetwork.placement;

import dev.projectionnetwork.crafting.CraftingService;
import dev.projectionnetwork.storage.NetworkRepository;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;

/** Reserves the inputs of one placement. Recipe leftovers become available only after use. */
public final class PlacementDebit {
    private final NetworkRepository repository;
    private final NetworkRepository.Network network;
    private final Map<String,BigInteger> spent = new HashMap<>();
    private final Map<String,BigInteger> leftovers = new HashMap<>();
    private boolean settled;

    private PlacementDebit(NetworkRepository repository, NetworkRepository.Network network) {
        this.repository = repository;
        this.network = network;
    }

    public static PlacementDebit take(ServerPlayer player, String key) {
        var repository = NetworkRepository.get(player.level().getServer());
        var network = repository.accessible(player.getUUID());
        if (network == null) return null;
        var debit = new PlacementDebit(repository, network);
        try (var tx = network.inventory().begin()) {
            if (tx.remove(key, BigInteger.ONE)) {
                debit.spent.put(key, BigInteger.ONE);
            } else {
                var before = tx.checkpoint();
                try {
                    new CraftingService(player.level()).ensureAvailable(tx,key,BigInteger.ONE,"");
                } catch (IllegalArgumentException | IllegalStateException unavailable) {
                    return null;
                }
                if (!tx.remove(key, BigInteger.ONE)) return null;
                var after = tx.checkpoint();
                before.forEach((item,count) -> {
                    var used = count.subtract(after.getOrDefault(item,BigInteger.ZERO));
                    if (used.signum() > 0) debit.spent.put(item,used);
                });
                after.forEach((item,count) -> {
                    var extra = count.subtract(before.getOrDefault(item,BigInteger.ZERO));
                    if (extra.signum() > 0) {
                        debit.leftovers.put(item,extra);
                        tx.remove(item,extra);
                    }
                });
            }
            tx.commit();
            repository.changed();
            return debit;
        }
    }

    public void finish() { settle(leftovers); }
    public void refund() { settle(spent); }

    private void settle(Map<String,BigInteger> credit) {
        if (settled) throw new IllegalStateException("Placement already settled");
        if (!credit.isEmpty()) {
            try (var tx = network.inventory().begin()) {
                credit.forEach(tx::add);
                tx.commit();
                repository.changed();
            }
        }
        settled = true;
    }
}
