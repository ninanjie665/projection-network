package dev.projectionnetwork.gear;

import dev.projectionnetwork.ProjectionNetwork;
import dev.projectionnetwork.storage.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.*;
import java.math.BigInteger;
import java.util.*;

public final class NetworkGear {
    public record Totems(BigInteger count,String first){}
    private record Cached(long revision,Totems totems){}
    private static final Map<NetworkRepository.Network,Cached> TOTALS=new WeakHashMap<>();
    // Identity distinguishes a virtual projectile from an identical physical arrow.
    private static final Map<ItemStack,String> VIRTUAL=new WeakHashMap<>();
    public static boolean clientHasAmmo;
    public static NetworkRepository.Network network(ServerPlayer p){
        return NetworkRepository.get(p.level().getServer()).accessible(p.getUUID());
    }
    public static Totems totems(ServerPlayer player,NetworkRepository.Network network){
        if(network==null)return new Totems(BigInteger.ZERO,"");
        long revision=network.inventory().revision();
        var cache=TOTALS.get(network);
        if(cache!=null&&cache.revision==revision)return cache.totems;
        String first="";BigInteger count=BigInteger.ZERO;
        for(var entry:network.inventory().snapshot().entrySet()){
            if(!entry.getKey().contains("minecraft:totem_of_undying"))continue;
            var item=ItemKeys.decode(entry.getKey(),player.registryAccess());
            if(item.is(Items.TOTEM_OF_UNDYING)&&item.has(DataComponents.DEATH_PROTECTION)){
                count=count.add(entry.getValue());
                if(first.isEmpty())first=entry.getKey();
            }
        }
        var totals=new Totems(count,first);TOTALS.put(network,new Cached(revision,totals));return totals;
    }
    private static boolean spend(ServerPlayer p,NetworkRepository.Network n,String key,int count){
        if(n==null)return false;
        try(var tx=n.inventory().begin()){
            if(!tx.remove(key,BigInteger.valueOf(count)))return false;
            tx.commit();NetworkRepository.get(p.level().getServer()).changed();return true;
        }
    }
    public static ItemStack protect(LivingEntity holder,ItemStack held){
        if(!held.is(ProjectionNetwork.NETWORK_TOTEM)||!(holder instanceof ServerPlayer p))return held;
        var n=network(p);String key=totems(p,n).first;
        if(key.isEmpty()||!spend(p,n,key,1))return ItemStack.EMPTY;
        // Vanilla consumes this real stored totem and applies its original effects.
        return ItemKeys.decode(key,p.registryAccess());
    }
    public static ItemStack quiver(Player player){
        for(var hand:net.minecraft.world.InteractionHand.values()){
            var stack=player.getItemInHand(hand);if(stack.is(ProjectionNetwork.QUIVER))return stack;
        }
        for(int i=0;i<36;i++){var stack=player.getInventory().getItem(i);if(stack.is(ProjectionNetwork.QUIVER))return stack;}
        return ItemStack.EMPTY;
    }
    public static String selected(ServerPlayer p,ItemStack quiver){
        return selection(quiver);
    }
    public static String selection(ItemStack quiver){
        var custom=quiver.get(DataComponents.CUSTOM_DATA);
        if(custom!=null){
            var key=custom.copyTag().getString("projection_arrow");
            if(key.isPresent())return key.get();
        }
        return "";
    }
    public static void select(ItemStack quiver,String key){
        CustomData.update(DataComponents.CUSTOM_DATA,quiver,tag->tag.putString("projection_arrow",key));
    }
    public static ItemStack projectile(LivingEntity shooter,ItemStack weapon,ItemStack fallback){
        if(!(shooter instanceof Player p)||!(weapon.getItem() instanceof ProjectileWeaponItem launcher))return fallback;
        var bag=quiver(p);if(bag.isEmpty())return fallback;
        if(!(p instanceof ServerPlayer server))return p.level().isClientSide()&&clientHasAmmo?new ItemStack(Items.ARROW):fallback;
        String key=selected(server,bag);var n=network(server);
        if(n==null||n.inventory().count(key).signum()==0)return fallback;
        var arrow=ItemKeys.decode(key,server.registryAccess());
        if(!arrow.is(net.minecraft.tags.ItemTags.ARROWS)||!launcher.getAllSupportedProjectiles().test(arrow))return fallback;
        VIRTUAL.put(arrow,key);return arrow;
    }
    /** Null delegates physical ammunition to the original draw routine. */
    public static List<ItemStack> draw(ItemStack weapon,ItemStack arrow,LivingEntity shooter){
        if(!(shooter instanceof ServerPlayer p))return null;
        String key=VIRTUAL.remove(arrow);if(key==null)return null;
        var n=network(p);var bag=quiver(p);
        if(n==null||bag.isEmpty()||!key.equals(selected(p,bag))||n.inventory().count(key).signum()==0)return List.of();
        var infinity=p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.INFINITY);
        boolean free=p.hasInfiniteMaterials()||EnchantmentHelper.getItemEnchantmentLevel(infinity,weapon)>0;
        int shots=EnchantmentHelper.processProjectileCount(p.level(),weapon,p,1);
        int cost=free?0:EnchantmentHelper.processAmmoUse(p.level(),weapon,arrow,1);
        if(shots<=0||(cost>0&&!spend(p,n,key,cost)))return List.of();
        var projectiles=new ArrayList<ItemStack>(shots);
        for(int i=0;i<shots;i++){
            var copy=arrow.copyWithCount(1);
            if(cost==0||i>0)copy.set(DataComponents.INTANGIBLE_PROJECTILE,Unit.INSTANCE);
            projectiles.add(copy);
        }
        return projectiles;
    }
}
