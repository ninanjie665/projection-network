package dev.projectionnetwork.storage;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.math.BigInteger;
import java.util.*;

/** Server thread transaction boundary shared by UI, automation and recipes. */
public final class InventoryService {
    private InventoryService() {}
    public record Delivery(String key,BigInteger amount,String recipe,List<String> grid) {}
    /** Reserve player room, craft only the shortfall, then commit stock and delivery together. */
    public static String fulfill(ServerPlayer player,NetworkRepository repository,List<Delivery> deliveries) {
        requireInventory(player);
        if(deliveries.isEmpty()||deliveries.size()>32)throw new IllegalArgumentException("每批需要1–32个取出目标");
        for(var d:deliveries)if(d.amount.signum()<=0)throw new IllegalArgumentException("取出数量必须为正数");
        var network=repository.bound(player.getUUID());
        var inventory=new ArrayList<ItemStack>();for(int i=0;i<36;i++)inventory.add(player.getInventory().getItem(i).copy());
        dev.projectionnetwork.crafting.CraftingService crafter=null;
        var outgoing=new ArrayList<Map.Entry<ItemStack,Long>>();
        long delivered=0;BigInteger requested=BigInteger.ZERO;int autoFilled=0;
        try(var tx=network.inventory().begin()){
            for(var d:deliveries){
                requested=requested.add(d.amount);var template=ItemKeys.decode(d.key,player.registryAccess());
                var replacements=new LinkedHashMap<Integer,ItemStack>();BigInteger remaining=d.amount;long amount=0;
                for(int i=0;i<36&&remaining.signum()>0;i++){
                    var existing=inventory.get(i);if(!existing.isEmpty()&&!ItemStack.isSameItemSameComponents(existing,template))continue;
                    int room=template.getMaxStackSize()-(existing.isEmpty()?0:existing.getCount());
                    int moved=remaining.min(BigInteger.valueOf(Math.max(0,room))).intValueExact();if(moved==0)continue;
                    replacements.put(i,template.copyWithCount((existing.isEmpty()?0:existing.getCount())+moved));
                    remaining=remaining.subtract(BigInteger.valueOf(moved));amount+=moved;
                }
                if(amount==0)continue;
                var wanted=BigInteger.valueOf(amount);
                // Reserve existing requested stock so recursive intermediates cannot consume it.
                var existing=tx.count(d.key).min(wanted);if(existing.signum()>0)tx.remove(d.key,existing);
                var missing=wanted.subtract(existing);
                if(missing.signum()>0){
                    if(crafter==null)crafter=new dev.projectionnetwork.crafting.CraftingService(player.level());
                    if(d.grid.isEmpty())crafter.ensureAvailable(tx,d.key,missing,d.recipe);
                    else crafter.ensureGridAvailable(tx,d.grid,d.key,missing);
                    if(!tx.remove(d.key,missing))throw new IllegalStateException("合成产物不足，未提交");autoFilled++;
                }
                replacements.forEach(inventory::set);
                delivered+=amount;
                outgoing.add(Map.entry(template,amount));
            }
            if(delivered>0){
                tx.commit();
                for(int i=0;i<36;i++)player.getInventory().setItem(i,inventory.get(i));
                repository.changed();
                for(var entry:outgoing)FlowRates.record(network,FlowRates.now(),entry.getKey(),entry.getValue(),false);
                player.inventoryMenu.broadcastChanges();
            }
        }
        return "实际取出 "+delivered+" / 请求 "+requested+(autoFilled>0?"；已按需自动合成补齐 "+autoFilled+" 个目标，余量留在网络":"；使用已有库存")+(BigInteger.valueOf(delivered).compareTo(requested)<0?"；背包空间不足的部分未合成":"");
    }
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
        FlowRates.record(repository.bound(player.getUUID()),FlowRates.now(),stack,amount,true);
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
            for (int slot : slots) {var stack=player.getInventory().getItem(slot);FlowRates.record(network,FlowRates.now(),stack,stack.getCount(),true);player.getInventory().setItem(slot, ItemStack.EMPTY);}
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
            FlowRates.record(network,FlowRates.now(),template,actual,false);
            repository.changed(); player.inventoryMenu.broadcastChanges();
        }
        return actual;
    }
    private static void requireInventory(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu)
            throw new IllegalStateException("请关闭其他容器，并在存活的非旁观状态下操作");
    }
}
