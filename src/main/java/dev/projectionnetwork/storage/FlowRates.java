package dev.projectionnetwork.storage;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** External transfers, grouped by item type over a trailing real second (50 ms buckets). */
public final class FlowRates {
    public static long now(){return System.nanoTime()/50_000_000L;}
    private record Bucket(long tick, Map<Integer,long[]> items) {}
    private static final Map<NetworkRepository.Network,Deque<Bucket>> history=new WeakHashMap<>();

    private static Deque<Bucket> window(NetworkRepository.Network network,long tick) {
        var buckets=history.computeIfAbsent(network,n->new ArrayDeque<>());
        while(!buckets.isEmpty() && buckets.getFirst().tick()<=tick-20)buckets.removeFirst();
        return buckets;
    }
    public static void record(NetworkRepository.Network network,long tick,ItemStack item,long count,boolean input) {
        if(count<=0)return;
        var buckets=window(network,tick);
        if(buckets.isEmpty() || buckets.getLast().tick()!=tick)buckets.addLast(new Bucket(tick,new HashMap<>()));
        int id=BuiltInRegistries.ITEM.getId(item.getItem());
        buckets.getLast().items().computeIfAbsent(id,k->new long[2])[input?0:1]+=count;
    }
    public static Map<Integer,long[]> rates(NetworkRepository.Network network,long tick) {
        var result=new TreeMap<Integer,long[]>();
        for(var bucket:window(network,tick))bucket.items().forEach((id,amount)->{
            var pair=result.computeIfAbsent(id,k->new long[2]);
            pair[0]+=amount[0];pair[1]+=amount[1];
        });
        return result;
    }
}
