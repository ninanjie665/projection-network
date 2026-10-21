package dev.projectionnetwork.storage;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.math.BigInteger;
import java.util.*;

/** Server thread transaction boundary shared by UI, automation and recipes. */
public final class InventoryService {
    private InventoryService() {}
    public static long depositSlot(ServerPlayer player, NetworkRepository repository, int slot, String expectedKey, int requested) {
        requireInventory(player);
        if(slot<0 || slot>=36 || requested<1) throw new IllegalArgumentException("背包格子或数量无效");
        var stack=player.getInventory().getItem(slot);
        if(stack.isEmpty() || !ItemKeys.of(stack,player.registryAccess()).equals(expectedKey))
            throw new IllegalStateException("背包内容已变化，请刷新后重试");
        int amount=Math.min(requested,stack.getCount());
        try(var tx=repository.bound(player.getUUID()).inventory().begin()) {
            tx.add(expectedKey,BigInteger.valueOf(amount)); tx.commit();
            player.getInventory().setItem(slot,stack.copyWithCount(stack.getCount()-amount));
        }
        repository.changed(); player.inventoryMenu.broadcastChanges(); return amount;
    }
    public static long deposit(ServerPlayer player, NetworkRepository repository, boolean all) {
        requireInventory(player);
        var network = repository.bound(player.getUUID());
        var slots = new ArrayList<Integer>(); long actual = 0;
        try (var tx = network.inventory().begin()) {
            for (int i = 0; i < 36; i++) {
                if (!all && i != player.getInventory().getSelectedSlot()) continue;
                var stack = player.getInventory().getItem(i);
                if (stack.isEmpty()) continue;
                tx.add(ItemKeys.of(stack, player.registryAccess()), BigInteger.valueOf(stack.getCount()));
                actual += stack.getCount(); slots.add(i);
            }
            tx.commit();
            for (int slot : slots) player.getInventory().setItem(slot, ItemStack.EMPTY);
        }
        repository.changed(); player.inventoryMenu.broadcastChanges(); return actual;
    }
    public static long withdraw(ServerPlayer player, NetworkRepository repository, String key, BigInteger requested) {
        requireInventory(player);
        var network = repository.bound(player.getUUID());
        if (requested.signum() <= 0) throw new IllegalArgumentException("数量必须为正数");
        var available = network.inventory().count(key).min(requested);
        if (available.signum() == 0) return 0;
        var template = ItemKeys.decode(key, player.registryAccess());
        var replacements = new LinkedHashMap<Integer, ItemStack>(); long actual = 0;
        for (int i = 0; i < 36 && available.signum() > 0; i++) {
            var existing = player.getInventory().getItem(i);
            if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, template)) continue;
            int room = template.getMaxStackSize() - (existing.isEmpty() ? 0 : existing.getCount());
            int moved = available.min(BigInteger.valueOf(Math.max(0, room))).intValueExact();
            if (moved == 0) continue;
            replacements.put(i, template.copyWithCount((existing.isEmpty() ? 0 : existing.getCount()) + moved));
            available = available.subtract(BigInteger.valueOf(moved)); actual += moved;
        }
        if (actual > 0) {
            try (var tx = network.inventory().begin()) {
                if (!tx.remove(key, BigInteger.valueOf(actual))) throw new IllegalStateException("库存变化，请刷新重试");
                tx.commit(); replacements.forEach((slot, stack) -> player.getInventory().setItem(slot, stack));
            }
            repository.changed(); player.inventoryMenu.broadcastChanges();
        }
        return actual;
    }
    private static void requireInventory(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu)
            throw new IllegalStateException("请关闭其他容器，并在存活的非旁观状态下操作");
    }
}
