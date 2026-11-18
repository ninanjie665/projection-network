package dev.projectionnetwork.storage;

import dev.projectionnetwork.crafting.CraftingService;
import dev.projectionnetwork.crafting.GridCraftingService;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.Collections;
import java.util.WeakHashMap;

/** Real vanilla carried stack, never a client-owned copy of network items. */
public final class ContainerInteraction {
    private ContainerInteraction() {}
    private static final Set<ServerPlayer> ACTIVE=Collections.newSetFromMap(new WeakHashMap<>());
    public static void close(ServerPlayer player){
        if(ACTIVE.remove(player)&&player.containerMenu==player.inventoryMenu){player.doCloseContainer();player.inventoryMenu.broadcastChanges();}
    }
    public static String token(ItemStack stack, RegistryAccess registry) {
        if (stack.isEmpty()) return "empty";
        try {
            return stack.getCount()+":"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(ItemKeys.of(stack,registry).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static void validate(ServerPlayer player, String cursor) {
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu)
            throw new IllegalStateException("请关闭其他容器，并在存活的非旁观状态下操作");
        if (!token(player.inventoryMenu.getCarried(),player.registryAccess()).equals(cursor))
            throw new IllegalStateException("鼠标持物已变化，已重新同步；请再次点击");
        ACTIVE.add(player);
    }
    public static String inventory(ServerPlayer player, NetworkRepository repo, int slot, boolean right, boolean shift, String expectedSlot) {
        if (slot < 0 || slot >= 36) throw new IllegalArgumentException("背包格子无效");
        var stack=player.getInventory().getItem(slot);
        if (!token(stack,player.registryAccess()).equals(expectedSlot)) throw new IllegalStateException("背包内容已变化，已重新同步");
        if (shift) {
            if (stack.isEmpty()) return "该背包格为空";
            return "存入 "+InventoryService.depositSlot(player,repo,slot,ItemKeys.of(stack,player.registryAccess()),stack.getCount())+" 件";
        }
        // InventoryMenu maps main inventory 9–35 directly, hotbar 0–8 to 36–44.
        player.inventoryMenu.clicked(slot<9?slot+36:slot,right?1:0,ContainerInput.PICKUP,player);
        player.inventoryMenu.broadcastChanges();
        return "已移动物品";
    }
    public static String network(ServerPlayer player, NetworkRepository repo, String key, boolean right, boolean shift, List<String> grid, boolean output) {
        var carried=player.inventoryMenu.getCarried();
        if (!output && !shift && !carried.isEmpty()) {
            String heldKey=ItemKeys.of(carried,player.registryAccess());int amount=right?1:carried.getCount();
            try(var tx=repo.bound(player.getUUID()).inventory().begin()) {tx.add(heldKey,BigInteger.valueOf(amount));tx.commit();}
            FlowRates.record(repo.bound(player.getUUID()),FlowRates.now(),carried,amount,true);
            player.inventoryMenu.setCarried(carried.copyWithCount(carried.getCount()-amount));
            repo.changed();player.inventoryMenu.broadcastChanges();return "存入 "+amount+" 件";
        }
        if(key.isEmpty()&&!output)return "该网络格为空";
        ItemStack target;
        if(output){
            target=GridCraftingService.previewOutput(player.level(),grid);
            if(target.isEmpty())throw new IllegalArgumentException("当前排列没有匹配配方");
            key=ItemKeys.of(target,player.registryAccess());
        }else target=ItemKeys.decode(key,player.registryAccess());
        int room=target.getMaxStackSize();
        if(!shift&&!carried.isEmpty()){
            if(!ItemStack.isSameItemSameComponents(carried,target))return "请先放下鼠标中的物品";
            room-=carried.getCount();
        }
        if(room<=0)return "鼠标已拿满一组";
        var stock=repo.bound(player.getUUID()).inventory().count(key);
        int wanted;
        if(output)wanted=right?1:target.getCount();
        else if(stock.signum()>0){int stack=stock.min(BigInteger.valueOf(target.getMaxStackSize())).intValueExact();wanted=right?(stack+1)/2:stack;}
        else {
            var result=new CraftingService(player.level()).recipes().stream().filter(r->ItemStack.isSameItemSameComponents(r.output(),target)).findFirst().orElseThrow(()->new IllegalArgumentException("没有可自动合成的工作台配方"));
            wanted=right?1:result.output().getCount();
        }
        wanted=Math.min(room,wanted);
        var delivery=new InventoryService.Delivery(key,BigInteger.valueOf(wanted),"",output?grid:List.of());
        if(shift)return InventoryService.fulfill(player,repo,List.of(delivery));
        try(var tx=repo.bound(player.getUUID()).inventory().begin()){
            var amount=BigInteger.valueOf(wanted);var reserved=tx.count(key).min(amount);
            if(reserved.signum()>0)tx.remove(key,reserved);
            var missing=amount.subtract(reserved);
            if(missing.signum()>0){
                var crafter=new CraftingService(player.level());
                if(output)crafter.ensureGridAvailable(tx,grid,key,missing);else crafter.ensureAvailable(tx,key,missing,"");
                if(!tx.remove(key,missing))throw new IllegalStateException("合成产物不足，未提交");
            }
            tx.commit();player.inventoryMenu.setCarried(target.copyWithCount(wanted+(carried.isEmpty()?0:carried.getCount())));
        }
        FlowRates.record(repo.bound(player.getUUID()),FlowRates.now(),target,wanted,false);
        repo.changed();player.inventoryMenu.broadcastChanges();return "拿起 "+wanted+" 件"+(stock.compareTo(BigInteger.valueOf(wanted))<0?"；缺货已自动合成，余量留在网络":"");
    }
}
